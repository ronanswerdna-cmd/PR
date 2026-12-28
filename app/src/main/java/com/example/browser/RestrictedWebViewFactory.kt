package com.example.browser

import android.annotation.SuppressLint
import android.content.Context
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

                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    loadWithOverviewMode = true
                    useWideViewPort = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    mediaPlaybackRequiresUserGesture = true
                    cacheMode = WebSettings.LOAD_DEFAULT
                    userAgentString = sanitizeWebViewUserAgent(userAgentString)
                    setSupportMultipleWindows(false)
                }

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
                        val rawUrl = request.url?.toString() ?: return true
                        val resolved = DomainWhitelist.resolveExternalIntentToHttps(rawUrl)
                        if (resolved == null) {
                            val host = request.url?.host ?: rawUrl.take(48)
                            repository.recordBlockedDomain(host, "redirection_externe_bloquee")
                            repository.log(LogLevel.WARN, "WebView", "Redirection externe bloquée : $host")
                            return true
                        }
                        if (resolved != rawUrl) {
                            repository.log(LogLevel.INFO, "WebView", "Conversion lien externe vers HTTPS interne")
                            view.loadUrl(resolved)
                            return true
                        }
                        return false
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
                        loadWaiters.remove(target)?.complete(Unit)
                        val cookies = CookieManager.getInstance().getCookie(url ?: target.baseUrl)
                        if (DomainWhitelist.detectSessionFromCookies(target, cookies, url)) {
                            repository.log(LogLevel.INFO, "Session", "Cookies valides détectés sur ${target.label}")
                        }
                    }
                }

                loadUrl(target.baseUrl)
            }
        }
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
        return rawUa
            .replace("; wv", "")
            .replace(Regex("Version/\\d+\\.\\d+\\s*"), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }

    fun createIsolatedLoginWebView(
        context: Context,
        target: SiteTarget,
        onSessionDetected: (String) -> Unit
    ): WebView {
        return WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.userAgentString = sanitizeWebViewUserAgent(settings.userAgentString)
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    super.onPageFinished(view, url)
                    val cookies = CookieManager.getInstance().getCookie(url ?: target.baseUrl)
                    if (DomainWhitelist.detectSessionFromCookies(target, cookies, url)) {
                        onSessionDetected(url ?: target.baseUrl)
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val raw = request.url?.toString() ?: return true
                    val safe = DomainWhitelist.resolveExternalIntentToHttps(raw) ?: return true
                    if (safe != raw) {
                        view.loadUrl(safe)
                        return true
                    }
                    val host = Uri.parse(safe).host
                    return !DomainWhitelist.isHostAllowed(host)
                }
            }
            loadUrl(target.baseUrl)
        }
    }

    fun destroyAll() {
        webViews.values.forEach { it.destroy() }
        webViews.clear()
        loadWaiters.clear()
    }
}
