package com.answersolutions.runandread.ui.article

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.answersolutions.runandread.data.model.Article
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.abs

sealed class ArticlePhase {
    data object Idle : ArticlePhase()
    data object Loading : ArticlePhase()
    data class Ready(val article: Article, val wordCount: Int) : ArticlePhase()
    data object NoText : ArticlePhase()
    data class Failed(val message: String) : ArticlePhase()
}

/**
 * Opens a link in a WebView and watches the page until its article can be read.
 *
 * A real web view, not a plain download: many sites (X among them) build the article with
 * JavaScript, and here the user can also close a cookie banner or sign in.
 */
class ArticlePage(private val context: Context, private val scope: CoroutineScope) {

    var phase by mutableStateOf<ArticlePhase>(ArticlePhase.Idle)
        private set

    /** Null before the first link, and after the page process died. */
    var webView by mutableStateOf<WebView?>(null)
        private set

    private var watcher: Job? = null
    private var isLoading = false
    private var isShowingErrorPage = false
    private var script: String? = null

    fun open(url: String) {
        phase = ArticlePhase.Loading
        isLoading = true
        isShowingErrorPage = false
        val view = webView ?: createWebView().also { webView = it }
        view.loadUrl(url)
        watch(view)
    }

    fun refuse(message: String) {
        watcher?.cancel()
        webView?.stopLoading()
        phase = ArticlePhase.Failed(message)
    }

    fun close() {
        watcher?.cancel()
        webView?.let { view ->
            webView = null
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
        }
    }

    // JavaScript is what builds the page. No interface into the app is exposed to it.
    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView() = WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        webViewClient = Client()
    }

    /**
     * Reads the article when the page stops growing, and again whenever it changes: after
     * signing in, expanding the text or following a link.
     */
    private fun watch(view: WebView) {
        watcher?.cancel()
        watcher = scope.launch {
            val source = script ?: withContext(Dispatchers.IO) { loadScript() }.also { script = it }
            var previous = 0
            var extracted = 0
            var quietSeconds = 0
            while (true) {
                delay(1000)
                val length = view.evaluate(PAGE_LENGTH)?.toIntOrNull() ?: 0
                val isStable = abs(length - previous) * 100L <= length
                previous = length
                quietSeconds = if (isStable) quietSeconds + 1 else 0

                if (length > 0 && isStable && abs(length - extracted) * 100L > length) {
                    val article = Article.fromScriptResult(view.evaluate(source))
                    // A fallback result waits: the page may be half built, with the article
                    // still to come.
                    if (article?.approximate == true && quietSeconds < 4) continue
                    extracted = length
                    if (article != null && !article.isEmpty) {
                        phase = ArticlePhase.Ready(article, article.wordCount())
                    } else if (phase is ArticlePhase.Ready) {
                        // The user moved on to a page without an article.
                        phase = ArticlePhase.Loading
                    }
                }
                // A page that is still loading may stay blank for a while.
                if (phase == ArticlePhase.Loading && quietSeconds >= 5 && !isLoading) {
                    phase = ArticlePhase.NoText
                }
            }
        }
    }

    /** Readability and the extractor in one function, so nothing leaks into the page. */
    private fun loadScript(): String {
        fun asset(name: String) =
            context.assets.open("article/$name").bufferedReader().use { it.readText() }
        return "(() => { let module;\n${asset("Readability.js")}\n${asset("ArticleExtractor.js")}\n" +
                "return extractArticle(); })()"
    }

    private suspend fun WebView.evaluate(script: String): String? =
        suspendCancellableCoroutine { continuation ->
            evaluateJavascript(script) { if (continuation.isActive) continuation.resume(it) }
        }

    private inner class Client : WebViewClient() {
        // Pages try to open their own app ("intent://", "twitter://"): stay on the web version.
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            request.url.scheme?.lowercase() !in setOf("https", "http")

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            // WebView loads its own "Webpage not available" page: that is not an article.
            if (isShowingErrorPage) return
            // A link on the page: the article found before is gone.
            isLoading = true
            phase = ArticlePhase.Loading
            watch(view)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            isLoading = false
            // Whatever starts after this is a new page.
            isShowingErrorPage = false
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) {
                watcher?.cancel()
                isShowingErrorPage = true
                phase = ArticlePhase.Failed("The page could not be opened. Check the link and the connection.")
            }
        }

        // Without this a page that runs out of memory takes the whole app down.
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            close()
            phase = ArticlePhase.Failed("The page stopped responding. Try to open it again.")
            return true
        }
    }

    private companion object {
        const val PAGE_LENGTH = "document.body ? document.body.textContent.length : 0"
    }
}
