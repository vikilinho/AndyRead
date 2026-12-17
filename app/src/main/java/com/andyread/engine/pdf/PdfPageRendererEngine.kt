package com.andyread.engine.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Reference-counted bitmap handle so off-screen evicted bitmaps are deterministically recycled
 * once no visible Compose page retains them, preventing both `OutOfMemoryError` and
 * `Canvas: trying to use a recycled bitmap`.
 */
class RefCountedBitmap(
    val bitmap: Bitmap
) {
    private val refCount = AtomicInteger(1)

    val isRecycled: Boolean
        get() = refCount.get() <= 0 || bitmap.isRecycled

    fun tryRetain(): Boolean {
        while (true) {
            val current = refCount.get()
            if (current <= 0) return false
            if (refCount.compareAndSet(current, current + 1)) {
                return true
            }
        }
    }

    fun release() {
        val remaining = refCount.decrementAndGet()
        if (remaining == 0 && !bitmap.isRecycled) {
            bitmap.recycle()
        }
    }
}

data class PdfPageCacheKey(
    val pageIndex: Int,
    val targetWidthPx: Int,
    val smartCrop: Boolean
)

/**
 * High-performance, thread-safe PDF page renderer backed by a single-threaded executor,
 * coroutine `Mutex`, bounded `LruCache` with reference-counted bitmap recycling,
 * Smart Margin Crop support, and a 2-page background prefetch buffer.
 */
