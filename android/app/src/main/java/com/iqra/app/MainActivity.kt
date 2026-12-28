package com.iqra.app

import android.Manifest
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import android.graphics.Color as AndroidColor
import androidx.core.view.WindowCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import com.iqra.app.ui.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.iqra.app.data.Api
import com.iqra.app.data.ApiException
import com.iqra.app.data.DeviceProfile
import com.iqra.app.data.PerfTier
import com.iqra.app.ui.AccountScreen
import com.iqra.app.ui.FixedAdBanner
import com.iqra.app.ui.VideoAdGate
import com.iqra.app.ui.VideoAdOverlay
import com.iqra.app.ui.AdminScreen
import com.iqra.app.ui.ChildLock
import com.iqra.app.ui.BroadcastsScreen
import com.iqra.app.ui.DailyTasksScreen
import com.iqra.app.ui.WirdiScreen
import com.iqra.app.ui.FlyingGems
import com.iqra.app.ui.GemCounter
import com.iqra.app.ui.IqraTheme
import com.iqra.app.ui.TouchSparkleOverlay
import com.iqra.app.ui.LeaderboardScreen
import com.iqra.app.ui.MemorizationScreen
import com.iqra.app.ui.LevelBadge
import com.iqra.app.ui.PageBackground
import com.iqra.app.ui.ReadingScreen
import com.iqra.app.ui.SettingsScreen
import com.iqra.app.ui.pageStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
  private lateinit var state: AppState

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    // عشان أمر قفل/فتح من الأدمن يوصل للشاشة الحالية فورًا
    ChildLock.registerActivity(this)
    // شريط حالة أسود فعليًا كما طلب أحمد، بأيقونات فاتحة واضحة.
    // لا edge-to-edge هنا: كان بيخلي خلفية الصفحة الفاتحة تترسم ورا
    // الشريط الشفاف فتختفي الساعة والبطارية البيضاء عليها.
    WindowCompat.setDecorFitsSystemWindows(window, true)
    // الشاشة ما تقفلش خالص طول ما التطبيق مفتوح، بيقرأ أو غير
    // بيقرأ، حتى لو إعدادات الموبايل بتقفل بعد ثواني (أحمد 1.0.24)
    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    window.statusBarColor = AndroidColor.BLACK
    window.navigationBarColor = AndroidColor.BLACK
    WindowCompat.getInsetsController(window, window.decorView).apply {
      isAppearanceLightStatusBars = false
      isAppearanceLightNavigationBars = false
    }
    Integrity.init(this)
    // روت/محاكي/استنساخ: التطبيق ما يفتحش أساسًا، لا تحميل ولا
    // تسجيل ولا أي شاشة، وخطأ غريب من غير سبب (أحمد 1.0.39)
    if (Integrity.environmentBlocked(this)) {
      setContent {
        Column(
          Modifier.fillMaxSize().background(Color.Black).padding(28.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.Center,
        ) {
          Text("حصل خطأ غير متوقع", fontSize = 20.sp,
            fontWeight = FontWeight.Bold, color = Color.White,
            textAlign = TextAlign.Center)
          Spacer(Modifier.height(10.dp))
          Text("ERR-0x3F7A", fontSize = 13.sp, color = Color(0xFF9E9E9E),
            textAlign = TextAlign.Center)
        }
      }
      return
    }
    state = AppState(this)
    if (intent?.getBooleanExtra("open_broadcasts", false) == true) {
      state.screen = Screen.BROADCASTS
      state.markAllBroadcastsRead()
    }
    setContent {
      CompositionLocalProvider(LocalLayoutDirection provides if (state.language == "en") LayoutDirection.Ltr else LayoutDirection.Rtl) {
        IqraTheme(dark = state.dark, style = pageStyle(state.shape)) {
          IqraRoot(state)
        }
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    if (intent.getBooleanExtra("open_broadcasts", false)) {
      state.screen = Screen.BROADCASTS
      state.markAllBroadcastsRead()
    }
  }

  override fun onStart() {
    super.onStart()
    ChildLock.registerActivity(this)
    if (::state.isInitialized) runCatching { state.onForeground() }
  }

  override fun onStop() {
    if (::state.isInitialized) runCatching { state.onBackground() }
    // الخروج من التطبيق يقفل الميكروفون والجلسة تمامًا (أحمد 1.0.28)
    // فلا يفضل شغال لوحده في الخلفية أبدًا.
    if (::state.isInitialized) {
      runCatching { state.store.flushWordProgress() }
      runCatching { state.tilawa.stopSession() }
      runCatching { state.reciterPlayer.stop() }
      state.readingActive = false
      state.readingStopSignal++
      // لو خرج في نص جولة الشرح تتلغي وما ترجعش تزوله عند الدخول تاني
      if (state.tourStep >= 0) state.cancelTour()
    }
    super.onStop()
  }

  override fun onTrimMemory(level: Int) {
    super.onTrimMemory(level)
    // ضغط ذاكرة: صور وتحليلات مشتقة تتفرغ، والمصحف والبوابة
    // والجواهر والمحرك ما يتلمسوش
    runCatching { com.iqra.app.ui.trimNetImageCache(level) }
    if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE) {
      runCatching { com.iqra.app.data.Quran.trimDerivedCaches() }
    }
  }

  override fun onDestroy() {
    if (::state.isInitialized) {
      runCatching { state.reciterPlayer.stop() }
      runCatching { state.tilawa.stopSession() }
      // نوقف استطلاع وكولباك نسخة AppState دي فما تفضلش عايشة
      // بعد الخروج تزاحم النسخة الجاية (1.0.58)
      runCatching { state.close() }
    }
    super.onDestroy()
  }
}

@Composable
fun IqraRoot(state: AppState) {
  val style = pageStyle(state.shape)


  // تحديثات دورية خفيفة: إعدادات + إذاعة + مزامنة أوفلاين
  LaunchedEffect(state.loggedIn) {
    if (state.loggedIn) {
      // AppState وحده مسؤول عن تحديث الإقلاع المؤجل؛ لا ازدواج طلبات
      while (true) {
        delay(60_000)
        // استطلاع الإذاعة موحّد في AppState كل 15 ثانية؛ هنا مزامنة فقط
        state.flushPending()
      }
    }
  }

  // تجهيز التلاوة وكل حاجة في الخلفية من أول فتح، وهو بيسجل
  // دخوله، فبعد الدخول يخش التحميل قرب يخلص (أحمد 1.0.32)
  LaunchedEffect(Unit) { state.startBootPreparation() }
  PageBackground(style, state.dark) {
   TouchSparkleOverlay {
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
      // مضيف reCAPTCHA الشفاف ورا المحتوى خالص (1.0.47):
      // كان آخر عنصر فوق الشاشة بحجم 320×70 فبياكل لمسة الجرس
      // والشريط العلوي. ورا المحتوى يولّد التوكن من غير ما يحجب أي لمسة.
      RecaptchaPool.InvisibleHost()
      when {
        !appIntegrityOk() -> TamperedScreen()
        state.updateRequired -> UpdateRequiredScreen()
        // المحظور يشوف شاشة الحظر أول ما يفتح، قبل أي خانة أو إعلان.
        state.banGate || state.me?.banned == true -> BannedScreen(state)
        // تسجيل الدخول الأول قبل شريط التحميل (أحمد 1.0.32)
        !state.loggedIn && state.netChecked && !state.isOnline -> NoInternetScreen(state)
        state.adBlocked -> AdBlockScreen(state)
        // إشعارات إجبارية (أحمد 1.0.33): فحص عند كل فتح وعند
        // الرجوع من الإعدادات، ولو مقفولة ما يدخلش خالص.
        !notificationsEnabled() -> NotificationGate(state)
        !state.loggedIn -> AuthScreen(state)
        state.bootLoading || !state.netChecked -> BootLoadingScreen(state)
        !state.isOnline -> NoInternetScreen(state)
        state.adBlocked -> AdBlockScreen(state)
        else -> MainScaffold(state)
      }
      FlyingGems(state.gemBurst, Modifier.fillMaxSize())
    }
   }
  }
}


