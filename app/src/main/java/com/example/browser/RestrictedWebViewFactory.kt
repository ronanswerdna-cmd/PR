package com.example.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.data.AppRepository
import com.example.domain.DataSaverPolicy
import com.example.domain.DomainWhitelist
import com.example.domain.LogLevel
import com.example.domain.SiteTarget
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

class PRBrowserJsBridge(
    private val site: SiteTarget,
    private val repository: AppRepository
) {
    @JavascriptInterface
    fun log(level: String, message: String) {
        val parsed = runCatching { LogLevel.valueOf(level.uppercase()) }.getOrDefault(LogLevel.JS)
        repository.log(parsed, "JS:${site.name}", message)
    }

    @JavascriptInterface
    fun reportBlocked(domain: String, reason: String) {
        repository.recordBlockedDomain(domain, reason)
    }
}

class RestrictedWebViewFactory(
    private val appContext: Context,
    private val repository: AppRepository
) {
    private val dataSaverPolicy = DataSaverPolicy()
    private val webViews = ConcurrentHashMap<SiteTarget, KeepAliveWebView>()
    private val loadWaiters = ConcurrentHashMap<SiteTarget, CompletableDeferred<Unit>>()

    @SuppressLint("SetJavaScriptEnabled")
    fun getOrCreate(target: SiteTarget): KeepAliveWebView {
        return webViews.getOrPut(target) {
            KeepAliveWebView(appContext).apply {
                val webView = this
                val config = repository.preferences.config.value
                applySoftwareRendering(config.useSoftwareRendering)

                configureCommonSettings(webView)

                CookieManager.getInstance().apply {
                    setAcceptCookie(true)
                    setAcceptThirdPartyCookies(webView, true)
                }

                addJavascriptInterface(PRBrowserJsBridge(target, repository), "PRBrowserJsBridge")

                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {

                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest
                    ): Boolean {
                        if (!request.isForMainFrame) return false
                        val rawUrl = request.url?.toString() ?: return false
                        return handleNavigation(view, rawUrl, logBlocked = true)
                    }

                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest
                    ): WebResourceResponse? {
                        val pageUrl = runCatching { view.url }.getOrNull()
                        val dataSaver = repository.preferences.config.value.dataSaverEnabled
                        val decision = dataSaverPolicy.evaluate(request, pageUrl, dataSaver)
                        if (decision.blocked) {
                            val host = request.url?.host ?: "inconnu"
                            repository.recordBlockedDomain(host, decision.reason ?: "eco_data")
                            return WebResourceResponse(
                                "text/plain",
                                "utf-8",
                                204,
                                "Blocked",
                                emptyMap(),
                                ByteArrayInputStream(ByteArray(0))
                            )
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        super.onPageFinished(view, url)
                        CookieManager.getInstance().flush()
                        loadWaiters.remove(target)?.complete(Unit)
                        val cookies = CookieManager.getInstance().getCookie(url ?: target.baseUrl)
                        if (DomainWhitelist.detectSessionFromCookies(target, cookies, url)) {
                            repository.log(LogLevel.INFO, "Session", "Cookies valides détectés sur ${target.label}")
                        }
                    }
                }

                val initialUrl = if (target == SiteTarget.INSTAGRAM) {
                    "https://www.instagram.com/accounts/login/"
                } else {
                    target.baseUrl
                }
                loadUrl(initialUrl)
            }
        }
    }
    @SuppressLint("SetJavaScriptEnabled")
    private fun configureCommonSettings(webView: WebView) {
        webView.setBackgroundColor(Color.WHITE)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowContentAccess = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = sanitizeWebViewUserAgent(userAgentString)
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
        }
    }

    private fun handleNavigation(view: WebView, rawUrl: String, logBlocked: Boolean): Boolean {
        val trimmed = rawUrl.trim()
        val lower = trimmed.lowercase()

        if (lower.startsWith("about:") || lower.startsWith("javascript:") || lower.startsWith("blob:") || lower.startsWith("data:")) {
            return false
        }

        if (lower.startsWith("intent://") || lower.startsWith("instagram://")) {
            val resolved = DomainWhitelist.resolveExternalIntentToHttps(trimmed)
                ?: "https://www.instagram.com/accounts/login/"
            view.loadUrl(resolved)
            return true
        }

        if (lower.contains("instagram.com/accounts/login") && lower.contains("mtn")) {
            view.loadUrl("https://www.instagram.com/accounts/login/")
            return true
        }

        val resolved = DomainWhitelist.resolveExternalIntentToHttps(trimmed)
        if (resolved == null) {
            val host = runCatching { Uri.parse(trimmed).host }.getOrNull() ?: trimmed.take(48)
            if (logBlocked) {
                repository.recordBlockedDomain(host, "redirection_externe_bloquee")
                repository.log(LogLevel.WARN, "WebView", "Redirection externe bloquée : $host")
            }
            return true
        }

        if (resolved != trimmed) {
            view.loadUrl(resolved)
            return true
        }

        return false
    }
    fun applySoftwareRenderingToAll(enabled: Boolean) {
        webViews.values.forEach { it.applySoftwareRendering(enabled) }
    }

    suspend fun loadUrlAndWait(target: SiteTarget, url: String, timeoutMs: Long = 20_000L): Boolean {
        val wv = withContext(Dispatchers.Main) { getOrCreate(target) }
        val waiter = CompletableDeferred<Unit>()
        loadWaiters[target] = waiter
        withContext(Dispatchers.Main) {
            val safe = DomainWhitelist.resolveExternalIntentToHttps(url) ?: target.baseUrl
            wv.loadUrl(safe)
        }
        return withTimeoutOrNull(timeoutMs) {
            waiter.await()
            true
        } ?: false
    }

    suspend fun evaluateJs(target: SiteTarget, script: String): String {
        val wv = withContext(Dispatchers.Main) { getOrCreate(target) }
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                wv.evaluateJavascript(script) { value ->
                    if (cont.isActive) {
                        cont.resume(value ?: "null")
                    }
                }
            }
        }
    }

    suspend fun tapViewport(target: SiteTarget, cx: Float, cy: Float, vw: Float, vh: Float) {
        withContext(Dispatchers.Main) {
            getOrCreate(target).performNativeTapFromViewport(cx, cy, vw, vh)
        }
    }

    suspend fun currentUrl(target: SiteTarget): String? = withContext(Dispatchers.Main) {
        webViews[target]?.url
    }

    fun sanitizeWebViewUserAgent(rawUa: String): String {
        val cleaned = rawUa
            .replace("; wv", "")
            .replace(Regex("Version/\\d+\\.\\d+\\s*"), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
        return cleaned.ifBlank {
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun createIsolatedLoginWebView(
        context: Context,
        target: SiteTarget,
        onSessionDetected: (String) -> Unit
    ): WebView {
        return WebView(context).apply {
            val loginWebView = this
            configureCommonSettings(loginWebView)
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(loginWebView, true)
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    super.onPageFinished(view, url)
                    CookieManager.getInstance().flush()
                    val cookies = CookieManager.getInstance().getCookie(url ?: target.baseUrl)
                    if (DomainWhitelist.detectSessionFromCookies(target, cookies, url)) {
                        onSessionDetected(url ?: target.baseUrl)
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return false
                    val raw = request.url?.toString() ?: return false
                    return handleNavigation(view, raw, logBlocked = false)
                }
            }
            val loginStartUrl = if (target == SiteTarget.INSTAGRAM) {
                "https://www.instagram.com/accounts/login/"
            } else {
                target.baseUrl
            }
            loadUrl(loginStartUrl)
        }
    }

    fun destroyAll() {
        webViews.values.forEach { it.destroy() }
        webViews.clear()
        loadWaiters.clear()
    }
}
