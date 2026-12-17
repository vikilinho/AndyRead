package com.andyread.engine.epub

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewAssetLoader
import com.andyread.domain.model.Highlight
import com.andyread.domain.model.HighlightColor
import com.andyread.domain.model.ReaderFontFamily
import com.andyread.domain.model.ReaderNavigationCommand
import com.andyread.domain.model.ReaderPreferences
import com.andyread.ui.theme.toSurfacePalette
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

private const val MENU_ID_HIGHLIGHT = 0x5A11
private const val MENU_ID_DEFINE = 0x5A12

/**
 * Custom `WebView` subclass that augments Android's native text-selection floating toolbar
 * (`ActionMode.Callback2`) with first-class "Highlight" and "Define" actions bridged to Kotlin.
 */
@SuppressLint("ViewConstructor")
private class AndyReadWebView(
    context: Context,
    private val onRequestHighlightSelection: () -> Unit,
    private val onRequestDefineSelection: () -> Unit,
    private val onUserTouchDown: () -> Unit
) : WebView(context) {

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            onUserTouchDown()
        }
        return super.onTouchEvent(event)
    }

    override fun startActionMode(callback: ActionMode.Callback?): ActionMode? {
        return super.startActionMode(wrapCallback(callback))
    }

    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? {
        return super.startActionMode(wrapCallback(callback), type)
    }

    private fun wrapCallback(delegate: ActionMode.Callback?): ActionMode.Callback? {
        if (delegate == null) return null
        return object : ActionMode.Callback2() {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                val created = delegate.onCreateActionMode(mode, menu)
                if (menu.findItem(MENU_ID_HIGHLIGHT) == null) {
                    menu.add(Menu.NONE, MENU_ID_HIGHLIGHT, 0, "Highlight")
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                }
                if (menu.findItem(MENU_ID_DEFINE) == null) {
                    menu.add(Menu.NONE, MENU_ID_DEFINE, 1, "Define")
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                }
                return created
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
                return delegate.onPrepareActionMode(mode, menu)
            }

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                if (item.itemId == MENU_ID_HIGHLIGHT) {
                    onRequestHighlightSelection()
                    mode.finish()
                    return true
                }
                if (item.itemId == MENU_ID_DEFINE) {
                    onRequestDefineSelection()
                    mode.finish()
                    return true
                }
                return delegate.onActionItemClicked(mode, item)
            }

            override fun onDestroyActionMode(mode: ActionMode) {
                delegate.onDestroyActionMode(mode)
            }

            override fun onGetContentRect(mode: ActionMode?, view: View?, outRect: Rect?) {
                if (delegate is ActionMode.Callback2) {
                    delegate.onGetContentRect(mode, view, outRect)
                } else {
                    super.onGetContentRect(mode, view, outRect)
                }
            }
        }
    }
}

private class AndyReadJsBridge(
    private val mainHandler: Handler,
    private val onScrollCallback: (overallProgress: Float, chapterIndex: Int, chapterOffsetFraction: Float, chapterTitle: String) -> Unit,
    private val onTapCallback: () -> Unit,
    private val onReadyCallback: () -> Unit,
    private val onHighlightRequestedCallback: (chapterIndex: Int, startOffset: Int, endOffset: Int, selectedText: String) -> Unit,
    private val onWordDefineRequestedCallback: (selectedWord: String) -> Unit
) {
    @JavascriptInterface
    fun onScrollChanged(
        overallProgress: Float,
        chapterIndex: Int,
        chapterOffsetFraction: Float,
        chapterTitle: String?
    ) {
        mainHandler.post {
            onScrollCallback(
                overallProgress.coerceIn(0f, 1f),
                chapterIndex.coerceAtLeast(0),
                chapterOffsetFraction.coerceIn(0f, 1f),
                chapterTitle.orEmpty()
            )
        }
    }

    @JavascriptInterface
    fun onContentTap() {
        mainHandler.post { onTapCallback() }
    }

    @JavascriptInterface
    fun onDocumentReady() {
        mainHandler.post { onReadyCallback() }
    }

    @JavascriptInterface
    fun onHighlightRequested(
        chapterIndex: Int,
        startOffset: Int,
        endOffset: Int,
        selectedText: String?
    ) {
        val cleaned = selectedText?.trim().orEmpty()
        if (cleaned.isEmpty()) return
        mainHandler.post {
            onHighlightRequestedCallback(
                chapterIndex.coerceAtLeast(0),
                startOffset.coerceAtLeast(0),
                endOffset.coerceAtLeast(startOffset),
                cleaned
            )
        }
    }

    @JavascriptInterface
    fun onWordDefineRequested(selectedWord: String?) {
        val cleaned = selectedWord?.trim().orEmpty()
        if (cleaned.isEmpty()) return
        mainHandler.post {
            onWordDefineRequestedCallback(cleaned)
        }
    }
}