/**
 * صفحة تحميل أول الفتح: صورة البرنامج وكلام تدبر، وشريط برتقاني
 * بيغلي بالنسبة. تظهر قبل الشرح والدخول، وأثناءها يجهز Tilawa.
 */
@Composable
fun BootLoadingScreen(state: AppState) {
  LaunchedEffect(Unit) { state.startBootPreparation() }
  val phase by com.iqra.app.ui.rememberDecorativePhase(2400, maxFps = 15, forceAnimated = true)
  val animatedProgress by animateFloatAsState(
    state.bootProgress.coerceIn(0, 100) / 100f,
    tween(420), label = "bootProgress",
  )
  BoxWithConstraints(
    Modifier.fillMaxSize()
      .background(
        Brush.verticalGradient(
          listOf(Color(0xFF020617), Color(0xFF06222B), Color(0xFF073B35), Color(0xFF111827))
        )
      )
      .padding(horizontal = 24.dp, vertical = 18.dp),
    contentAlignment = Alignment.Center,
  ) {
    val compact = maxHeight < 700.dp
    Column(
      Modifier.fillMaxWidth().widthIn(max = 560.dp)
        .verticalScroll(rememberScrollState()),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      Image(
        painter = painterResource(R.drawable.login_hero),
        contentDescription = "إقرأ — القرآن الكريم",
        contentScale = ContentScale.Crop,
        modifier = Modifier.size(if (compact) 190.dp else 248.dp)
          .clip(RoundedCornerShape(34.dp))
          .border(2.dp, Color(0xFFC9A227).copy(alpha = 0.82f), RoundedCornerShape(34.dp)),
      )
      Spacer(Modifier.height(if (compact) 16.dp else 24.dp))
      Text(
        "إقرأ",
        color = Color(0xFFF3D27A),
        fontSize = if (compact) 38.sp else 46.sp,
        fontWeight = FontWeight.ExtraBold,
        textAlign = TextAlign.Center,
      )
      Spacer(Modifier.height(6.dp))
      Text(
        "تدبّر القرآن… ما تقراش وخلاص",
        color = Color.White,
        fontSize = if (compact) 20.sp else 23.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
      )
      Spacer(Modifier.height(10.dp))
      Text(
        "نيتك تقرأ لربنا، والمكافأة دعم وتحفيز ليك على الاستمرار",
        color = Color(0xFFD7E8E2),
        fontSize = 16.sp,
        lineHeight = 27.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(horizontal = 8.dp),
      )
      Spacer(Modifier.height(if (compact) 20.dp else 28.dp))

      // شريط برتقاني بيغلي من الشمال لليمين دائمًا (Canvas يبدأ من x=0) حتى مع RTL
      Box(
        Modifier.fillMaxWidth().height(34.dp)
          .clip(RoundedCornerShape(50))
          .border(1.5.dp, Color(0xFFFDE68A).copy(alpha = 0.9f), RoundedCornerShape(50)),
        contentAlignment = Alignment.Center,
      ) {
        Canvas(Modifier.fillMaxSize()) {
          val w = size.width
          val h = size.height
          val radius = CornerRadius(h / 2f, h / 2f)
          drawRoundRect(
            brush = Brush.horizontalGradient(
              listOf(Color(0xFF7C2D12), Color(0xFF9A3412), Color(0xFF7C2D12)),
            ),
            cornerRadius = radius,
          )
          val fillW = (w * animatedProgress).coerceIn(h, w)
          drawRoundRect(
            brush = Brush.horizontalGradient(
              listOf(Color(0xFFEA580C), Color(0xFFF97316), Color(0xFFF59E0B), Color(0xFFFDE68A)),
              startX = -w * phase,
              endX = w * (1f - phase),
            ),
            size = Size(fillW, h),
            cornerRadius = radius,
          )
          val wave = Path()
          val steps = 44
          for (i in 0..steps) {
            val x = fillW * i / steps
            val y = h * 0.32f +
              kotlin.math.sin((i.toFloat() / steps * 3.1f + phase) * 2f * Math.PI.toFloat()) * h * 0.13f
            if (i == 0) wave.moveTo(x, y) else wave.lineTo(x, y)
          }
          drawPath(wave, Color.White.copy(alpha = 0.48f), style = Stroke(width = h * 0.11f))
          for (i in 0 until 14) {
            val rise = (phase + i * 0.31f) % 1f
            val bx = fillW * (i + 0.5f) / 14f +
              kotlin.math.sin((phase + i) * 2f * Math.PI.toFloat()) * 3f
            val by = h - rise * h
            drawCircle(
              Color.White.copy(alpha = 0.34f * (1f - rise)),
              radius = h * (0.055f + (i % 3) * 0.028f),
              center = Offset(bx, by),
            )
          }
        }
        Text(
          "${state.bootProgress.coerceIn(0, 100)}%",
          color = Color.White,
          fontSize = 15.sp,
          fontWeight = FontWeight.ExtraBold,
        )
      }
      Spacer(Modifier.height(14.dp))
      Box(
        Modifier.fillMaxWidth()
          .clip(RoundedCornerShape(18.dp))
          .background(Color.White.copy(alpha = 0.09f))
          .border(1.dp, Color(0xFFF3D27A).copy(alpha = 0.45f), RoundedCornerShape(18.dp))
          .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          state.bootPhrase,
          color = Color(0xFFFFF7D6),
          fontSize = 16.sp,
          lineHeight = 27.sp,
          fontWeight = FontWeight.SemiBold,
          textAlign = TextAlign.Center,
        )
      }
      Spacer(Modifier.height(12.dp))
      Text(
        state.bootMessage,
        color = Color(0xFFFDE68A),
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
      )
    }
  }
}

