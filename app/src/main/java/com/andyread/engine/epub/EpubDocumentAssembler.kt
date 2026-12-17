package com.andyread.engine.epub

import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.net.URLEncoder

/**
 * Assembles sequential EPUB spine XHTML files into one continuous vertical-scrolling HTML5 document,
 * rewriting local asset URLs (`img`, `svg`, `link`, CSS `url()`) to resolve cleanly against
 * `WebViewAssetLoader` and injecting the `window.AndyRead` JavaScript bridge.
 */
class EpubDocumentAssembler {

    fun assemble(
        extractedRoot: File,
        spineItems: List<EpubSpineItem>,
        assetBaseUrl: String,
        outputFile: File
    ) {
        val spineIndexByPath = spineItems.associate {
            EpubPackageParser.normalizePathSegments(it.relativePath).lowercase() to it.index
        }

        val stylesheetUrls = LinkedHashSet<String>()
        val inlineStyles = StringBuilder()

        // First pass: collect stylesheets and inline styles from each spine document
        val chapterRawContents = spineItems.map { item ->
            val chapterFile = EpubPackageParser.resolveSafeChildFile(extractedRoot, item.relativePath)
            val rawHtml = chapterFile?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }.orEmpty()

            STYLESHEET_LINK_REGEX.findAll(rawHtml).forEach { match ->
                val tag = match.value
                val hrefMatch = HREF_ATTR_REGEX.find(tag) ?: return@forEach
                val href = hrefMatch.groupValues[2].trim()
                if (href.isNotEmpty() && !isExternalOrSpecialUrl(href)) {
                    val resolved = EpubPackageParser.resolveRelativePath(item.relativePath, href)
                    stylesheetUrls += "$assetBaseUrl${encodeUrlPath(resolved)}"
                }
            }

            STYLE_BLOCK_REGEX.findAll(rawHtml).forEach { match ->
                val css = match.groupValues[1]
                val rewrittenCss = rewriteCssUrls(css, item.relativePath, assetBaseUrl)
                inlineStyles.append(rewrittenCss).append('\n')
            }

            item to rawHtml
        }

        outputFile.parentFile?.mkdirs()
        val tempFile = File(outputFile.parentFile, "${outputFile.name}.tmp")

        BufferedWriter(OutputStreamWriter(FileOutputStream(tempFile), Charsets.UTF_8)).use { writer ->
            writer.write("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n")
            writer.write("<meta charset=\"utf-8\"/>\n")
            writer.write("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no\"/>\n")

            // Publisher stylesheets (served via WebViewAssetLoader so relative @font-face & url() work natively)
            for (cssUrl in stylesheetUrls) {
                writer.write("<link rel=\"stylesheet\" href=\"$cssUrl\"/>\n")
            }

            if (inlineStyles.isNotEmpty()) {
                writer.write("<style data-source=\"epub-inline\">\n")
                writer.write(inlineStyles.toString())
                writer.write("\n</style>\n")
            }

            // AndyRead responsive continuous vertical scroll & typography override stylesheet
            writer.write("<style id=\"andyread-base-styles\">\n")
            writer.write(ANDYREAD_BASE_CSS)
            writer.write("\n</style>\n</head>\n<body>\n")
            writer.write("<main id=\"andyread-root\">\n")

            for ((spineItem, rawHtml) in chapterRawContents) {
                val bodyHtml = extractBodyInnerHtml(rawHtml)
                val sanitizedHtml = SCRIPT_TAG_REGEX.replace(bodyHtml, "")
                val rewrittenHtml = rewriteChapterHtml(
                    html = sanitizedHtml,
                    chapterPath = spineItem.relativePath,
                    assetBaseUrl = assetBaseUrl,
                    spineIndexByPath = spineIndexByPath
                )

                val escapedTitle = escapeHtmlAttribute(spineItem.title)
                writer.write(
                    "<section class=\"andyread-chapter\" " +
                        "id=\"andyread-chapter-${spineItem.index}\" " +
                        "data-chapter-index=\"${spineItem.index}\" " +
                        "data-chapter-title=\"$escapedTitle\">\n"
                )
                writer.write(rewrittenHtml)
                writer.write("\n</section>\n")
            }

            writer.write("</main>\n")
            writer.write("<script>\n")
            writer.write(ANDYREAD_BRIDGE_JS)
            writer.write("\n</script>\n</body>\n</html>\n")
        }

