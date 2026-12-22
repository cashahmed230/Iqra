package com.iqra.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.iqra.app.data.Api
import kotlinx.coroutines.delay

/**
 * بنر Monetag ثابت فوق شريط التنقل فقط.
 * WebView واحد معزول، تحميل كسول، وبلا دوّار أو رسائل.
 * داخل القرآن/القراءة يختفي ويتوقف، ولا يعيد تحميل نفسه عند التنقل.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun FixedAdBanner(visible: Boolean) {
  val context = LocalContext.current
  val webView = remember {
    WebView(context).apply {
      setBackgroundColor(android.graphics.Color.TRANSPARENT)
      isVerticalScrollBarEnabled = false
      isHorizontalScrollBarEnabled = false
      overScrollMode = WebView.OVER_SCROLL_NEVER
      settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = false
        cacheMode = WebSettings.LOAD_DEFAULT
        loadsImagesAutomatically = true
        mediaPlaybackRequiresUserGesture = true
        javaScriptCanOpenWindowsAutomatically = false
        setSupportMultipleWindows(false)
        allowFileAccess = false
        allowContentAccess = false
        @Suppress("DEPRECATION")
        allowFileAccessFromFileURLs = false
        @Suppress("DEPRECATION")
        allowUniversalAccessFromFileURLs = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        safeBrowsingEnabled = true
        userAgentString = "$userAgentString IqraAndroid/1.0.31"
      }
      CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
      setDownloadListener { _, _, _, _, _ -> Unit }
      webChromeClient = object : WebChromeClient() {
        override fun onCreateWindow(
          view: WebView?, isDialog: Boolean, isUserGesture: Boolean,
          resultMsg: android.os.Message?,
        ): Boolean = false
      }
      webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
          view: WebView?, request: WebResourceRequest?,
        ): Boolean {
          val uri = request?.url ?: return true
          val scheme = uri.scheme?.lowercase()
          if (scheme != "https" && scheme != "http") return true
          val isAdPage = uri.host == Uri.parse(Api.BASE).host &&
            uri.path == "/ad/banner"
          if (isAdPage) return false
          // رابط المعلن لا يفتح إلا بلمسة حقيقية من المستخدم،
          // ولا إعادة توجيه تلقائية داخل التطبيق أبدًا.
          if (request.isForMainFrame && request.hasGesture()) {
            runCatching {
              context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            }
          }
          return true
        }
      }
    }
  }

  LaunchedEffect(visible) {
    if (visible) {
      webView.onResume()
      if (webView.url == null) {
        delay(350)
        if (webView.url == null) webView.loadUrl("${Api.BASE}/ad/banner")
      }
    } else {
      webView.onPause()
    }
  }
  DisposableEffect(webView) {
    onDispose {
      webView.stopLoading()
      webView.loadUrl("about:blank")
      webView.destroy()
    }
  }

  Box(Modifier.fillMaxWidth().height(if (visible) 62.dp else 0.dp)) {
    AndroidView(factory = { webView }, modifier = Modifier.fillMaxWidth().height(62.dp))
  }
}
