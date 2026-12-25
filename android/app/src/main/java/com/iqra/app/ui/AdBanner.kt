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
import android.webkit.RenderProcessGoneDetail
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.iqra.app.data.Api
import com.iqra.app.data.DeviceProfile
import com.iqra.app.data.PerfTier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

/**
 * بنر Monetag ثابت فوق شريط التنقل فقط.
 * WebView واحد معزول، تحميل كسول، وبلا دوّار أو رسائل.
 * وقت جلسة الميكروفون يختفي مع التنقل ويتوقف، ولا يعيد تحميل نفسه عند التنقل.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun FixedAdBanner(visible: Boolean, refreshKey: String = "") {
  // ما ننشئش WebView وهو مخفي (1.0.72): جلسة قراءة أو إعلانات
  // مقفولة أو عرض أفقي من أول لحظة ما يكلّفوش عملية Chromium.
  // لو اتعمل قبل كده واختفى، يفضل موجود موقوف زي 1.0.70 فلا
  // إعادة تحميل ولا تدمير في لحظة تخصيص جلسة المحرك.
  var everVisible by remember { mutableStateOf(false) }
  if (visible) everVisible = true
  if (!everVisible) {
    Box(Modifier.fillMaxWidth().height(0.dp))
    return
  }
  val context = LocalContext.current
  // جيل WebView: لو عملية عرض Chromium ماتت، نرمي النسخة
  // الميتة ونعمل واحدة نضيفة بدل ما نسيبها في التركيب لحد
  // ضغطة المايك فتتدمر في لحظة تخصيص جلسة المحرك (1.0.66).
  var webViewGeneration by remember { mutableStateOf(0) }
  var pendingRecreate by remember { mutableStateOf(false) }
  val visibleNow by rememberUpdatedState(visible)
  LaunchedEffect(visible, pendingRecreate) {
    if (visible && pendingRecreate) {
      pendingRecreate = false
      webViewGeneration++
    }
  }
  val destroyed = remember(webViewGeneration) { booleanArrayOf(false) }
  val webView = remember(webViewGeneration) {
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
        // موت عملية عرض Chromium ما يقتلش التطبيق كله (1.0.65):
        // كان بيحصل لحظة تخصيص جلسة المحرك عند ضغطة المايك
        override fun onRenderProcessGone(
          view: WebView?, detail: RenderProcessGoneDetail?,
        ): Boolean {
          if (!destroyed[0]) {
            destroyed[0] = true
            // موت العرض وهو مخفي ما ينشئش بديل جوه الجلسة؛
            // إعادة الإنشاء تستنى أول ظهور (1.0.72)
            view?.post {
              if (visibleNow) webViewGeneration++
              else pendingRecreate = true
            }
          }
          return true
        }
        override fun onReceivedError(
          view: WebView?, request: WebResourceRequest?, error: WebResourceError?,
        ) {
          // فشل تحميل صفحة الإعلان نفسها: إعادة محاولة واحدة مؤجلة
          // بدل خانة فاضية للأبد (سبب فراغ البنر: تحميل واحد أعمى)
          if (request?.isForMainFrame == true && view != null) {
            // إعادة محاولة مؤجلة تتلغي لو البنر اختفى/الجلسة بدأت،
            // فما تعملش reload جوه جلسة القراءة (1.0.62)
            val retry = Runnable {
              if (!destroyed[0] && visibleNow && view.url != null) {
                runCatching { view.reload() }
              }
            }
            (view.tag as? Runnable)?.let { view.removeCallbacks(it) }
            view.setTag(retry)
            view.postDelayed(retry, 15_000)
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
  val tier = remember { DeviceProfile.current(context).tier }
  var resumed by remember { mutableStateOf(true) }
  val lifecycleOwner = LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      resumed = event == Lifecycle.Event.ON_RESUME ||
        (resumed && event != Lifecycle.Event.ON_PAUSE &&
          event != Lifecycle.Event.ON_STOP)
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }
  LaunchedEffect(visible, refreshKey, resumed, webViewGeneration) {
    if (!visible || !resumed) {
      (webView.tag as? Runnable)?.let { webView.removeCallbacks(it) }
      webView.stopLoading()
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
    } else if (tier == PerfTier.HIGH && now - lastLoad[0] > 45_000) {
      // المتوسط والضعيف ومنهم M31 (1.0.62): ما نعيدش تحميل البنر
      // مع كل تنقل فما يزاحمش حركة الصفحات؛ التحديث كل دقيقتين
      // وهو ظاهر يفضل زي ما هو.
      lastLoad[0] = now
      if (!destroyed[0]) runCatching { webView.reload() }
    }
    while (true) {
      delay(120_000)
      if (destroyed[0]) break
      lastLoad[0] = System.currentTimeMillis()
      runCatching { webView.reload() }
    }
  }
  DisposableEffect(webView) {
    onDispose {
      destroyed[0] = true
      (webView.tag as? Runnable)?.let { webView.removeCallbacks(it) }
      webView.setTag(null)
      runCatching {
        webView.stopLoading()
        webView.webChromeClient = null
        webView.webViewClient = WebViewClient()
        (webView.parent as? android.view.ViewGroup)?.removeView(webView)
        webView.removeAllViews()
        webView.destroy()
      }
    }
  }

  Box(Modifier.fillMaxWidth().height(if (visible) 110.dp else 0.dp)) {
    key(webViewGeneration) {
      AndroidView(factory = { webView }, modifier = Modifier.fillMaxWidth().height(110.dp))
    }
  }
}