        if (outputFile.exists()) {
            outputFile.delete()
        }
        if (!tempFile.renameTo(outputFile)) {
            tempFile.copyTo(outputFile, overwrite = true)
            tempFile.delete()
        }
    }

    private fun extractBodyInnerHtml(rawHtml: String): String {
        val bodyMatch = BODY_CONTENT_REGEX.find(rawHtml)
        if (bodyMatch != null) {
            return bodyMatch.groupValues[1]
        }
        return rawHtml
            .replace(XML_PROLOG_REGEX, "")
            .replace(DOCTYPE_REGEX, "")
            .replace(HEAD_BLOCK_REGEX, "")
            .replace(HTML_WRAPPER_REGEX, "")
            .trim()
    }

    private fun rewriteChapterHtml(
        html: String,
        chapterPath: String,
        assetBaseUrl: String,
        spineIndexByPath: Map<String, Int>
    ): String {
        // 1. Rewrite src / poster / xlink:href attributes for images, SVG images, audio/video
        val withAssets = ASSET_ATTR_REGEX.replace(html) { match ->
            val attrName = match.groupValues[1]
            val quote = match.groupValues[2]
            val url = match.groupValues[3].trim()
            if (url.isEmpty() || isExternalOrSpecialUrl(url) || url.startsWith("#")) {
                match.value
            } else {
                val resolved = EpubPackageParser.resolveRelativePath(chapterPath, url)
                "$attrName=$quote$assetBaseUrl${encodeUrlPath(resolved)}$quote"
            }
        }

        // 2. Rewrite SVG <image href="..."> (without xlink prefix)
        val withSvgImages = SVG_IMAGE_HREF_REGEX.replace(withAssets) { match ->
            val prefix = match.groupValues[1]
            val quote = match.groupValues[2]
            val url = match.groupValues[3].trim()
            if (url.isEmpty() || isExternalOrSpecialUrl(url) || url.startsWith("#")) {
                match.value
            } else {
                val resolved = EpubPackageParser.resolveRelativePath(chapterPath, url)
                "$prefix$quote$assetBaseUrl${encodeUrlPath(resolved)}$quote"
            }
        }

        // 3. Rewrite inline style="...url(...)..."
        val withInlineCss = INLINE_STYLE_URL_REGEX.replace(withSvgImages) { match ->
            val quote = match.groupValues[1]
            val css = match.groupValues[2]
            "style=$quote${rewriteCssUrls(css, chapterPath, assetBaseUrl)}$quote"
        }

        // 4. Rewrite internal <a href="..."> cross-chapter and footnote links so they scroll smoothly in-document
        return ANCHOR_TAG_REGEX.replace(withInlineCss) { match ->
            val fullTag = match.value
            val hrefMatch = HREF_ATTR_REGEX.find(fullTag) ?: return@replace fullTag
            val rawHref = hrefMatch.groupValues[2].trim()
            if (rawHref.isEmpty() || isExternalOrSpecialUrl(rawHref)) {
                return@replace fullTag
            }

            val (filePart, anchorPart) = EpubPackageParser.splitHref(rawHref)
            val targetPath = if (filePart.isEmpty()) {
                EpubPackageParser.normalizePathSegments(chapterPath).lowercase()
            } else {
                EpubPackageParser.resolveRelativePath(chapterPath, filePart).lowercase()
            }

            val targetChapterIndex = spineIndexByPath[targetPath] ?: return@replace fullTag
            val dataAttrs = buildString {
                append(" data-ar-chapter=\"$targetChapterIndex\"")
                if (!anchorPart.isNullOrBlank()) {
                    append(" data-ar-anchor=\"${escapeHtmlAttribute(anchorPart)}\"")
                }
            }

            val replacedHref = fullTag.replaceRange(
                hrefMatch.range,
                "href=\"#andyread-chapter-$targetChapterIndex\"$dataAttrs"
            )
            replacedHref
        }
    }

    private fun rewriteCssUrls(css: String, basePath: String, assetBaseUrl: String): String {
        return CSS_URL_REGEX.replace(css) { match ->
            val rawUrl = match.groupValues[1].trim().trim('\'', '"')
            if (rawUrl.isEmpty() || isExternalOrSpecialUrl(rawUrl) || rawUrl.startsWith("#")) {
                match.value
            } else {
                val resolved = EpubPackageParser.resolveRelativePath(basePath, rawUrl)
                "url('$assetBaseUrl${encodeUrlPath(resolved)}')"
            }
        }
    }

    private fun isExternalOrSpecialUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("data:") ||
            lower.startsWith("mailto:") ||
            lower.startsWith("tel:") ||
            lower.startsWith("javascript:")
    }

    private fun encodeUrlPath(path: String): String {
        return path.split('/').joinToString("/") { segment ->
            URLEncoder.encode(segment, Charsets.UTF_8.name()).replace("+", "%20")
        }
    }

    private fun escapeHtmlAttribute(value: String): String =
        value.replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")

    companion object {
        private val BODY_CONTENT_REGEX = Regex(
            "<body[^>]*>(.*?)</body>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val STYLESHEET_LINK_REGEX = Regex(
            "<link\\b[^>]*rel\\s*=\\s*['\"]stylesheet['\"][^>]*>",
            RegexOption.IGNORE_CASE
        )
        private val STYLE_BLOCK_REGEX = Regex(
            "<style[^>]*>(.*?)</style>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val SCRIPT_TAG_REGEX = Regex(
            "<script[^>]*>.*?</script>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val HREF_ATTR_REGEX = Regex(
            "href\\s*=\\s*(['\"])([^'\"]*)\\1",
            RegexOption.IGNORE_CASE
        )
        private val ASSET_ATTR_REGEX = Regex(
            "(src|poster|xlink:href)\\s*=\\s*(['\"])([^'\"]*)\\2",
            RegexOption.IGNORE_CASE
        )
        private val SVG_IMAGE_HREF_REGEX = Regex(
            "(<image\\b[^>]*?href\\s*=\\s*)(['\"])([^'\"]*)\\2",
            RegexOption.IGNORE_CASE
        )
        private val INLINE_STYLE_URL_REGEX = Regex(
            "style\\s*=\\s*(['\"])([^'\"]*url\\([^'\"]*)\\1",
            RegexOption.IGNORE_CASE
        )
        private val ANCHOR_TAG_REGEX = Regex(
            "<a\\b[^>]*>",
            RegexOption.IGNORE_CASE
        )
        private val CSS_URL_REGEX = Regex(
            "url\\(([^)]+)\\)",
            RegexOption.IGNORE_CASE
        )
        private val XML_PROLOG_REGEX = Regex("<\\?xml[^>]*\\?>", RegexOption.IGNORE_CASE)
        private val DOCTYPE_REGEX = Regex("<!DOCTYPE[^>]*>", RegexOption.IGNORE_CASE)
        private val HEAD_BLOCK_REGEX = Regex(
            "<head[^>]*>.*?</head>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val HTML_WRAPPER_REGEX = Regex("</?html[^>]*>", RegexOption.IGNORE_CASE)

        private val ANDYREAD_BASE_CSS = """
            @font-face {
              font-family: 'Literata';
              src: local('Literata'), local('Literata Regular');
              font-weight: 400;
              font-style: normal;
            }
            @font-face {
              font-family: 'OpenDyslexic';
              src: local('OpenDyslexic'), local('OpenDyslexic3'), local('OpenDyslexic-Regular');
              font-weight: 400;
              font-style: normal;
            }
            :root {
              --ar-bg: #FAFAFA;
              --ar-fg: #1A1A1A;
              --ar-secondary: #5E5E5E;
              --ar-accent: #234B7A;
              --ar-font-family: "Literata", "Noto Serif", Georgia, "Times New Roman", serif;
              --ar-font-size: 18px;
              --ar-line-height: 1.55;
              --ar-margin-x: 20px;
              --ar-para-spacing: 14px;
              --ar-text-align: left;
              --ar-hyphens: none;
              --ar-letter-spacing: normal;
              --ar-word-spacing: normal;
            }
            html, body {
              margin: 0 !important;
              padding: 0 !important;
              width: 100% !important;
              max-width: 100vw !important;
              overflow-x: hidden !important;
              overflow-y: auto !important;
              background-color: var(--ar-bg) !important;
              color: var(--ar-fg) !important;
              font-family: var(--ar-font-family) !important;
              font-size: var(--ar-font-size) !important;
              line-height: var(--ar-line-height) !important;
              letter-spacing: var(--ar-letter-spacing) !important;
              word-spacing: var(--ar-word-spacing) !important;
              -webkit-text-size-adjust: 100%;
              -webkit-font-smoothing: antialiased;
              text-rendering: optimizeLegibility;
              word-wrap: break-word;
              overflow-wrap: break-word;
            }
            #andyread-root {
              box-sizing: border-box;
              width: 100%;
              max-width: 740px;
              margin: 0 auto;
              padding: 72px var(--ar-margin-x) 112px var(--ar-margin-x);
            }
            .andyread-chapter {
              margin: 0 0 2.5em 0;
              padding: 0 0 1.5em 0;
              border-bottom: 1px solid rgba(128, 128, 128, 0.16);
              clear: both;
            }
            .andyread-chapter:last-child {
              border-bottom: none;
              margin-bottom: 0;
            }
            .andyread-chapter, .andyread-chapter p, .andyread-chapter div,
            .andyread-chapter span, .andyread-chapter li, .andyread-chapter blockquote {
              background-color: transparent !important;
              color: inherit;
              font-family: var(--ar-font-family) !important;
              max-width: 100% !important;
              box-sizing: border-box !important;
            }
            .andyread-chapter p, .andyread-chapter li, .andyread-chapter blockquote {
              font-size: var(--ar-font-size) !important;
              line-height: var(--ar-line-height) !important;
              text-align: var(--ar-text-align) !important;
              hyphens: var(--ar-hyphens) !important;
              -webkit-hyphens: var(--ar-hyphens) !important;
              letter-spacing: var(--ar-letter-spacing) !important;
              word-spacing: var(--ar-word-spacing) !important;
            }
            .andyread-chapter p {
              margin-top: 0 !important;
              margin-bottom: var(--ar-para-spacing) !important;
            }
            .andyread-chapter h1, .andyread-chapter h2, .andyread-chapter h3,
            .andyread-chapter h4, .andyread-chapter h5, .andyread-chapter h6 {
              font-family: var(--ar-font-family) !important;
              color: var(--ar-fg) !important;
              line-height: 1.28 !important;
            }
            a {
              color: var(--ar-accent) !important;
            }
            img, svg, video, canvas, iframe, figure, table, pre {
              max-width: 100% !important;
              height: auto !important;
              box-sizing: border-box !important;
            }
            img {
              display: block;
              margin: 12px auto;
            }
            pre, code {
              font-family: "Roboto Mono", ui-monospace, monospace !important;
              white-space: pre-wrap !important;
              word-break: break-word !important;
            }
            table {
              display: block;
              overflow-x: auto;
              border-collapse: collapse;
            }
            mark.andyread-highlight {
              color: inherit;
              border-radius: 3px;
              padding: 1px 0;
              transition: box-shadow 0.35s ease;
            }
            mark.andyread-highlight-pulse {
              box-shadow: 0 0 0 3px var(--ar-accent);
            }
            mark.andyread-search-hit {
              background-color: rgba(255, 193, 7, 0.58) !important;
              color: inherit;
              border-radius: 3px;
              padding: 1px 2px;
              box-shadow: 0 0 0 2px var(--ar-accent);
              transition: background-color 0.5s ease, box-shadow 0.5s ease;
            }
        """.trimIndent()

        private val ANDYREAD_BRIDGE_JS = """
            (function() {
              var chapters = [];
              var chapterMetrics = [];
              var rafScheduled = false;
              var programmaticScrollLock = false;
              var lockTimer = null;

              function refreshChapterMetrics() {
                chapters = Array.prototype.slice.call(document.querySelectorAll('.andyread-chapter'));
                var scrollTop = window.scrollY || document.documentElement.scrollTop || 0;
                chapterMetrics = chapters.map(function(el) {
                  var rect = el.getBoundingClientRect();
                  var top = rect.top + scrollTop;
                  var height = Math.max(el.offsetHeight || rect.height || 1, 1);
                  return {
                    el: el,
                    index: parseInt(el.getAttribute('data-chapter-index') || '0', 10),
                    title: el.getAttribute('data-chapter-title') || '',
                    top: top,
                    height: height
                  };
                });
              }

              function findActiveChapter(scrollY) {
                if (!chapterMetrics.length) {
                  return { index: 0, offsetFraction: 0, title: '' };
                }
                var probeY = scrollY + 24;
                var lo = 0;
                var hi = chapterMetrics.length - 1;
                var active = 0;
                while (lo <= hi) {
                  var mid = (lo + hi) >> 1;
                  if (chapterMetrics[mid].top <= probeY) {
                    active = mid;
                    lo = mid + 1;
                  } else {
                    hi = mid - 1;
                  }
                }
                var metric = chapterMetrics[active];
                var offset = Math.min(Math.max((scrollY - metric.top) / metric.height, 0), 1);
                var heading = findNearestHeadingTitle(metric.el, scrollY) || metric.title;
                return {
                  index: metric.index,
                  offsetFraction: offset,
                  title: heading
                };
              }

              function findNearestHeadingTitle(sectionEl, scrollY) {
                var headings = sectionEl.querySelectorAll('h1, h2, h3');
                var best = '';
                for (var i = 0; i < headings.length; i++) {
                  var rect = headings[i].getBoundingClientRect();
                  if (rect.top <= 96) {
                    var text = (headings[i].textContent || '').replace(/\s+/g, ' ').trim();
                    if (text.length > 0 && text.length <= 120) {
                      best = text;
                    }
                  } else {
                    break;
                  }
                }
                return best;
              }

              function emitScrollState() {
                rafScheduled = false;
                if (programmaticScrollLock) return;
                if (!chapterMetrics.length) refreshChapterMetrics();

                var scrollY = window.scrollY || document.documentElement.scrollTop || 0;
                var maxScroll = Math.max(
                  (document.documentElement.scrollHeight || document.body.scrollHeight || 1) - window.innerHeight,
                  1
                );
                var overallProgress = Math.min(Math.max(scrollY / maxScroll, 0), 1);
                var active = findActiveChapter(scrollY);

                if (window.AndyReadBridge && window.AndyReadBridge.onScrollChanged) {
                  window.AndyReadBridge.onScrollChanged(
                    overallProgress,
                    active.index,
                    active.offsetFraction,
                    active.title
                  );
                }
              }

              function lockProgrammaticScroll() {
                programmaticScrollLock = true;
                if (lockTimer) clearTimeout(lockTimer);
                lockTimer = setTimeout(function() {
                  programmaticScrollLock = false;
                  emitScrollState();
                }, 140);
              }

              window.addEventListener('scroll', function() {
                if (!rafScheduled) {
                  rafScheduled = true;
                  window.requestAnimationFrame(emitScrollState);
                }
              }, { passive: true });

              window.addEventListener('resize', function() {
                refreshChapterMetrics();
              });

              if (typeof ResizeObserver !== 'undefined') {
                var ro = new ResizeObserver(function() {
                  refreshChapterMetrics();
                });
                var rootEl = document.getElementById('andyread-root');
                if (rootEl) ro.observe(rootEl);
              }

              // Distinguish single reading taps from links or text selection
              var touchStartX = 0;
              var touchStartY = 0;
              var touchStartTime = 0;

              document.addEventListener('touchstart', function(e) {
                if (e.touches && e.touches.length === 1) {
                  touchStartX = e.touches[0].clientX;
                  touchStartY = e.touches[0].clientY;
                  touchStartTime = Date.now();
                }
              }, { passive: true });

              document.addEventListener('click', function(e) {
                var anchor = e.target && e.target.closest ? e.target.closest('a') : null;
                if (anchor) {
                  var targetChapter = anchor.getAttribute('data-ar-chapter');
                  if (targetChapter !== null) {
                    e.preventDefault();
                    var idx = parseInt(targetChapter, 10) || 0;
                    var targetAnchor = anchor.getAttribute('data-ar-anchor') || '';
                    window.AndyRead.scrollToChapter(idx, 0, targetAnchor);
                    return;
                  }
                  return;
                }

                var selection = window.getSelection ? window.getSelection().toString() : '';
                if (selection && selection.length > 0) return;

                var dx = Math.abs((e.clientX || 0) - touchStartX);
                var dy = Math.abs((e.clientY || 0) - touchStartY);
                var dt = Date.now() - touchStartTime;
                var vw = window.innerWidth || 1;
                var inCenterThird = (e.clientX >= vw / 3) && (e.clientX <= (vw * 2) / 3);
                if (dx < 18 && dy < 18 && dt < 450 && inCenterThird) {
                  if (window.AndyReadBridge && window.AndyReadBridge.onContentTap) {
                    window.AndyReadBridge.onContentTap();
                  }
                }
              });

              function computeSectionOffset(sectionEl, targetNode, targetOffset) {
                var range = document.createRange();
                try {
                  range.setStart(sectionEl, 0);
                  range.setEnd(targetNode, targetOffset);
                  return range.toString().length;
                } catch (err) {
                  return 0;
                }
              }

              function clearHighlightMarks() {
                var marks = document.querySelectorAll('mark.andyread-highlight');
                for (var i = 0; i < marks.length; i++) {
                  var mark = marks[i];
                  var parent = mark.parentNode;
                  if (!parent) continue;
                  while (mark.firstChild) {
                    parent.insertBefore(mark.firstChild, mark);
                  }
                  parent.removeChild(mark);
                  parent.normalize();
                }
              }

              function wrapRangeInSection(sectionEl, startOffset, endOffset, highlightId, bgColor) {
                if (endOffset <= startOffset) return;
                var walker = document.createTreeWalker(sectionEl, NodeFilter.SHOW_TEXT, null);
                var currentOffset = 0;
                var textNodes = [];
                var node;
                while ((node = walker.nextNode())) {
                  var len = node.nodeValue ? node.nodeValue.length : 0;
                  if (len === 0) continue;
                  var nodeEnd = currentOffset + len;
                  if (nodeEnd > startOffset && currentOffset < endOffset) {
                    textNodes.push({
                      node: node,
                      start: Math.max(0, startOffset - currentOffset),
                      end: Math.min(len, endOffset - currentOffset)
                    });
                  }
                  currentOffset = nodeEnd;
                  if (currentOffset >= endOffset) break;
                }

                for (var i = 0; i < textNodes.length; i++) {
                  var seg = textNodes[i];
                  try {
                    var r = document.createRange();
                    r.setStart(seg.node, seg.start);
                    r.setEnd(seg.node, seg.end);
                    var mark = document.createElement('mark');
                    mark.className = 'andyread-highlight';
                    mark.setAttribute('data-highlight-id', String(highlightId));
                    mark.style.backgroundColor = bgColor;
                    r.surroundContents(mark);
                  } catch (err) {
                    // Skip overlapping or split boundary nodes safely
                  }
                }
              }

              function captureReadingAnchor() {
                var probeY = Math.min(96, Math.round(window.innerHeight * 0.18));
                var probeX = Math.round(window.innerWidth * 0.5);
                var hit = document.elementFromPoint(probeX, probeY);
                var blockSelector = 'p, h1, h2, h3, h4, h5, h6, li, blockquote, figure, img, pre';
                var anchorEl = hit && hit.closest ? hit.closest(blockSelector) : null;

                if (anchorEl && anchorEl.closest('.andyread-chapter')) {
                  var rect = anchorEl.getBoundingClientRect();
                  var height = Math.max(rect.height || 1, 1);
                  var intraFraction = Math.min(Math.max((probeY - rect.top) / height, 0), 1);
                  return {
                    type: 'element',
                    el: anchorEl,
                    probeY: probeY,
                    intraFraction: intraFraction
                  };
                }

                var scrollY = window.scrollY || document.documentElement.scrollTop || 0;
                var active = findActiveChapter(scrollY);
                return {
                  type: 'chapter',
                  chapterIndex: active.index,
                  offsetFraction: active.offsetFraction
                };
              }

              function restoreReadingAnchor(anchor) {
                if (!anchor) return;
                if (anchor.type === 'element' && anchor.el && document.body.contains(anchor.el)) {
                  var scrollTop = window.scrollY || document.documentElement.scrollTop || 0;
                  var rectAfter = anchor.el.getBoundingClientRect();
                  var elDocTop = rectAfter.top + scrollTop;
                  var elHeight = Math.max(rectAfter.height || 1, 1);
                  var targetY = elDocTop + (elHeight * anchor.intraFraction) - anchor.probeY;
                  window.scrollTo(0, Math.max(0, Math.round(targetY)));
                  return;
                }
                if (anchor.type === 'chapter') {
                  var section = document.getElementById('andyread-chapter-' + anchor.chapterIndex) || chapters[anchor.chapterIndex];
                  if (section) {
                    var scrollTop2 = window.scrollY || document.documentElement.scrollTop || 0;
                    var sRect = section.getBoundingClientRect();
                    var sTop = sRect.top + scrollTop2;
                    var sHeight = Math.max(section.offsetHeight || sRect.height || 1, 1);
                    window.scrollTo(0, Math.max(0, Math.round(sTop + sHeight * anchor.offsetFraction)));
                  }
                }
              }

              window.AndyRead = {
                applyAppearance: function(
                  bg,
                  fg,
                  secondary,
                  accent,
                  fontFamily,
                  fontSizePx,
                  lineHeight,
                  marginPx,
                  paraSpacingPx,
                  textAlign,
                  letterSpacing,
                  wordSpacing,
                  preserveAnchor
                ) {
                  var anchor = preserveAnchor ? captureReadingAnchor() : null;
                  var rootStyle = document.documentElement.style;
                  rootStyle.setProperty('--ar-bg', bg);
                  rootStyle.setProperty('--ar-fg', fg);
                  rootStyle.setProperty('--ar-secondary', secondary);
                  rootStyle.setProperty('--ar-accent', accent);
                  rootStyle.setProperty('--ar-font-family', fontFamily);
                  rootStyle.setProperty('--ar-font-size', fontSizePx + 'px');
                  rootStyle.setProperty('--ar-line-height', String(lineHeight));
                  rootStyle.setProperty('--ar-margin-x', marginPx + 'px');
                  rootStyle.setProperty('--ar-para-spacing', paraSpacingPx + 'px');
                  rootStyle.setProperty('--ar-text-align', textAlign || 'left');
                  rootStyle.setProperty('--ar-hyphens', textAlign === 'justify' ? 'auto' : 'none');
                  rootStyle.setProperty('--ar-letter-spacing', letterSpacing || 'normal');
                  rootStyle.setProperty('--ar-word-spacing', wordSpacing || 'normal');

                  if (anchor) {
                    lockProgrammaticScroll();
                    void document.body.offsetHeight;
                    restoreReadingAnchor(anchor);
                    refreshChapterMetrics();
                  } else {
                    window.requestAnimationFrame(refreshChapterMetrics);
                  }
                },

                scrollToChapter: function(chapterIndex, offsetFraction, anchorId) {
                  refreshChapterMetrics();
                  var section = document.getElementById('andyread-chapter-' + chapterIndex) || chapters[chapterIndex];
                  if (!section) return;

                  lockProgrammaticScroll();

                  if (anchorId && anchorId.length > 0) {
                    var targetEl = null;
                    try {
                      targetEl = section.querySelector('[id="' + anchorId.replace(/"/g, '\\"') + '"]') ||
                                 section.querySelector('[name="' + anchorId.replace(/"/g, '\\"') + '"]') ||
                                 document.getElementById(anchorId);
                    } catch (err) {
                      targetEl = document.getElementById(anchorId);
                    }
                    if (targetEl) {
                      targetEl.scrollIntoView({ behavior: 'auto', block: 'start' });
                      return;
                    }
                  }

                  var scrollTop = window.scrollY || document.documentElement.scrollTop || 0;
                  var rect = section.getBoundingClientRect();
                  var sectionTop = rect.top + scrollTop;
                  var sectionHeight = Math.max(section.offsetHeight || rect.height || 1, 1);
                  var clampedOffset = Math.min(Math.max(offsetFraction || 0, 0), 1);
                  var targetY = sectionTop + (sectionHeight * clampedOffset);
                  window.scrollTo(0, Math.max(0, Math.round(targetY)));
                },

                scrollToOverallProgress: function(progressFraction) {
                  refreshChapterMetrics();
                  lockProgrammaticScroll();
                  var maxScroll = Math.max(
                    (document.documentElement.scrollHeight || document.body.scrollHeight || 1) - window.innerHeight,
                    1
                  );
                  var clamped = Math.min(Math.max(progressFraction || 0, 0), 1);
                  window.scrollTo(0, Math.round(clamped * maxScroll));
                },

                scrollViewport: function(direction) {
                  var step = Math.round((window.innerHeight || 600) * 0.82);
                  var delta = direction === 'UP' ? -step : step;
                  window.scrollBy({ top: delta, left: 0, behavior: 'smooth' });
                },

                captureCurrentSelection: function() {
                  var sel = window.getSelection ? window.getSelection() : null;
                  if (!sel || sel.rangeCount === 0 || sel.isCollapsed) return;
                  var selectedText = sel.toString().replace(/\s+/g, ' ').trim();
                  if (!selectedText) return;

                  var range = sel.getRangeAt(0);
                  var startEl = range.startContainer.nodeType === 1
                    ? range.startContainer
                    : range.startContainer.parentElement;
                  var section = startEl && startEl.closest ? startEl.closest('.andyread-chapter') : null;
                  if (!section) return;

                  var chapterIndex = parseInt(section.getAttribute('data-chapter-index') || '0', 10);
                  var startOffset = computeSectionOffset(section, range.startContainer, range.startOffset);
                  var endOffset = computeSectionOffset(section, range.endContainer, range.endOffset);
                  if (endOffset < startOffset) {
                    var tmp = startOffset;
                    startOffset = endOffset;
                    endOffset = tmp;
                  }

                  sel.removeAllRanges();
                  if (window.AndyReadBridge && window.AndyReadBridge.onHighlightRequested) {
                    window.AndyReadBridge.onHighlightRequested(chapterIndex, startOffset, endOffset, selectedText);
                  }
                },

                captureSelectionForDefine: function() {
                  var sel = window.getSelection ? window.getSelection() : null;
                  if (!sel || sel.rangeCount === 0 || sel.isCollapsed) return;
                  var selectedText = sel.toString().replace(/\s+/g, ' ').trim();
                  if (!selectedText) return;
                  sel.removeAllRanges();
                  if (window.AndyReadBridge && window.AndyReadBridge.onWordDefineRequested) {
                    window.AndyReadBridge.onWordDefineRequested(selectedText);
                  }
                },

                renderHighlights: function(items) {
                  clearHighlightMarks();
                  if (!Array.isArray(items) || items.length === 0) return;
                  for (var i = 0; i < items.length; i++) {
                    var h = items[i];
                    var section = document.getElementById('andyread-chapter-' + h.chapterIndex);
                    if (!section) continue;
                    wrapRangeInSection(section, h.startOffset, h.endOffset, h.id, h.colorCss);
                  }
                },

                scrollToHighlight: function(highlightId, chapterIndex) {
                  refreshChapterMetrics();
                  lockProgrammaticScroll();
                  var mark = document.querySelector('mark.andyread-highlight[data-highlight-id="' + highlightId + '"]');
                  if (mark) {
                    mark.scrollIntoView({ behavior: 'smooth', block: 'center' });
                    mark.classList.add('andyread-highlight-pulse');
                    setTimeout(function() {
                      mark.classList.remove('andyread-highlight-pulse');
                    }, 1200);
                    return;
                  }
                  window.AndyRead.scrollToChapter(chapterIndex, 0, '');
                },

                clearSearchHighlights: function() {
                  var hits = document.querySelectorAll('mark.andyread-search-hit');
                  for (var i = 0; i < hits.length; i++) {
                    var mark = hits[i];
                    var parent = mark.parentNode;
                    if (!parent) continue;
                    while (mark.firstChild) {
                      parent.insertBefore(mark.firstChild, mark);
                    }
                    parent.removeChild(mark);
                    parent.normalize();
                  }
                },

                scrollToSearchMatch: function(chapterIndex, query, occurrenceIndex) {
                  refreshChapterMetrics();
                  window.AndyRead.clearSearchHighlights();
                  var section = document.getElementById('andyread-chapter-' + chapterIndex);
                  if (!section || !query) {
                    window.AndyRead.scrollToChapter(chapterIndex, 0, '');
                    return;
                  }

                  var needle = String(query).toLowerCase();
                  var targetOccurrence = Math.max(0, occurrenceIndex || 0);
                  var walker = document.createTreeWalker(section, NodeFilter.SHOW_TEXT, null);
                  var seen = 0;
                  var matchedNode = null;
                  var matchedPos = -1;
                  var node;

                  while ((node = walker.nextNode())) {
                    var val = node.nodeValue;
                    if (!val) continue;
                    var lowerVal = val.toLowerCase();
                    var searchFrom = 0;
                    while (true) {
                      var idx = lowerVal.indexOf(needle, searchFrom);
                      if (idx < 0) break;
                      if (seen === targetOccurrence) {
                        matchedNode = node;
                        matchedPos = idx;
                        break;
                      }
                      seen++;
                      searchFrom = idx + Math.max(needle.length, 1);
                    }
                    if (matchedNode) break;
                  }

                  if (matchedNode && matchedPos >= 0) {
                    lockProgrammaticScroll();
                    try {
                      var r = document.createRange();
                      r.setStart(matchedNode, matchedPos);
                      r.setEnd(matchedNode, Math.min(matchedPos + query.length, matchedNode.nodeValue.length));
                      var mark = document.createElement('mark');
                      mark.className = 'andyread-search-hit';
                      r.surroundContents(mark);
                      mark.scrollIntoView({ behavior: 'smooth', block: 'center' });
                      setTimeout(function() {
                        window.AndyRead.clearSearchHighlights();
                      }, 4500);
                      return;
                    } catch (err) {
                      // Fall back to chapter scroll if DOM node split fails
                    }
                  }

                  window.AndyRead.scrollToChapter(chapterIndex, 0, '');
                }
              };

              window.addEventListener('load', function() {
                refreshChapterMetrics();
                if (window.AndyReadBridge && window.AndyReadBridge.onDocumentReady) {
                  window.AndyReadBridge.onDocumentReady();
                }
              });

              refreshChapterMetrics();
            })();
        """.trimIndent()
    }
}