@Composable
fun notificationsEnabled(): Boolean {
  val context = LocalContext.current
  var enabled by remember {
    mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled())
  }
  // فحص عند رجوع التطبيق للواجهة فقط (بعد تفعيلها من الإعدادات)،
  // بلا نبض 1.5 ثانية يعيد تركيب الشاشة كلها بلا داعٍ
  androidx.compose.runtime.DisposableEffect(context) {
    val activity = context as? ComponentActivity
    val observer = object : androidx.lifecycle.DefaultLifecycleObserver {
      override fun onResume(owner: androidx.lifecycle.LifecycleOwner) {
        enabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
      }
    }
    activity?.lifecycle?.addObserver(observer)
    onDispose { activity?.lifecycle?.removeObserver(observer) }
  }
  return enabled
}

@Composable
fun NotificationGate(state: AppState) {
  val context = LocalContext.current
  val launcher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission()
  ) { granted ->
    if (!granted) state.showToast("لازم تفعّل الإشعارات عشان تستخدم إقرأ ")
  }
  Column(
    Modifier.fillMaxSize().padding(28.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Icon(Icons.Rounded.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(64.dp))
    Spacer(Modifier.height(16.dp))
    Text("فعّل الإشعارات الأول", style = MaterialTheme.typography.headlineMedium,
      textAlign = TextAlign.Center)
    Spacer(Modifier.height(10.dp))
    Text(
      "عشان توصلك رسائل الإدارة وتنبيهات السحب والتشجيع على القراءة، " +
        "لازم تفعّل إشعارات التطبيق. من غيرها مش هتقدر تكمل.",
      textAlign = TextAlign.Center,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(24.dp))
    Button(
      onClick = {
        if (Build.VERSION.SDK_INT >= 33 &&
          ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
          != PackageManager.PERMISSION_GRANTED
        ) {
          launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
          runCatching {
            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
              putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            })
          }
        }
      },
      modifier = Modifier.fillMaxWidth().height(56.dp),
      shape = RoundedCornerShape(16.dp),
    ) {
      Text("فعّل الإشعارات", fontWeight = FontWeight.Bold, fontSize = 17.sp)
    }
    Spacer(Modifier.height(10.dp))
    OutlinedButton(
      onClick = {
        runCatching {
          context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:" + context.packageName)
          })
        }
      },
      modifier = Modifier.fillMaxWidth().height(50.dp),
      shape = RoundedCornerShape(14.dp),
    ) { Text("افتح إعدادات التطبيق") }
  }
}

@Composable
fun BannedScreen(state: AppState) {
  val context = LocalContext.current
  val reason = state.me?.banReason.orEmpty().trim()
  Box(Modifier.fillMaxSize()) {
    Column(
      Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = 28.dp, vertical = 28.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      Icon(
        Icons.Rounded.Block,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.error,
        modifier = Modifier.size(72.dp),
      )
      Spacer(Modifier.height(16.dp))
      Text(
        "أنت محظور",
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.ExtraBold,
        textAlign = TextAlign.Center,
      )
      if (reason.isNotBlank()) {
        Spacer(Modifier.height(16.dp))
        Box(
          Modifier.fillMaxWidth().widthIn(max = 560.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.10f))
            .border(
              1.dp,
              MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
              RoundedCornerShape(18.dp),
            )
            .padding(horizontal = 18.dp, vertical = 14.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            reason,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 17.sp,
            lineHeight = 27.sp,
          )
        }
      }
      Spacer(Modifier.height(16.dp))
      Text(
        "لو عايز تعرف السبب أو تطلب فك الحظر، كلّم أحمد على واتساب من الأيقونة اللي تحت شمال.",
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 16.sp,
        lineHeight = 26.sp,
        modifier = Modifier.widthIn(max = 560.dp),
      )
      Spacer(Modifier.height(22.dp))
      OutlinedButton(
        onClick = { state.logout() },
        shape = RoundedCornerShape(14.dp),
      ) {
        Text("تسجيل الخروج")
      }
      Spacer(Modifier.height(76.dp))
    }
    // واتساب تحت شمال فعلي مهما كانت لغة الواجهة (طلب أحمد).
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
      Box(
        Modifier.fillMaxSize().padding(start = 20.dp, bottom = 24.dp),
        contentAlignment = Alignment.BottomStart,
      ) {
        Box(
          Modifier.size(60.dp).clip(CircleShape)
            .background(Color(0xFF25D366))
            .border(2.dp, Color.White.copy(alpha = 0.40f), CircleShape)
            .clickable(role = Role.Button) {
              val message = Uri.encode(
                "السلام عليكم يا أحمد، أنا محظور في تطبيق إقرأ وعايز أعرف السبب وأطلب فك الحظر.")
              runCatching {
                context.startActivity(
                  Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse(
                      "https://wa.me/${state.supportWhatsappIntl}?text=$message"),
                  ))
              }
            },
          contentAlignment = Alignment.Center,
        ) {
          Image(
            painter = painterResource(R.drawable.whatsapp_white),
            contentDescription = "التواصل مع أحمد على واتساب لفك الحظر",
            modifier = Modifier.size(34.dp),
          )
        }
      }
    }
  }
}

