package com.iqra.app

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * كابتشا Google reCAPTCHA v3 مخفية (أحمد 1.0.47، تجربة بدل
 * Cloudflare اللي فرّغت الترتيب والمستخدمين): توكن واحد لكل
 * مستخدم يتجدد كل ساعة وبيتبعت في كل ريكوست، والخادم يتحقق
 * منه عند Google أول مرة بس ويربط بصمته بالمستخدم ساعة.
 * التوليد single-flight فطلبات الفتح المتوازية تستنى مرة
 * واحدة وبعدها فوري من الذاكرة. بلا sitekey من الخادم (مفاتيح
 * Google لسه ما اتركبتش) النظام نايم: مفيش توكن ومفيش حجب،
 * فالترتيب والأدمن يشتغلوا عادي. لو عملت مشكلة نشيل التوكن.
 */
object RecaptchaPool {
  // حالة Compose: المضيف يتركب بس لما يبقى فيه مفتاح فعلًا،
  // فالكابتشا النايمة ما تاكلش عملية Chromium على الفاضي (1.0.61)
  var sitekey: String by androidx.compose.runtime.mutableStateOf("")
  // المضيف يتركب عند الحاجة بس (1.0.72): طلب توكن فعلي من غير
  // كاش، وبعد التوكن أو الفشل يتفك ويتدمر WebView فلا عملية
  // Chromium عايشة طول الجلسة على الفاضي.
  private var hostNeeded: Boolean by
    androidx.compose.runtime.mutableStateOf(false)
  private val waiters = ConcurrentLinkedQueue<CompletableDeferred<String?>>()
  @Volatile private var webView: WebView? = null
  @Volatile private var generatingSince: Long = 0
  @Volatile private var hourlyTokenValue: String? = null
  @Volatile private var hourlyTokenAt: Long = 0
  @Volatile private var hourlyFailAt: Long = 0
  private val hourlyMutex = kotlinx.coroutines.sync.Mutex()

  fun configure(key: String) {
    if (key.isNotBlank() && key != sitekey) {
      sitekey = key
      hourlyTokenValue = null; hourlyTokenAt = 0; hourlyFailAt = 0
      // مفتاح جديد ما يركّبش المضيف لوحده؛ أول طلب توكن يركّبه
    }
  }

  private fun loadPage() {
    val wv = webView ?: return
    if (sitekey.isBlank()) return
    wv.loadUrl("https://your-server.example.com/recaptcha")
  }

  fun invalidate() {
    hourlyTokenValue = null; hourlyTokenAt = 0; generatingSince = 0
    // الإبطال ما يركّبش المضيف؛ الطلب الجاي هو اللي يحتاجه
  }

  fun cachedHourlyToken(): String? {
    val v = hourlyTokenValue ?: return null
    return if (System.currentTimeMillis() - hourlyTokenAt < 55 * 60_000) v else null
  }

  suspend fun hourlyToken(): String? {
    cachedHourlyToken()?.let { return it }
    if (sitekey.isBlank()) return null
    if (System.currentTimeMillis() - hourlyFailAt < 60_000) return null
    hourlyMutex.lock()
    try {
      cachedHourlyToken()?.let { return it }
      if (System.currentTimeMillis() - hourlyFailAt < 60_000) return null
      hostNeeded = true
      val fresh = try {
        nextToken()
      } finally {
        hostNeeded = false
      } ?: run {
        hourlyFailAt = System.currentTimeMillis(); return null
      }
      hourlyTokenValue = fresh
      hourlyTokenAt = System.currentTimeMillis()
      return fresh
    } finally { hourlyMutex.unlock() }
  }

  private fun refill() {
    if (sitekey.isBlank()) return
    val now = System.currentTimeMillis()
    if (now - generatingSince < 4_000) return
    generatingSince = now
    webView?.post {
      webView?.evaluateJavascript("window.nextToken && window.nextToken()", null)
    }
  }

  suspend fun nextToken(): String? {
    if (sitekey.isBlank()) return null
    val deferred = CompletableDeferred<String?>()
    waiters.add(deferred)
    val result = withTimeoutOrNull(15_000) {
      var waited = 0L
      while (!deferred.isCompleted && waited < 15_000) {
        refill()
        kotlinx.coroutines.delay(1_000)
        waited += 1_000
      }
      deferred.await()
    }
    if (result == null) waiters.remove(deferred)
    return result
  }

  @SuppressLint("SetJavaScriptEnabled")
  @Composable
  fun InvisibleHost() {
    if (sitekey.isBlank() || !hostNeeded) return
    AndroidView(
      modifier = Modifier.size(width = 320.dp, height = 70.dp).alpha(0f),
      factory = { context: Context ->
        WebView(context).apply {
          isClickable = false
          isFocusable = false
          isFocusableInTouchMode = false
          setOnTouchListener { _, _ -> false }
          settings.javaScriptEnabled = true
          settings.domStorageEnabled = true
          android.webkit.CookieManager.getInstance()
            .setAcceptThirdPartyCookies(this, true)
          settings.allowFileAccess = false
          settings.allowContentAccess = false
          settings.mixedContentMode =
            android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
          settings.javaScriptCanOpenWindowsAutomatically = false
          settings.setSupportMultipleWindows(false)
          setDownloadListener { _, _, _, _, _ -> Unit }
          webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldOverrideUrlLoading(
              view: WebView?,
              request: android.webkit.WebResourceRequest?,
            ): Boolean {
              val uri = request?.url ?: return true
              if (!request.isForMainFrame) return false
              return !(uri.scheme == "https" &&
                uri.host == "your-server.example.com" &&
                uri.path == "/recaptcha")
            }
            override fun onRenderProcessGone(
              view: WebView?,
              detail: android.webkit.RenderProcessGoneDetail?,
            ): Boolean {
              generatingSince = 0
              waiters.poll()?.complete(null)
              hostNeeded = false
              return true
            }
          }
          addJavascriptInterface(object {
            @JavascriptInterface
            fun onError() {
              generatingSince = 0
              webView?.postDelayed({ loadPage() }, 2_000)
            }

            @JavascriptInterface
            fun onToken(token: String) {
              generatingSince = 0
              waiters.poll()?.complete(token)
            }
          }, "Android")
          webView = this
          loadPage()
        }
      },
    )
    DisposableEffect(Unit) {
      onDispose {
        val wv = webView
        webView = null
        generatingSince = 0
        wv?.let {
          runCatching { it.stopLoading() }
          runCatching { it.removeJavascriptInterface("Android") }
          runCatching {
            (it.parent as? android.view.ViewGroup)?.removeView(it)
          }
          runCatching { it.removeAllViews() }
          runCatching { it.destroy() }
        }
      }
    }
  }
}
