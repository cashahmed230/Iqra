package com.iqra.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.iqra.app.data.Api
import kotlinx.coroutines.delay

/** مرة واحدة بس كل ساعة لكل مستخدم، محفوظة على الجهاز باسمه. */
object VideoAdGate {
  private const val HOUR_MS = 60L * 60L * 1000L
  fun due(context: Context, username: String): Boolean {
    if (username.isBlank()) return false
    val last = context.getSharedPreferences("video_ad", Context.MODE_PRIVATE)
      .getLong("last_$username", 0L)
    return System.currentTimeMillis() - last >= HOUR_MS
  }
  fun markShown(context: Context, username: String) {
    context.getSharedPreferences("video_ad", Context.MODE_PRIVATE)
      .edit().putLong("last_$username", System.currentTimeMillis()).apply()
  }
}

/**
 * إعلان فيديو Monetag Vignette كامل الشاشة، من غير مكافأة خالص.
 * WebView معزول: رابط المعلن بلمسة حقيقية بس، ومفيش إعادة توجيه
 * تلقائية ولا نوافذ ولا تنزيلات. زر إغلاق واضح، وإغلاق تلقائي
 * بعد 25 ثانية لو الإعلان ما ظهرش أو خلص.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun VideoAdOverlay(onClose: () -> Unit) {
  val context = LocalContext.current
  val webView = remember {
    WebView(context).apply {
      setBackgroundColor(android.graphics.Color.BLACK)
      settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = false
        cacheMode = WebSettings.LOAD_DEFAULT
        loadsImagesAutomatically = true
        mediaPlaybackRequiresUserGesture = false
        javaScriptCanOpenWindowsAutomatically = false
        setSupportMultipleWindows(false)
        allowFileAccess = false
        allowContentAccess = false
        @Suppress("DEPRECATION") allowFileAccessFromFileURLs = false
        @Suppress("DEPRECATION") allowUniversalAccessFromFileURLs = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        safeBrowsingEnabled = true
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
            uri.path == "/ad/video"
          if (isAdPage) return false
          if (request.isForMainFrame && request.hasGesture()) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            onClose()
          }
          return true
        }
      }
      loadUrl("${Api.BASE}/ad/video")
    }
  }
  LaunchedEffect(Unit) { delay(25_000); onClose() }
  DisposableEffect(webView) {
    onDispose {
      webView.stopLoading()
      webView.loadUrl("about:blank")
      webView.destroy()
    }
  }
  Box(Modifier.fillMaxSize().background(Color.Black)) {
    AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
    Box(
      Modifier.align(Alignment.TopEnd).padding(16.dp).size(44.dp)
        .clip(CircleShape).background(Color.Black.copy(alpha = 0.65f))
        .clickable { onClose() },
      contentAlignment = Alignment.Center,
    ) {
      Icon(Icons.Rounded.Close, contentDescription = "إغلاق الإعلان",
        tint = Color.White, modifier = Modifier.size(26.dp))
    }
  }
}