@Composable
fun UpdateRequiredScreen() {
  val context = androidx.compose.ui.platform.LocalContext.current
  Column(Modifier.fillMaxSize().padding(28.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center) {
    Image(painter = painterResource(R.drawable.login_hero), contentDescription = "إقرأ",
      contentScale = ContentScale.Crop,
      modifier = Modifier.size(190.dp).clip(RoundedCornerShape(34.dp)))
    Spacer(Modifier.height(26.dp))
    Text("تم تحديث التطبيق، حدّث التطبيق", fontSize = 25.sp,
      fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
    Spacer(Modifier.height(12.dp))
    Text("جواهرك وبياناتك محفوظة زي ما هي، حدّث وكمل من مكانك",
      fontSize = 16.sp, textAlign = TextAlign.Center,
      color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(18.dp))
    Card(
      Modifier.fillMaxWidth().widthIn(max = 560.dp),
      shape = RoundedCornerShape(18.dp),
      colors = CardDefaults.cardColors(
        containerColor = Color(0xFFFFF3CD),
        contentColor = Color(0xFF5C4300),
      ),
      border = BorderStroke(2.dp, Color(0xFFE0A800)),
    ) {
      Column(
        Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Text("⚠ ملحوظة مهمة", fontSize = 19.sp,
          fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text("برجاء حذف التطبيق قبل تثبيت النسخة الجديدة",
          fontSize = 18.sp, fontWeight = FontWeight.ExtraBold,
          textAlign = TextAlign.Center, lineHeight = 27.sp)
        Spacer(Modifier.height(6.dp))
        Text("رصيدك وموضع قراءتك وكل بياناتك محفوظة، وبعد تثبيت النسخة الجديدة هتكمل من مكانك.",
          fontSize = 15.sp, textAlign = TextAlign.Center, lineHeight = 23.sp)
      }
    }
    Spacer(Modifier.height(24.dp))
    Button(onClick = {
      context.startActivity(Intent(Intent.ACTION_VIEW,
        Uri.parse("https://your-server.example.com/")))
    }, modifier = Modifier.fillMaxWidth().height(58.dp),
      shape = RoundedCornerShape(16.dp)) {
      Text("حمّل النسخة الجديدة", fontWeight = FontWeight.Bold, fontSize = 18.sp)
    }
  }
}


/** شعار G الرسمي الملون (vector بألوان جوجل الأربعة الصحيحة). */
@Composable
private fun GoogleGLogo(modifier: Modifier = Modifier) {
  Image(
    painter = painterResource(R.drawable.google_g),
    contentDescription = "Google",
    modifier = modifier,
  )
}

@Composable
fun AuthScreen(state: AppState) {
  val scope = rememberCoroutineScope()
  val context = androidx.compose.ui.platform.LocalContext.current
  var busy by remember { mutableStateOf(false) }
  var authError by remember { mutableStateOf("") }
  // تجهيز منتقي حسابات جوجل بدري في الخلفية عشان الضغطة تفتح طلقة
  LaunchedEffect(Unit) { GoogleSignIn.prepare(context) }
  // بديل الدخول القديم لو مزوّد Credential Manager مش متاح على الجهاز
  // (خدمات بلاي مش موجودة/متعطلة/قديمة — خطأ no provider dependencies)
  val legacyLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.StartActivityForResult()) { result ->
    scope.launch {
      try {
        val idToken = GoogleSignIn.legacyIdToken(result.data)
        val res = Api.googleLogin(idToken, state.store.deviceId,
          runCatching { DeviceKey.publicKeyBase64() }.getOrDefault(""))
        val user = res.optJSONObject("user")
        state.afterAuth(res, user?.optString("username") ?: "")
      } catch (e: ApiException) {
        if (!state.handleBannedException(e)) {
          authError = e.message?.takeIf { m -> m.any { it in '؀'..'ۿ' } }
            ?: "معرفناش ندخلك بجوجل، حاول تاني"
        }
      } catch (e: Exception) {
        authError = e.message?.takeIf { m -> m.any { it in '؀'..'ۿ' } }
          ?: "معرفناش ندخلك بجوجل، حاول تاني"
      } finally { busy = false }
    }
  }
  Box(Modifier.fillMaxSize()) {
  Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Image(
      painter = painterResource(R.drawable.login_hero),
      contentDescription = "إقرأ — القرآن الكريم",
      contentScale = ContentScale.Crop,
      modifier = Modifier.size(236.dp).clip(RoundedCornerShape(30.dp))
        .border(1.5.dp, Color(0xFFC9A227).copy(alpha = 0.65f), RoundedCornerShape(30.dp)),
    )
    Spacer(Modifier.height(18.dp))
    Text("إقرأ", style = MaterialTheme.typography.headlineLarge, fontSize = 40.sp)
    Text("القرآن الكريم • اقرأ واكسب جواهر",
      color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(28.dp))
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
      Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("سجل دخولك بجوجل", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text("دوس على جوجل واختار حساب Gmail بتاعك على طول",
          color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
          textAlign = TextAlign.Center)
        if (authError.isNotBlank()) {
          Spacer(Modifier.height(10.dp))
          Text(authError, color = MaterialTheme.colorScheme.error, fontSize = 13.sp,
            textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(18.dp))
        Button(
          onClick = {
            authError = ""; busy = true
            scope.launch {
              try {
                val idToken = GoogleSignIn.signIn(context)
                val res = Api.googleLogin(idToken, state.store.deviceId,
          runCatching { DeviceKey.publicKeyBase64() }.getOrDefault(""))
                val user = res.optJSONObject("user")
                state.afterAuth(res, user?.optString("username") ?: "")
                busy = false
              } catch (e: GoogleSignIn.ProviderUnavailableException) {
                // جرّب بديل الدخول القديم على طول؛ busy يفضل شغال لحد نتيجته
                runCatching { legacyLauncher.launch(GoogleSignIn.legacySignInIntent(context)) }
                  .onFailure {
                    authError = e.message ?: "معرفناش ندخلك بجوجل، حاول تاني"
                    busy = false
                  }
              } catch (e: ApiException) {
                if (!state.handleBannedException(e)) {
                  // ما نعرضش أي رسالة إنجليزية قدام الناس أبدًا
                  authError = e.message?.takeIf { m -> m.any { it in '؀'..'ۿ' } }
                    ?: "معرفناش ندخلك بجوجل، حاول تاني"
                }
                busy = false
              } catch (e: Exception) {
                authError = e.message?.takeIf { m -> m.any { it in '؀'..'ۿ' } }
                  ?: "معرفناش ندخلك بجوجل، حاول تاني"
                busy = false
              }
            }
          },
          enabled = !busy,
          modifier = Modifier.fillMaxWidth().height(56.dp),
          shape = RoundedCornerShape(28.dp),
          colors = androidx.compose.material3.ButtonDefaults.buttonColors(
            containerColor = Color.White, contentColor = Color(0xFF1F1F1F),
            disabledContainerColor = Color.White,
            disabledContentColor = Color(0xFF1F1F1F)),
          elevation = androidx.compose.material3.ButtonDefaults.buttonElevation(
            defaultElevation = 1.dp),
        ) {
          GoogleGLogo(Modifier.size(22.dp))
          Spacer(Modifier.width(12.dp))
          Text(
            if (busy) "بنسجل دخولك، استنى لحظة…"
            else if (state.language == "en") "Continue with Google"
            else "المتابعة مع Google",
            fontWeight = FontWeight.Medium, fontSize = 17.sp,
            color = Color(0xFF1F1F1F))
        }
      }
    }
    Spacer(Modifier.height(16.dp))
    Text("الفلوس في إقرأ تشجيع على قراءة القرآن فقط",
      fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center)
    Spacer(Modifier.height(88.dp))
  }
  // أيقونة واتساب الدعم على الشمال عند تسجيل الدخول (أحمد 1.0.55):
  // شمال فعلي مهما كانت لغة الواجهة، ونفس رقم الدعم من تحكمات الأدمن
  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Box(
      Modifier.fillMaxSize().padding(start = 20.dp, bottom = 24.dp),
      contentAlignment = Alignment.BottomStart,
    ) {
      Box(
        Modifier.size(56.dp).clip(CircleShape)
          .background(Color(0xFF25D366))
          .border(2.dp, Color.White.copy(alpha = 0.35f), CircleShape)
          .clickable(enabled = !busy, role = Role.Button) {
            runCatching {
              context.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("https://wa.me/" + state.supportWhatsappIntl)))
            }
          },
        contentAlignment = Alignment.Center,
      ) {
        Image(
          painter = painterResource(R.drawable.whatsapp_white),
          contentDescription = "التواصل مع الدعم الفني واتساب",
          modifier = Modifier.size(32.dp),
        )
      }
    }
  }
  }
}


