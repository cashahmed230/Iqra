package com.iqra.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebResourceError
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
 * وقت جلسة الميكروفون يختفي مع التنقل ويتوقف، ولا يعيد تحميل نفسه عند التنقل.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun FixedAdBanner(visible: Boolean, refreshKey: String = "") {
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
        cacheMode = WebSettings.LOAD_NO_CACHE // سكربت إعلان طازج كل تحميل، بلا كاش قديم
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
        override fun onReceivedError(
          view: WebView?, request: WebResourceRequest?, error: WebResourceError?,
        ) {
          // فشل تحميل صفحة الإعلان نفسها: إعادة محاولة واحدة مؤجلة
          // بدل خانة فاضية للأبد (سبب فراغ البنر: تحميل واحد أعمى)
          if (request?.isForMainFrame == true) {
            view?.postDelayed({ if (view.url != null) view.reload() }, 15_000)
          }
        }
        override fun shouldOverrideUrlLoading(
          view: WebView?, request: WebResourceRequest?,
        ): Boolean {
          val uri = request?.url ?: return true
          // إطارات الإعلان الفرعية تعدي (حظرها كان بيخنق ملء البنر)؛
          // الحظر على الإطار الرئيسي بس فلا توجيه تلقائي ولا Popunder
          if (!request.isForMainFrame) return false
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

  // البنر كان بيتحمّل مرة واحدة بس: لو اللحظة دي مفيش ملء أو كاب
  // تردد، الخانة تفضل فاضية طول الجلسة (ظهر أول مرة وبعدين وقف).
  // دلوقتي: تحميل أول، وتحديث مهذب عند التنقل بين الخانات (بفاصل
  // 45 ثانية على الأقل) وكل دقيقتين وهو ظاهر، وبره جلسة القراءة بس.
  // الملء والتردد قرار Monetag نفسه؛ إحنا بنشيل عوائقنا بس.
  val lastLoad = remember { longArrayOf(0L) }
  LaunchedEffect(visible, refreshKey) {
    if (!visible) {
      webView.onPause()
      return@LaunchedEffect
    }
    webView.onResume()
    val now = System.currentTimeMillis()
    if (webView.url == null) {
      delay(350)
      if (webView.url == null) {
        lastLoad[0] = System.currentTimeMillis()
        webView.loadUrl("${Api.BASE}/ad/banner")
      }
    } else if (now - lastLoad[0] > 45_000) {
      lastLoad[0] = now
      webView.reload()
    }
    while (true) {
      delay(120_000)
      lastLoad[0] = System.currentTimeMillis()
      webView.reload()
    }
  }
  DisposableEffect(webView) {
    onDispose {
      webView.stopLoading()
      webView.loadUrl("about:blank")
      webView.destroy()
    }
  }

  Box(Modifier.fillMaxWidth().height(if (visible) 110.dp else 0.dp)) {
    AndroidView(factory = { webView }, modifier = Modifier.fillMaxWidth().height(110.dp))
  }
}