class PdfPageRendererEngine(
    private val pdfFile: File
) : Closeable {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "AndyRead-PdfRenderer").apply { isDaemon = true }
    }
    private val renderDispatcher = executor.asCoroutineDispatcher()
    private val prefetchScope = CoroutineScope(SupervisorJob() + renderDispatcher)
    private val renderMutex = Mutex()
    private val nativeLock = Any()
    private val isClosed = AtomicBoolean(false)

    private var fileDescriptor: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private var prefetchJob: Job? = null

    @Volatile
    var pageCount: Int = 0
        private set

    @Volatile
    var defaultAspectRatio: Float = DEFAULT_PORTRAIT_ASPECT_RATIO
        private set

    private val pageAspectRatios = ConcurrentHashMap<Int, Float>()
    private val croppedAspectRatios = ConcurrentHashMap<Int, Float>()
    private val cropRectCache = ConcurrentHashMap<Int, PdfCropRect>()

    private val maxCacheKb: Int = (Runtime.getRuntime().maxMemory() / 1024L / 8L)
        .toInt()
        .coerceIn(16 * 1024, 64 * 1024)

    private val bitmapCache = object : LruCache<PdfPageCacheKey, RefCountedBitmap>(maxCacheKb) {
        override fun sizeOf(key: PdfPageCacheKey, value: RefCountedBitmap): Int {
            return (value.bitmap.allocationByteCount / 1024).coerceAtLeast(1)
        }

        override fun entryRemoved(
            evicted: Boolean,
            key: PdfPageCacheKey,
            oldValue: RefCountedBitmap,
            newValue: RefCountedBitmap?
        ) {
            if (oldValue !== newValue) {
                oldValue.release()
            }
        }
    }

    suspend fun open(): Int = withContext(renderDispatcher) {
        renderMutex.withLock {
            synchronized(nativeLock) {
                if (isClosed.get()) return@withContext 0
                if (renderer != null) return@withContext pageCount

                val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                val pdfRenderer = try {
                    PdfRenderer(pfd)
                } catch (t: Throwable) {
                    runCatching { pfd.close() }
                    throw t
                }

                fileDescriptor = pfd
                renderer = pdfRenderer
                pageCount = pdfRenderer.pageCount

                if (pageCount > 0) {
                    runCatching {
                        pdfRenderer.openPage(0).use { firstPage ->
                            val ratio = firstPage.width.toFloat() / max(firstPage.height, 1).toFloat()
                            defaultAspectRatio = ratio.coerceIn(0.35f, 2.5f)
                            pageAspectRatios[0] = defaultAspectRatio
                        }
                    }
                }
                pageCount
            }
        }
    }

    fun getCachedAspectRatio(pageIndex: Int, smartCrop: Boolean): Float {
        if (smartCrop) {
            croppedAspectRatios[pageIndex]?.let { return it }
        }
        return pageAspectRatios[pageIndex] ?: defaultAspectRatio
    }

    /**
     * Returns a retained [RefCountedBitmap] for the caller. The caller MUST invoke
     * [RefCountedBitmap.release] when the composable leaves composition or updates.
     */
    suspend fun acquirePageBitmap(
        pageIndex: Int,
        targetWidthPx: Int,
        smartCrop: Boolean
    ): RefCountedBitmap? {
        if (isClosed.get() || pageIndex !in 0 until pageCount) return null
        val quantizedWidth = quantizeWidth(targetWidthPx)
        val key = PdfPageCacheKey(
            pageIndex = pageIndex,
            targetWidthPx = quantizedWidth,
            smartCrop = smartCrop
        )

        synchronized(bitmapCache) {
            val cached = bitmapCache.get(key)
            if (cached != null && cached.tryRetain()) {
                return cached
            }
        }

        return renderAndCachePage(key, retainForCaller = true)
    }

    /**
     * Prefetches up to [PREFETCH_RADIUS] pages ahead and behind the currently visible range,
     * cancelling stale prefetch tasks when the user scrolls rapidly.
     */
    fun prefetchAround(
        visibleRange: IntRange,
        targetWidthPx: Int,
        smartCrop: Boolean
    ) {
        if (isClosed.get() || pageCount <= 0) return
        val quantizedWidth = quantizeWidth(targetWidthPx)

        val candidates = buildList {
            for (offset in 1..PREFETCH_RADIUS) {
                val ahead = visibleRange.last + offset
                if (ahead in 0 until pageCount) add(ahead)
            }
            for (offset in 1..PREFETCH_RADIUS) {
                val behind = visibleRange.first - offset
                if (behind in 0 until pageCount) add(behind)
            }
        }

        prefetchJob?.cancel()
        prefetchJob = prefetchScope.launch {
            for (pageIndex in candidates) {
                if (!isActive || isClosed.get()) break
                val key = PdfPageCacheKey(
                    pageIndex = pageIndex,
                    targetWidthPx = quantizedWidth,
                    smartCrop = smartCrop
                )
                val alreadyCached = synchronized(bitmapCache) { bitmapCache.get(key) != null }
                if (!alreadyCached) {
                    renderAndCachePage(key, retainForCaller = false)
                }
            }
        }
    }

    private suspend fun renderAndCachePage(
        key: PdfPageCacheKey,
        retainForCaller: Boolean
    ): RefCountedBitmap? = withContext(renderDispatcher) {
        if (isClosed.get()) return@withContext null

        // Re-check cache after acquiring dispatcher turn
        synchronized(bitmapCache) {
            val cached = bitmapCache.get(key)
            if (cached != null) {
                if (!retainForCaller) return@withContext null
                if (cached.tryRetain()) return@withContext cached
            }
        }

        renderMutex.withLock {
            if (isClosed.get()) return@withContext null

            val renderedBitmap: Bitmap? = synchronized(nativeLock) {
                if (isClosed.get()) return@synchronized null
                val activeRenderer = renderer ?: return@synchronized null
                if (key.pageIndex !in 0 until activeRenderer.pageCount) return@synchronized null

                try {
                    activeRenderer.openPage(key.pageIndex).use { page ->
                        val rawWidth = max(page.width, 1)
                        val rawHeight = max(page.height, 1)
                        val rawAspect = (rawWidth.toFloat() / rawHeight.toFloat()).coerceIn(0.35f, 2.5f)
                        pageAspectRatios[key.pageIndex] = rawAspect

                        val cropRect = if (key.smartCrop) {
                            cropRectCache.getOrPut(key.pageIndex) {
                                PdfSmartMarginCropper.detectForPage(page)
                            }
                        } else {
                            PdfCropRect.FULL
                        }

                        val effectiveSrcWidth = rawWidth * cropRect.widthFraction
                        val effectiveSrcHeight = rawHeight * cropRect.heightFraction
                        val effectiveAspect = (effectiveSrcWidth / max(effectiveSrcHeight, 1f)).coerceIn(0.35f, 2.5f)
                        if (key.smartCrop) {
                            croppedAspectRatios[key.pageIndex] = effectiveAspect
                        }

                        val targetW = key.targetWidthPx.coerceIn(120, MAX_RENDER_WIDTH_PX)
                        val targetH = (targetW / effectiveAspect)
                            .roundToInt()
                            .coerceIn(120, MAX_RENDER_HEIGHT_PX)

                        val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        try {
                            val canvas = Canvas(bitmap)
                            canvas.drawColor(Color.WHITE)

                            val transformMatrix = if (cropRect.isFullPage) {
                                null
                            } else {
                                val scaleX = targetW.toFloat() / effectiveSrcWidth
                                val scaleY = targetH.toFloat() / effectiveSrcHeight
                                Matrix().apply {
                                    postTranslate(-cropRect.left * rawWidth, -cropRect.top * rawHeight)
                                    postScale(scaleX, scaleY)
                                }
                            }

                            page.render(
                                bitmap,
                                null,
                                transformMatrix,
                                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                            )
                            bitmap
                        } catch (t: Throwable) {
                            bitmap.recycle()
                            throw t
                        }
                    }
                } catch (_: IllegalStateException) {
                    // PdfRenderer was closed concurrently during rapid navigation/backgrounding
                    null
                } catch (_: OutOfMemoryError) {
                    synchronized(bitmapCache) { bitmapCache.evictAll() }
                    null
                }
            }

            if (renderedBitmap == null) return@withContext null

            val handle = RefCountedBitmap(renderedBitmap)
            val callerRetained = if (retainForCaller) handle.tryRetain() else true
            synchronized(bitmapCache) {
                if (isClosed.get()) {
                    handle.release()
                    if (retainForCaller && callerRetained) handle.release()
                    return@withContext null
                }
                bitmapCache.put(key, handle)
            }
            if (retainForCaller && callerRetained) handle else null
        }
    }

    override fun close() {
        if (!isClosed.compareAndSet(false, true)) return
        prefetchJob?.cancel()
        prefetchScope.cancel()
        synchronized(bitmapCache) {
            bitmapCache.evictAll()
        }
        runCatching {
            executor.execute {
                synchronized(nativeLock) {
                    runCatching { renderer?.close() }
                    runCatching { fileDescriptor?.close() }
                    renderer = null
                    fileDescriptor = null
                }
                executor.shutdown()
            }
        }
    }

    private fun quantizeWidth(rawWidthPx: Int): Int {
        // Bucket widths to multiples of 64px to maximize LRU cache hits across minor inset changes
        val clamped = rawWidthPx.coerceIn(128, MAX_RENDER_WIDTH_PX)
        return ((clamped + 63) / 64) * 64
    }

    companion object {
        private const val PREFETCH_RADIUS = 2
        private const val DEFAULT_PORTRAIT_ASPECT_RATIO = 0.707f // ~A4 / Letter
        private const val MAX_RENDER_WIDTH_PX = 1600
        private const val MAX_RENDER_HEIGHT_PX = 3200
    }
}