/** لازم نت (قرار أحمد النهائي 1.0.25): بلا نت البرنامج ما يشتغلش */
@Composable
fun NoInternetScreen(state: AppState) {
  val scope = rememberCoroutineScope()
  Column(
    Modifier.fillMaxSize().padding(28.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Image(
      painter = painterResource(R.drawable.login_hero),
      contentDescription = "إقرأ",
      contentScale = ContentScale.Crop,
      modifier = Modifier.size(190.dp).clip(RoundedCornerShape(34.dp))
        .border(2.dp, Color(0xFFC9A227).copy(alpha = 0.82f), RoundedCornerShape(34.dp)),
    )
    Spacer(Modifier.height(26.dp))
    Text("لازم نت عشان البرنامج يشتغل", fontSize = 24.sp,
      fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
      color = MaterialTheme.colorScheme.onSurface)
    Spacer(Modifier.height(12.dp))
    Text("شغّل النت وارجع، عشان قراءتك وجواهرك تتاخد على طول مباشر وتثبت عندك",
      fontSize = 16.sp, textAlign = TextAlign.Center,
      color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(28.dp))
    Button(
      onClick = { scope.launch { state.checkConnection() } },
      enabled = !state.netChecking,
      modifier = Modifier.fillMaxWidth().height(56.dp),
      shape = RoundedCornerShape(16.dp),
    ) {
      Text(if (state.netChecking) "بنتأكد من النت…" else "حاول تاني",
        fontWeight = FontWeight.Bold, fontSize = 17.sp)
    }
  }
}


/** مانع إعلانات إجباري (أحمد 1.0.33): شاشة كاملة في مكانها، بلا رسائل طايرة ولا اهتزاز */
@Composable
fun AdBlockScreen(state: AppState) {
  val scope = rememberCoroutineScope()
  val context = LocalContext.current
  Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Image(
      painter = painterResource(R.drawable.login_hero),
      contentDescription = "إقرأ",
      contentScale = ContentScale.Crop,
      modifier = Modifier.size(170.dp).clip(RoundedCornerShape(34.dp))
        .border(2.dp, Color(0xFFC9A227).copy(alpha = 0.82f), RoundedCornerShape(34.dp)),
    )
    Spacer(Modifier.height(24.dp))
    Text("اقفل مانع الإعلانات عشان البرنامج يشتغل", fontSize = 23.sp,
      fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
      color = MaterialTheme.colorScheme.onSurface)
    Spacer(Modifier.height(14.dp))
    Text(
      "الإعلانات هي اللي بتموّل جواهر القراءة، فالبرنامج ما بيشتغلش ومانع الإعلانات شغال.\n\n" +
      "اعمل كده خطوة خطوة:\n" +
      "1) افتح إعدادات الموبايل\n" +
      "2) الشبكة والإنترنت (أو الاتصالات)\n" +
      "3) DNS الخاص\n" +
      "4) اختار «إيقاف» أو «تلقائي»\n" +
      "5) اقفل أي تطبيق حجب إعلانات أو VPN مانع شغال عندك\n\n" +
      "وبعدين دوس «حاول تاني» وهيدخلك على طول.",
      fontSize = 16.sp, textAlign = TextAlign.Center,
      color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(24.dp))
    Button(
      onClick = { scope.launch { state.checkConnection(); state.checkAdBlock() } },
      enabled = !state.adBlockChecking,
      modifier = Modifier.fillMaxWidth().height(56.dp),
      shape = RoundedCornerShape(16.dp),
    ) {
      Text(if (state.adBlockChecking) "بنتأكد…" else "حاول تاني",
        fontWeight = FontWeight.Bold, fontSize = 17.sp)
    }
    Spacer(Modifier.height(10.dp))
    TextButton(onClick = {
      runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW,
          Uri.parse("https://www.youtube.com/results?search_query=" +
            Uri.encode("طريقة إيقاف مانع الإعلانات DNS الخاص أندرويد"))))
      }
    }) { Text("شوف شرح بالفيديو على يوتيوب") }
  }
}