/**
 * Hardware-accelerated vertical continuous-scroll EPUB reader backed by a custom `WebView`
 * and `WebViewAssetLoader`, supporting center-third fullscreen tap, live typography injection
 * with DOM anchor preservation, native ActionMode text highlighting, volume-key scrolling,
 * and frame-synced teleprompter auto-scroll.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun EpubContinuousReaderView(
    preparedBook: PreparedEpubBook,
    epubCacheBaseDir: File,
    preferences: ReaderPreferences,
    highlights: List<Highlight>,
    initialChapterIndex: Int,
    initialChapterOffsetFraction: Float,
    navigationCommand: ReaderNavigationCommand?,
    onCommandHandled: (Long) -> Unit,
    onPositionChanged: (overallProgress: Float, chapterIndex: Int, chapterOffsetFraction: Float, chapterTitle: String) -> Unit,
    onContentTap: () -> Unit,
    onUserTouchDown: () -> Unit,
    onHighlightRequested: (chapterIndex: Int, startOffset: Int, endOffset: Int, selectedText: String) -> Unit,
    onWordDefineRequested: (String) -> Unit,
    onRegisterAutoScrollConsumer: (((Int) -> Boolean)?) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnPositionChanged by rememberUpdatedState(onPositionChanged)
    val currentOnContentTap by rememberUpdatedState(onContentTap)
    val currentOnUserTouchDown by rememberUpdatedState(onUserTouchDown)
    val currentOnHighlightRequested by rememberUpdatedState(onHighlightRequested)
    val currentOnWordDefineRequested by rememberUpdatedState(onWordDefineRequested)
    val currentOnCommandHandled by rememberUpdatedState(onCommandHandled)
    val currentPreferences by rememberUpdatedState(preferences)
    val currentHighlights by rememberUpdatedState(highlights)

    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var isDocumentReady by remember(preparedBook.bookId) { mutableStateOf(false) }
    var hasRestoredInitialPosition by remember(preparedBook.bookId) { mutableStateOf(false) }

    // Capture live coordinates at composition creation so rotation/theme recreation restores exact spot
    val restoreChapter = remember(preparedBook.bookId) { initialChapterIndex }
    val restoreOffset = remember(preparedBook.bookId) { initialChapterOffsetFraction }

    // Sync WebView pause/resume with Activity lifecycle to save battery & prevent background renderer leaks
    DisposableEffect(lifecycleOwner, webViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> webViewRef?.onResume()
                Lifecycle.Event.ON_PAUSE -> webViewRef?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val initialAppearanceJs = remember(preferences) {
        buildApplyAppearanceScript(preferences, preserveAnchor = false)
    }
    val liveAppearanceJs = remember(preferences) {
        buildApplyAppearanceScript(preferences, preserveAnchor = true)
    }
    val highlightsRenderJs = remember(highlights, preferences.theme) {
        buildRenderHighlightsScript(highlights, isDark = preferences.theme.toSurfacePalette().isDark)
    }

    // Register smooth pixel-delta scroll consumer for Teleprompter Auto-Scroll
    DisposableEffect(webViewRef) {
        val wv = webViewRef
        if (wv != null) {
            onRegisterAutoScrollConsumer { deltaPx ->
                val beforeY = wv.scrollY
                wv.scrollBy(0, deltaPx)
                wv.scrollY != beforeY
            }
        }
        onDispose {
            onRegisterAutoScrollConsumer(null)
        }
    }

    // Apply live theme & typography changes without reloading the DOM, preserving scroll anchor
    LaunchedEffect(webViewRef, isDocumentReady, liveAppearanceJs) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (isDocumentReady && hasRestoredInitialPosition) {
            wv.setBackgroundColor(currentPreferences.theme.toSurfacePalette().background.toArgb())
            wv.evaluateJavascript(liveAppearanceJs, null)
        }
    }

    // Re-render saved highlight marks whenever highlights or dark/light palette changes
    LaunchedEffect(webViewRef, isDocumentReady, highlightsRenderJs) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (isDocumentReady) {
            wv.evaluateJavascript(highlightsRenderJs, null)
        }
    }

    // Restore exact saved (chapterIndex, intra-chapter scroll ratio) once document finishes layout
    LaunchedEffect(webViewRef, isDocumentReady, preparedBook.bookId) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (isDocumentReady && !hasRestoredInitialPosition) {
            hasRestoredInitialPosition = true
            wv.setBackgroundColor(currentPreferences.theme.toSurfacePalette().background.toArgb())
            wv.evaluateJavascript(initialAppearanceJs, null)
            wv.evaluateJavascript(
                buildRenderHighlightsScript(
                    currentHighlights,
                    isDark = currentPreferences.theme.toSurfacePalette().isDark
                ),
                null
            )
            wv.evaluateJavascript(
                "window.AndyRead && window.AndyRead.scrollToChapter($restoreChapter, $restoreOffset, '');",
                null
            )
        }
    }

    // Handle explicit navigation commands (scrubber, TOC, saved highlight jump, volume keys)
    LaunchedEffect(webViewRef, isDocumentReady, navigationCommand?.commandId) {
        val wv = webViewRef ?: return@LaunchedEffect
        val cmd = navigationCommand ?: return@LaunchedEffect
        if (!isDocumentReady) return@LaunchedEffect

        when (cmd) {
            is ReaderNavigationCommand.SeekToProgress -> {
                val fraction = cmd.progressFraction.coerceIn(0f, 1f)
                wv.evaluateJavascript(
                    "window.AndyRead && window.AndyRead.scrollToOverallProgress($fraction);",
                    null
                )
            }
            is ReaderNavigationCommand.JumpToUnit -> {
                val escapedAnchor = escapeJsString(cmd.anchor.orEmpty())
                val offset = cmd.offsetFraction.coerceIn(0f, 1f)
                wv.evaluateJavascript(
                    "window.AndyRead && window.AndyRead.scrollToChapter(${cmd.unitIndex}, $offset, '$escapedAnchor');",
                    null
                )
            }
            is ReaderNavigationCommand.JumpToHighlight -> {
                wv.evaluateJavascript(
                    "window.AndyRead && window.AndyRead.scrollToHighlight(${cmd.highlightId}, ${cmd.unitIndex});",
                    null
                )
            }
            is ReaderNavigationCommand.JumpToSearchMatch -> {
                val escapedQuery = escapeJsString(cmd.query)
                wv.evaluateJavascript(
                    "window.AndyRead && window.AndyRead.scrollToSearchMatch(${cmd.unitIndex}, '$escapedQuery', ${cmd.occurrenceInUnit});",
                    null
                )
            }
            is ReaderNavigationCommand.ScrollViewport -> {
                wv.evaluateJavascript(
                    "window.AndyRead && window.AndyRead.scrollViewport('${cmd.direction.name}');",
                    null
                )
            }
        }
        currentOnCommandHandled(cmd.commandId)
    }

    DisposableEffect(Unit) {
        onDispose {
            onRegisterAutoScrollConsumer(null)
            webViewRef?.let { wv ->
                wv.stopLoading()
                wv.onPause()
                wv.removeJavascriptInterface(JS_BRIDGE_NAME)
                wv.webViewClient = WebViewClient()
                wv.loadUrl("about:blank")
                wv.clearHistory()
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.removeAllViews()
                wv.destroy()
            }
            webViewRef = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            val assetLoader = WebViewAssetLoader.Builder()
                .addPathHandler(
                    "/epub/",
                    WebViewAssetLoader.InternalStoragePathHandler(context, epubCacheBaseDir)
                )
                .build()

            val palette = currentPreferences.theme.toSurfacePalette()

            lateinit var createdWebView: AndyReadWebView
            createdWebView = AndyReadWebView(
                context = context,
                onRequestHighlightSelection = {
                    createdWebView.evaluateJavascript(
                        "window.AndyRead && window.AndyRead.captureCurrentSelection();",
                        null
                    )
                },
                onRequestDefineSelection = {
                    createdWebView.evaluateJavascript(
                        "window.AndyRead && window.AndyRead.captureSelectionForDefine();",
                        null
                    )
                },
                onUserTouchDown = {
                    currentOnUserTouchDown()
                }
            ).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setLayerType(View.LAYER_TYPE_HARDWARE, null)
                setBackgroundColor(palette.background.toArgb())
                isHorizontalScrollBarEnabled = false
                isVerticalScrollBarEnabled = true
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS

                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    builtInZoomControls = false
                    displayZoomControls = false
                    setSupportZoom(false)
                    loadWithOverviewMode = false
                    useWideViewPort = true
                    layoutAlgorithm = WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                }

                val bridge = AndyReadJsBridge(
                    mainHandler = mainHandler,
                    onScrollCallback = { progress, chapterIdx, chapterOffset, chapterTitle ->
                        currentOnPositionChanged(progress, chapterIdx, chapterOffset, chapterTitle)
                    },
                    onTapCallback = { currentOnContentTap() },
                    onReadyCallback = { isDocumentReady = true },
                    onHighlightRequestedCallback = { chIdx, start, end, text ->
                        currentOnHighlightRequested(chIdx, start, end, text)
                    },
                    onWordDefineRequestedCallback = { selectedWord ->
                        currentOnWordDefineRequested(selectedWord)
                    }
                )
                addJavascriptInterface(bridge, JS_BRIDGE_NAME)

                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest
                    ): WebResourceResponse? {
                        return assetLoader.shouldInterceptRequest(request.url)
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest
                    ): Boolean {
                        val url = request.url.toString()
                        return !url.startsWith(EpubPackageParser.ASSET_HOST_PREFIX)
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        super.onPageFinished(view, url)
                        view.evaluateJavascript(
                            buildApplyAppearanceScript(currentPreferences, preserveAnchor = false),
                            null
                        )
                    }
                }

                webViewRef = this
                loadUrl(preparedBook.continuousDocumentUrl)
            }
            createdWebView
        },
        update = { wv ->
            val targetUrl = preparedBook.continuousDocumentUrl
            if (wv.url != targetUrl) {
                isDocumentReady = false
                hasRestoredInitialPosition = false
                wv.loadUrl(targetUrl)
            }
        }
    )
}

private const val JS_BRIDGE_NAME = "AndyReadBridge"

private fun buildRenderHighlightsScript(
    highlights: List<Highlight>,
    isDark: Boolean
): String {
    val array = JSONArray()
    for (highlight in highlights) {
        val color = HighlightColor.fromHex(highlight.colorHex)
        val obj = JSONObject().apply {
            put("id", highlight.id)
            put("chapterIndex", highlight.unitIndex)
            put("startOffset", highlight.startOffset)
            put("endOffset", highlight.endOffset)
            put("colorCss", if (isDark) color.cssRgbaDark else color.cssRgbaLight)
        }
        array.put(obj)
    }
    return "window.AndyRead && window.AndyRead.renderHighlights($array);"
}

private fun buildApplyAppearanceScript(
    preferences: ReaderPreferences,
    preserveAnchor: Boolean
): String {
    val palette = preferences.theme.toSurfacePalette()
    val bgHex = palette.background.toCssHex()
    val fgHex = palette.content.toCssHex()
    val secondaryHex = palette.secondaryContent.toCssHex()
    val accentHex = palette.accent.toCssHex()

    val fontFamilyCss = when (preferences.fontFamily) {
        ReaderFontFamily.SANS_SERIF -> "\"Roboto\", \"Noto Sans\", -apple-system, sans-serif"
        ReaderFontFamily.SERIF -> "\"Literata\", \"Noto Serif\", Georgia, \"Times New Roman\", serif"
        ReaderFontFamily.MONOSPACE -> "\"Roboto Mono\", ui-monospace, monospace"
        ReaderFontFamily.OPEN_DYSLEXIC -> "\"OpenDyslexic\", \"OpenDyslexic3\", Verdana, \"Roboto\", sans-serif"
    }

    val letterSpacing = if (preferences.fontFamily == ReaderFontFamily.OPEN_DYSLEXIC) "0.04em" else "normal"
    val wordSpacing = if (preferences.fontFamily == ReaderFontFamily.OPEN_DYSLEXIC) "0.14em" else "normal"

    return String.format(
        Locale.US,
        "window.AndyRead && window.AndyRead.applyAppearance('%s','%s','%s','%s','%s',%.1f,%.2f,%d,%d,'%s','%s','%s',%s);",
        bgHex,
        fgHex,
        secondaryHex,
        accentHex,
        escapeJsString(fontFamilyCss),
        preferences.fontSizeSp.coerceIn(14f, 32f),
        preferences.lineHeightMultiplier.coerceIn(1.2f, 2.2f),
        preferences.horizontalMarginDp.coerceIn(8, 32),
        preferences.paragraphSpacingDp.coerceIn(8, 32),
        preferences.textAlignment.cssValue,
        letterSpacing,
        wordSpacing,
        if (preserveAnchor) "true" else "false"
    )
}

private fun Color.toCssHex(): String {
    val argb = toArgb()
    val r = AndroidColor.red(argb)
    val g = AndroidColor.green(argb)
    val b = AndroidColor.blue(argb)
    return String.format(Locale.US, "#%02X%02X%02X", r, g, b)
}

private fun escapeJsString(raw: String): String =
    raw.replace("\\", "\\\\")
        .replace("'", "\\'")
        .replace("\n", "")
        .replace("\r", "")