@Composable
fun MainScaffold(state: AppState) {
  val me = state.me
  // إعلان فيديو مرة واحدة بس كل ساعة عند التنقل بين الخانات،
  // ومستحيل يظهر داخل جلسة الميكروفون/القراءة حتى لو الساعة جت.
  val adContext = LocalContext.current
  var showVideoAd by remember { mutableStateOf(false) }
  var showExitConfirm by remember { mutableStateOf(false) }
  var lastScreen by remember { mutableStateOf(state.screen) }
  LaunchedEffect(state.screen) {
    val navigated = state.screen != lastScreen
    lastScreen = state.screen
    val suppressAd = state.suppressNextVideoAd
    if (navigated) state.suppressNextVideoAd = false
    if (navigated && !suppressAd && state.screen != Screen.BROADCASTS && state.screen != Screen.MEMORIZATION && state.tourStep < 0 && !state.readingActive && !state.memorizationActive &&
      state.featureEnabled("ads_enabled") &&
      VideoAdGate.due(adContext, me?.username ?: "")) {
      VideoAdGate.markShown(adContext, me?.username ?: "")
      showVideoAd = true
    }
  }
  LaunchedEffect(state.readingActive, state.memorizationActive) {
    if (state.readingActive || state.memorizationActive) {
      showVideoAd = false
    }
  }
  // البنر يختفي بصريًا فور ضغطة المايك، لكن تدمير WebView
  // يتأجل لحد ما جلسة المحرك تستقر. تدميره في نفس لحظة
  // تخصيص Tilawa كان مرشح خروج على M31 في 1.0.65. لو
  // الجلسة وقفت بسرعة، البنر يرجع من غير تدمير وإعادة تحميل.
  var bannerMounted by remember { mutableStateOf(true) }
  LaunchedEffect(state.readingActive) {
    if (state.readingActive) {
      kotlinx.coroutines.delay(6_000L)
      if (state.readingActive) bannerMounted = false
    } else {
      bannerMounted = true
    }
  }
  // البنر والتنقل يختفوا وقت جلسة القراءة ويرجعوا فورًا بعدها.
  // وقت القفل أزرار التنقل تفضل موجودة عادي (أحمد 2026-12-28):
  // القفل بيمنع الخروج من البرنامج بس، والتحكم في البرنامج كله
  // براحته، فالقفل ما يخفيش التنقل ولا يثبّت شاشة القراءة.
  val showBottomBar = !state.readingActive && !state.memorizationActive
  // بالعرض في القراءة (أحمد 1.0.60): شريط علوي مضغوط بنفس
  // الجواهر والليفل والجرس، والبنر يختفي بالعرض في القراءة
  // بس عشان سطور المصحف تاخد الارتفاع القصير والأيقونات تحت
  // ما تضايقش القراءة؛ التنقل السفلي يفضل
  val landscapeReading =
    LocalConfiguration.current.orientation ==
      Configuration.ORIENTATION_LANDSCAPE &&
      LocalConfiguration.current.screenHeightDp < 560 &&
      (state.screen == Screen.READING ||
        state.screen == Screen.MEMORIZATION)
  // المستخدم الجديد يدخل على الخانات نفسها بجولة شرح (أحمد 1.0.45)
  val childLockContext = LocalContext.current
  LaunchedEffect(Unit) {
    ChildLock.load(childLockContext)
    ChildLock.syncPending(childLockContext)
    // لو البرنامج اتفتح والقفل لسه مفعّل، نرجّع تثبيت الشاشة
    // بس من غير ما نفرض شاشة القراءة: التنقل شغال عادي وقت
    // القفل والتحكم في البرنامج كله براحته (أحمد 2026-12-28).
    if (ChildLock.locked) {
      ChildLock.lock(childLockContext)
    }
    if (!state.onboardingSeen && state.tourStep < 0) state.startTour()
  }
  // زر الرجوع (أحمد 1.0.62): جوه الجولة يلغيها، والإعلان يقفله،
  // والخانات الفرعية ترجع لشاشة القراءة زي ما هي، ولو الرجوع
  // هيخرج من البرنامج خالص — ومنه أثناء جلسة قراءة — يظهر تأكيد
  // خروج الأول فما يخرجش بالغلط. الحوارات والقوائم الداخلية
  // بتقفل نفسها بالرجوع قبل ما يوصل هنا.
  BackHandler(enabled = state.screen != Screen.MEMORIZATION) {
    when {
      showExitConfirm -> showExitConfirm = false
      state.tourStep >= 0 -> state.cancelTour()
      showVideoAd -> showVideoAd = false
      // الرجوع جوه البرنامج شغال عادي حتى وقت القفل، والقفل
      // بيمنع الخروج بس: الرجوع اللي هيخرج من البرنامج خالص
      // يقف وقت القفل، وفك القفل بالباسورد (أحمد 2026-12-28).
      state.screen != Screen.READING -> state.screen = Screen.READING
      ChildLock.locked -> Unit
      else -> showExitConfirm = true
    }
  }
  Scaffold(
    containerColor = Color.Transparent,
    topBar = {
      Column {
      if (state.screen == Screen.MEMORIZATION) {
        MemorizationTopBar(state, compact = landscapeReading)
      } else Row(
        Modifier.fillMaxWidth().padding(
          horizontal = 14.dp,
          vertical = if (landscapeReading) 2.dp else 10.dp,
        ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        // الليفل على الشمال (آخر الصف في RTL) والجواهر على اليمين (أول الصف)
        // الضغط على عدّاد الجواهر يحوّل لشاشة السحب مباشرة
        // (خارج جلسة القراءة حتى لا نقاطع القارئ)
        GemCounter(
          me?.gems ?: 0,
          Modifier.clickable(enabled = !state.readingActive) {
            state.accountTab = 3
            state.screen = Screen.ACCOUNT
          },
        )
        if (!landscapeReading) Text(
          "إقرأ",
          fontSize = 22.sp, fontWeight = FontWeight.ExtraBold,
          color = MaterialTheme.colorScheme.primary,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
          // الجرس يختفي أثناء جلسة القراءة حتى لا يقاطع القارئ
          if (state.readingActive) Spacer(Modifier.width(48.dp))
          else Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            IconButton(onClick = { state.screen = Screen.BROADCASTS },
              modifier = Modifier.size(56.dp)) {
              // الجرس أصفر دهبي (أحمد 1.0.53)
              Icon(Icons.Rounded.Notifications, contentDescription = "الإذاعة",
                tint = Color(0xFFE3A008), modifier = Modifier.size(30.dp))
            }
            // شارة العدد حمرا والرقم جواها تحت الجرس (أحمد 1.0.53)
            if (state.unreadBroadcasts > 0) {
              Box(
                Modifier.align(Alignment.BottomCenter)
                  .clip(CircleShape)
                  .background(Color(0xFFE53935))
                  .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape)
                  .padding(horizontal = 6.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
              ) {
                Text(state.unreadBroadcasts.toString(), color = Color.White,
                  fontSize = 11.sp, fontWeight = FontWeight.Bold)
              }
            }
          }
          Spacer(Modifier.width(4.dp))
          LevelBadge(me?.effectiveReadingXpGems ?: 0, state.levelGems, serverLevel = me?.level)
        }
      }
      }
    },
    bottomBar = {
      Column {
        if (bannerMounted) {
          FixedAdBanner(
            visible = state.featureEnabled("ads_enabled") &&
              !state.readingActive && !state.memorizationActive && !landscapeReading,
            refreshKey = state.screen.name,
          )
        }
        if (showBottomBar) {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)) {
          NavigationBarItem(
            selected = state.screen == Screen.READING || state.screen == Screen.TASKS || state.screen == Screen.WIRDI,
            onClick = { state.screen = Screen.READING },
            icon = { NavIcon(Icons.Rounded.MenuBook, state.screen == Screen.READING || state.screen == Screen.TASKS || state.screen == Screen.WIRDI) },
            label = { Text("إقرأ") },
          )
          NavigationBarItem(
            selected = state.screen == Screen.ACCOUNT,
            onClick = { state.accountTab = 0; state.screen = Screen.ACCOUNT },
            icon = { NavIcon(Icons.Rounded.Person, state.screen == Screen.ACCOUNT) },
            label = { Text("حسابي") },
          )
          if (state.memorizationConfig.enabled) {
            NavigationBarItem(
              selected = state.screen == Screen.MEMORIZATION,
              onClick = { state.screen = Screen.MEMORIZATION },
              icon = {
                BadgedBox(badge = {
                  // الابن: شارة حمرا بعدد مهامه. الأب: شارة
                  // خضرا بعدد المهام الجارية اللي بعتها.
                  // كل واحدة تتشال لوحدها لما تخلص أو مفيش.
                  val childTaskCount =
                    me?.incomingEncouragements?.size ?: 0
                  val fatherTaskCount =
                    me?.outgoingEncouragements?.size ?: 0
                  Row {
                    if (childTaskCount > 0) {
                      Badge(
                        containerColor = Color(0xFFDC2626),
                        contentColor = Color.White,
                      ) { Text(childTaskCount.toString()) }
                    }
                    if (fatherTaskCount > 0) {
                      Badge(
                        containerColor = Color(0xFF16A34A),
                        contentColor = Color.White,
                      ) { Text(fatherTaskCount.toString()) }
                    }
                  }
                }) {
                  NavIcon(
                    Icons.Rounded.AutoStories,
                    state.screen == Screen.MEMORIZATION,
                  )
                }
              },
              label = {
                Text(
                  "حفظ ومراجعة",
                  fontSize = 10.sp,
                  maxLines = 1,
                  softWrap = false,
                )
              },
            )
          }
          NavigationBarItem(
            selected = state.screen == Screen.LEADERBOARD,
            onClick = { state.screen = Screen.LEADERBOARD },
            icon = { NavIcon(Icons.Rounded.EmojiEvents, state.screen == Screen.LEADERBOARD) },
            label = { Text("الترتيب") },
          )
          NavigationBarItem(
            selected = state.screen == Screen.SETTINGS ||
              state.screen == Screen.ADMIN,
            onClick = { state.screen = Screen.SETTINGS },
            icon = {
              BadgedBox(badge = {
                if (me?.canAdmin == true &&
                    state.adminPendingWithdrawals > 0) {
                  Badge(
                    containerColor = Color(0xFFC2410C),
                    contentColor = Color.White,
                  ) { Text(state.adminPendingWithdrawals.toString()) }
                }
              }) {
                NavIcon(
                  Icons.Rounded.Settings,
                  state.screen == Screen.SETTINGS ||
                    state.screen == Screen.ADMIN,
                )
              }
            },
            label = { Text("الإعدادات") },
          )
        }
        }
      }
    },
  ) { padding ->
    Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
      Box(Modifier.fillMaxSize().widthIn(max = 760.dp)) {
      androidx.compose.runtime.key(state.screen) {
        ScreenEnter {
      when (state.screen) {
        Screen.READING -> ReadingScreen(state)
        Screen.TASKS -> DailyTasksScreen(state)
        Screen.WIRDI -> WirdiScreen(state)
        Screen.ACCOUNT -> AccountScreen(state)
        Screen.MEMORIZATION -> MemorizationScreen(state)
        Screen.LEADERBOARD -> LeaderboardScreen(state)
        Screen.BROADCASTS -> BroadcastsScreen(state)
        Screen.SETTINGS -> SettingsScreen(state)
        Screen.ADMIN -> if (me?.canAdmin == true) AdminScreen(state) else ReadingScreen(state)
      }
        }
      }
      }
    }
  }
  if (showExitConfirm) {
    AlertDialog(
      onDismissRequest = { showExitConfirm = false },
      shape = RoundedCornerShape(26.dp),
      containerColor = MaterialTheme.colorScheme.surface,
      icon = {
        Box(
          Modifier.size(58.dp).clip(CircleShape)
            .background(Color(0xFF0B7A67))
            .border(1.5.dp, Color(0xFFC9A227), CircleShape),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            Icons.Rounded.MenuBook, contentDescription = null,
            tint = Color.White, modifier = Modifier.size(30.dp),
          )
        }
      },
      title = {
        Text(
          "أنت عايز تخرج من البرنامج؟",
          fontWeight = FontWeight.ExtraBold, fontSize = 20.sp,
          textAlign = TextAlign.Center,
          modifier = Modifier.fillMaxWidth(),
        )
      },
      text = {
        Text(
          "جواهرك وموضعك في القراءة محفوظين زي ما هما.",
          textAlign = TextAlign.Center,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.fillMaxWidth(),
        )
      },
      confirmButton = {
        Button(
          onClick = {
            showExitConfirm = false
            (adContext as? ComponentActivity)?.finish()
          },
          shape = RoundedCornerShape(14.dp),
          colors = ButtonDefaults.buttonColors(
            containerColor = Color(0xFF0B7A67),
            contentColor = Color.White,
          ),
        ) { Text("موافق", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
      },
      dismissButton = {
        OutlinedButton(
          onClick = { showExitConfirm = false },
          shape = RoundedCornerShape(14.dp),
        ) { Text("لا", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
      },
    )
  }
  if (state.tourStep >= 0) TourOverlay(state)
  if (showVideoAd && state.tourStep < 0 && !state.readingActive && !state.memorizationActive) {
    VideoAdOverlay(onClose = { showVideoAd = false })
  }
}


/**
 * جولة شرح على الخانات نفسها (أحمد 1.0.45) بدل شرح أول مرة القديم:
 * إقرأ ثم حسابي ثم الترتيب ثم الإعدادات، زرار أخضر واحد «التالي»
 * وآخر خطوة «إنهاء». الشاشة الحقيقية باينة ورا بطاقة الشرح.
 */
@Composable
private fun TourOverlay(state: AppState) {
  val steps = listOf(
    Triple("خانة إقرأ — هنا هتقرأ", Icons.Rounded.MenuBook,
      "دي صفحة مصحف حقيقية، والقراءة بالترتيب من الفاتحة للناس وبعدين ختمة جديدة.\n" +
      "🎙️ رسمة المايك الحمرا: دوس عليها واقرأ بصوتك كلمة كلمة بالترتيب، اللي قلته هيبهت واللي لسه هتقوله ظاهر واضح، وكل حرف صح بجوهرة بتتضاف أول ما الآية تكمل.\n" +
      "🔊 الزرار الأخضر اللي جنب المايك: لسماع الشيخ، بيبدأ من قبل الكلمة اللي واقف عندها ويكمل لآخر الآية، وتقدر توقفه بإيدك وتقرأ أنت."),
    Triple("خانة حسابي — جواهرك وفلوسك", Icons.Rounded.Person,
      "صورتك فوق: دوس على الكاميرا وغيّرها بأي صورة في أي وقت. واسمك دوس عليه وغيّره براحتك.\n" +
      "تحت الصورة جواهرك = فلوسك على طول، وهتشوف إجمالي سحبك وإجمالي تبرعك للبرنامج.\n" +
      "من «تبرع» تقدر تتبرع للبرنامج أو لشخص بشرط يقرأ عدد صفحات في مدة تختارها، ومن «شحن» تشوف أسعار شحن الجواهر وتتواصل مع الدعم واتساب.\n" +
      "ومن «سحب» تسحب على فودافون كاش لما توصل للحد الأدنى، وتشوف إثبات سحب، وبريدك والـID بتوعك بيتنسخوا بالضغط عليهم."),
    Triple("خانة الترتيب — مين بيقرأ أكتر", Icons.Rounded.EmojiEvents,
      "هنا أعلى 50 قارئ، وتقدر تشوف الترتيب اليومي والأسبوعي والشهري.\n" +
      "الأول والتاني والتالت على منصة ذهبي وفضي وبرونزي، وكل واحد بإطار فخم حوالين صورته.\n" +
      "وفي مكافآت جواهر للأول والتاني والتالت في ترتيب اليوم والأسبوع والشهر، وهتشوف «الوقت المتبقي» و«مكافأة = الرقم» جنب الفائزين.\n" +
      "الترتيب بيتحدث لحظيًا أول ما تكسب جواهر، وصف «أنت» بيوريك ترتيبك وجمعت كام."),
    Triple("خانة الإعدادات — ظبطها على ذوقك", Icons.Rounded.Settings,
      "من هنا الوضع الداكن، وداكن للمصحف بس، وتذكير الورد، واللغة عربي أو إنجليزي.\n" +
      "وتختار شكل الصفحة وخط المصحف وصوت القارئ اللي يريحك، وكل اختيار بيتحفظ على حسابك.\n" +
      "وفيها «التواصل مع الدعم الفني» واتساب، وزرار «شرح طريقة الاستخدام» يعيد الجولة دي في أي وقت."),
  )
  val step = state.tourStep.coerceIn(0, steps.lastIndex)
  val (title, icon, body) = steps[step]
  Box(
    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
      .clickable(enabled = false) {},
    contentAlignment = Alignment.BottomCenter,
  ) {
    Card(
      Modifier.fillMaxWidth().widthIn(max = 640.dp)
        .padding(horizontal = 16.dp, vertical = 96.dp),
      shape = RoundedCornerShape(22.dp),
      colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surface),
    ) {
      Column(Modifier.padding(20.dp).heightIn(max = 560.dp)
        .verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Box(
            Modifier.size(46.dp).clip(CircleShape)
              .background(Color(0xFF0B7A67)),
            contentAlignment = Alignment.Center,
          ) {
            Icon(icon, contentDescription = null, tint = Color.White,
              modifier = Modifier.size(26.dp))
          }
          Spacer(Modifier.width(12.dp))
          Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp,
            modifier = Modifier.weight(1f))
          Text("${step + 1} / ${steps.size}", fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(12.dp))
        Text(body, fontSize = 15.5.sp, lineHeight = 26.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(14.dp))
        Row(
          horizontalArrangement = Arrangement.spacedBy(7.dp),
          modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
          steps.indices.forEach { i ->
            Box(
              Modifier.size(if (i == step) 26.dp else 9.dp, 9.dp)
                .clip(RoundedCornerShape(50))
                .background(
                  if (i == step) Color(0xFF16A34A)
                  else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)))
          }
        }
        Spacer(Modifier.height(14.dp))
        Button(
          onClick = { state.advanceTour() },
          modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
          shape = RoundedCornerShape(16.dp),
          colors = ButtonDefaults.buttonColors(
            containerColor = Color(0xFF16A34A), contentColor = Color.White),
        ) {
          Text(if (step < steps.lastIndex) "التالي" else "إنهاء",
            fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
        }
      }
    }
  }
}

/**
 * شريط الحفظ والمراجعة العلوي: تفاحة يمين، تقدم أحمر/برتقالي
 * يمتلئ من اليمين للشمال وجواه النسبة، وبطيخة شمال بعدد
 * المرات المتبقية. عدّاد الجواهر والليفل ما يظهروش هنا خالص.
 */
@Composable
private fun MemorizationTopBar(state: AppState, compact: Boolean) {
  val percent = state.memorizationProgressPercent.coerceIn(0, 100)
  val remaining = state.memorizationRemainingRepetitions.coerceAtLeast(0)
  val appleScale = remember { Animatable(1f) }
  val watermelonScale = remember { Animatable(1f) }
  LaunchedEffect(state.memorizationApplePulse) {
    if (state.memorizationApplePulse == 0) return@LaunchedEffect
    appleScale.snapTo(0.82f)
    appleScale.animateTo(1.42f, tween(150))
    appleScale.animateTo(1f, tween(240))
  }
  LaunchedEffect(state.memorizationWatermelonPulse) {
    if (state.memorizationWatermelonPulse == 0) return@LaunchedEffect
    watermelonScale.snapTo(0.88f)
    watermelonScale.animateTo(1.28f, tween(170))
    watermelonScale.animateTo(1f, tween(280))
  }
  Row(
    Modifier.fillMaxWidth().padding(
      horizontal = 14.dp,
      vertical = if (compact) 2.dp else 10.dp,
    ),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      "🍎",
      fontSize = if (compact) 28.sp else 34.sp,
      modifier = Modifier.scale(appleScale.value)
        .onGloballyPositioned { coords ->
          val center = coords.positionInRoot() + Offset(
            coords.size.width / 2f, coords.size.height / 2f,
          )
          val old = state.memorizationAppleIconCenterInRoot
          if (old == null ||
            kotlin.math.abs(old.x - center.x) > 0.5f ||
            kotlin.math.abs(old.y - center.y) > 0.5f
          ) {
            state.memorizationAppleIconCenterInRoot = center
          }
        },
    )
    Spacer(Modifier.width(8.dp))
    Box(
      Modifier.weight(1f).height(if (compact) 30.dp else 36.dp)
        .clip(RoundedCornerShape(999.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant)
        .border(
          1.5.dp,
          Color(0xFFC9A227).copy(alpha = 0.85f),
          RoundedCornerShape(999.dp),
        ),
      contentAlignment = Alignment.Center,
    ) {
      if (percent > 0) {
        Box(
          Modifier.align(Alignment.CenterStart)
            .fillMaxWidth(percent / 100f)
            .height(if (compact) 30.dp else 36.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(
              Brush.horizontalGradient(
                listOf(Color(0xFFDC2626), Color(0xFFF97316))
              )
            )
        )
      }
      Text(
        "$percent٪",
        fontSize = 16.sp,
        fontWeight = FontWeight.ExtraBold,
        color = if (percent >= 45) Color.White
          else MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
      )
    }
    Spacer(Modifier.width(8.dp))
    Row(
      Modifier.scale(watermelonScale.value)
        .clip(RoundedCornerShape(999.dp))
        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
        .border(
          1.5.dp,
          Color(0xFF16A34A).copy(alpha = 0.75f),
          RoundedCornerShape(999.dp),
        )
        .padding(horizontal = 8.dp, vertical = 3.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        "🍉",
        fontSize = if (compact) 24.sp else 29.sp,
        modifier = Modifier.onGloballyPositioned { coords ->
          val center = coords.positionInRoot() + Offset(
            coords.size.width / 2f, coords.size.height / 2f,
          )
          val old = state.memorizationWatermelonIconCenterInRoot
          if (old == null ||
            kotlin.math.abs(old.x - center.x) > 0.5f ||
            kotlin.math.abs(old.y - center.y) > 0.5f
          ) {
            state.memorizationWatermelonIconCenterInRoot = center
          }
        },
      )
      Spacer(Modifier.width(3.dp))
      Text(
        remaining.toString(),
        fontSize = 16.sp,
        fontWeight = FontWeight.ExtraBold,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
      )
    }
  }
}

/** أيقونة تنقل سفلي ثابتة. */
@Composable
private fun NavIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean) {
  // 1.0.70: أيقونة التنقل ثابتة بلا نطة أو تكبير متحرك.
  Icon(icon, contentDescription = null)
}

/** دخول شاشة ثابت فوري (1.0.70) بلا انزلاق أو شفافية متحركة. */
@Composable
private fun ScreenEnter(content: @Composable () -> Unit) {
  Box(Modifier.fillMaxSize()) { content() }
}

/**
 * كشف تعديل/نسخ مكررة (أحمد 1.0.25): توقيع التطبيق لازم يكون
 * توقيعنا والحزمة com.iqra.app، ولو اتعدلت النسخة ما تفتحش خالص.
 * فحص محلي دفاعي؛ الحماية الأقوى على الخادم (توقيع جهاز +
 * كابتشا + ربط حساب بجهاز واحد).
 */
@Composable
private fun appIntegrityOk(): Boolean {
  val context = LocalContext.current
  return remember { Integrity.isOriginal(context) }
}

@Composable
private fun TamperedScreen() {
  val context = LocalContext.current
  Column(
    Modifier.fillMaxSize().padding(28.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Text("انت عملت حاجة غلط", fontSize = 24.sp,
      fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
      color = MaterialTheme.colorScheme.onSurface)
    Spacer(Modifier.height(12.dp))
    Text("النسخة دي مش أصلية، حمّل النسخة الأصلية عشان حسابك وجواهرك يبقوا في أمان",
      fontSize = 16.sp, textAlign = TextAlign.Center,
      color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(24.dp))
    Button(onClick = {
      runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Api.BASE)))
      }
    }) { Text("حمّل النسخة الأصلية") }
  }
}

