package com.iqra.app

import android.Manifest
import android.content.Intent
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
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.iqra.app.data.Api
import com.iqra.app.ui.AccountScreen
import com.iqra.app.ui.FixedAdBanner
import com.iqra.app.ui.VideoAdGate
import com.iqra.app.ui.VideoAdOverlay
import com.iqra.app.ui.AdminScreen
import com.iqra.app.ui.BroadcastsScreen
import com.iqra.app.ui.FlyingGems
import com.iqra.app.ui.GemCounter
import com.iqra.app.ui.IqraTheme
import com.iqra.app.ui.TouchSparkleOverlay
import com.iqra.app.ui.LeaderboardScreen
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
    state = AppState(this)
    if (intent?.getBooleanExtra("open_broadcasts", false) == true) {
      state.screen = Screen.BROADCASTS
    }
    setContent {
      CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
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
    }
  }

  override fun onStop() {
    // الخروج من التطبيق يقفل الميكروفون والجلسة تمامًا (أحمد 1.0.28)
    // فلا يفضل شغال لوحده في الخلفية أبدًا.
    if (::state.isInitialized) {
      runCatching { state.tilawa.stopSession() }
      runCatching { state.reciterPlayer.stop() }
      state.readingActive = false
    }
    super.onStop()
  }

  override fun onDestroy() {
    if (::state.isInitialized) {
      runCatching { state.reciterPlayer.stop() }
      runCatching { state.tilawa.stopSession() }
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
      when {
        !appIntegrityOk() -> TamperedScreen()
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
        !state.onboardingSeen -> OnboardingScreen(state)
        state.me?.banned == true -> BannedScreen(state)
        else -> MainScaffold(state)
      }
      FlyingGems(state.gemBurst, Modifier.fillMaxSize())
      TurnstilePool.InvisibleHost()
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
  val transition = rememberInfiniteTransition(label = "bootBoil")
  val phase by transition.animateFloat(
    initialValue = 0f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(
      tween(2400, easing = LinearEasing), RepeatMode.Restart,
    ),
    label = "bootBoilPhase",
  )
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
  Column(
    Modifier.fillMaxSize().padding(28.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Icon(Icons.Rounded.Block, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(64.dp))
    Spacer(Modifier.height(14.dp))
    Text("حسابك موقوف", style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(8.dp))
    Text("الإدارة وقفت حسابك. لو شايف إن ده غلط، تواصل مع الإدارة.",
      textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(20.dp))
    OutlinedButton(onClick = { state.logout() }, shape = RoundedCornerShape(14.dp)) {
      Text("تسجيل الخروج")
    }
  }
}

@Composable
fun OnboardingScreen(state: AppState) {
  var page by remember { mutableIntStateOf(0) }
  val pages = listOf(
    Triple(Icons.Rounded.MenuBook, "أهلًا بيك في إقرأ",
      "هنا هتقرأ القرآن آية آية، من الفاتحة لحد الناس، وبعدين تبدأ ختمة جديدة. مفيش اختيار سورة ومفيش تخطي، عشان تختم بجد."),
    Triple(Icons.Rounded.Notifications, "كل حرف صح بجوهرة",
      "اقرأ الآية بصوتك، والتطبيق هيسمعك ويتابعك كلمة كلمة بالترتيب. أول ما تخلّص الآية كلها، الجواهر هتتضاف على طول."),
    Triple(Icons.Rounded.EmojiEvents, "الجواهر بتتحول لفلوس",
      "كل ${com.iqra.app.data.fmt(state.gemsPerEgp)} جوهرة = 1 جنيه، وتقدر تسحب من ${com.iqra.app.data.fmt(state.minWithdrawGems)} جوهرة على فودافون كاش. الفلوس دي تشجيع على قراءة القرآن بس."),
    Triple(Icons.Rounded.Person, "مش عارف تقرأ؟ اسمع الأول",
      "دوس اسمع الآية وهيقرأ لك من الكلمة اللي قبل اللي واقف عندها، ثم اللي واقف عندها ويكمل لحد آخر الآية بصوت مشاري راشد العفاسي أو قراء تانيين، وتقدر توقفه بإيدك وقت ما تحب وتقرأ أنت. الهدف إنك تقرأ، مش تسمع بس."),
  )
  // مقاسات تلقائية: المحتوى يتوسّط ويتدرج مع عرض الشاشة وارتفاعها،
  // والزرار ثابت تحت داخل منطقة الأمان، والمحتوى يتمرر لو الخط كبير.
  BoxWithConstraints(Modifier.fillMaxSize()) {
    val compact = maxHeight < 640.dp
    val titleSize = when {
      maxWidth < 340.dp -> 26.sp
      maxWidth > 600.dp -> 36.sp
      else -> 31.sp
    }
    Column(
      Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Row(Modifier.fillMaxWidth().widthIn(max = 560.dp),
        horizontalArrangement = Arrangement.End) {
        TextButton(
          onClick = { state.finishOnboarding() },
          modifier = Modifier.heightIn(min = 48.dp),
        ) { Text("تخطي الشرح", fontSize = 16.sp) }
      }
      Column(
        Modifier.weight(1f).fillMaxWidth().widthIn(max = 560.dp)
          .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
      ) {
        val (icon, title, body) = pages[page]
        Box(
          Modifier.size(if (compact) 76.dp else 104.dp).clip(CircleShape)
            .background(Brush.linearGradient(
              listOf(Color(0xFF06222B), Color(0xFF0B7A67), Color(0xFFC9A227)))),
          contentAlignment = Alignment.Center,
        ) {
          Icon(icon, contentDescription = null, tint = Color(0xFFF3D27A),
            modifier = Modifier.size(if (compact) 38.dp else 52.dp))
        }
        Spacer(Modifier.height(if (compact) 14.dp else 22.dp))
        Text(title, fontSize = titleSize, lineHeight = titleSize * 1.35f,
          fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(body, textAlign = TextAlign.Center, fontSize = 17.sp, lineHeight = 28.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
          pages.indices.forEach { i ->
            Box(
              Modifier.size(if (i == page) 26.dp else 9.dp, 9.dp)
                .clip(RoundedCornerShape(50))
                .background(
                  if (i == page) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                )
            )
          }
        }
      }
      Spacer(Modifier.height(12.dp))
      Button(
        onClick = {
          if (page < pages.lastIndex) page++
          else state.finishOnboarding()
        },
        modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp).heightIn(min = 58.dp),
        shape = RoundedCornerShape(16.dp),
      ) {
        Text(if (page < pages.lastIndex) "التالي" else "يلا نبدأ نقرأ",
          fontWeight = FontWeight.Bold, fontSize = 17.sp)
      }
      Spacer(Modifier.height(8.dp))
    }
  }
}

@Composable
fun AuthScreen(state: AppState) {
  val scope = rememberCoroutineScope()
  var registerMode by remember { mutableStateOf(false) }
  var username by remember { mutableStateOf("") }
  var password by remember { mutableStateOf("") }
  var busy by remember { mutableStateOf(false) }
  var authError by remember { mutableStateOf("") }

  Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    // صورة إقرأ الرسمية بحجم واضح في الدخول وإنشاء الحساب،
    // مربعة 1:1 كما هي بلا تشويه ولا قص
    Image(
      painter = painterResource(R.drawable.login_hero),
      contentDescription = "إقرأ — القرآن الكريم",
      contentScale = ContentScale.Crop,
      modifier = Modifier.size(236.dp)
        .clip(RoundedCornerShape(30.dp))
        .border(1.5.dp, Color(0xFFC9A227).copy(alpha = 0.65f),
          RoundedCornerShape(30.dp)),
    )
    Spacer(Modifier.height(18.dp))
    Text("إقرأ", style = MaterialTheme.typography.headlineLarge, fontSize = 40.sp)
    Text("القرآن الكريم • اقرأ واكسب جواهر ",
      color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(28.dp))

    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
      Column(Modifier.padding(20.dp)) {
        Text(if (registerMode) "اعمل حساب جديد" else "سجل دخولك",
          style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
          value = username,
          onValueChange = { username = it.trim() },
          label = { Text("اسم المستخدم") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(14.dp),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
          value = password,
          onValueChange = { password = it },
          label = { Text("كلمة السر") },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(14.dp),
        )
        if (authError.isNotBlank()) {
          Spacer(Modifier.height(10.dp))
          Text(authError, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        }
        Spacer(Modifier.height(16.dp))
        Button(
          onClick = {
            if (username.length < 3) {
              authError = "اسم المستخدم لازم يكون 3 حروف على الأقل"
              return@Button
            }
            if (password.length < 6) {
              authError = "كلمة السر لازم تكون 6 حروف على الأقل"
              return@Button
            }
            authError = ""
            busy = true
            scope.launch {
              try {
                val res = if (registerMode)
                  Api.register(username, password, state.store.deviceId)
                else
                  Api.login(username, password, state.store.deviceId)
                state.afterAuth(res, username)
              } catch (e: Exception) {
                authError = e.message ?: "معرفناش نسجل دخولك، حاول تاني"
              } finally { busy = false }
            }
          },
          enabled = !busy,
          modifier = Modifier.fillMaxWidth().height(56.dp),
          shape = RoundedCornerShape(16.dp),
        ) {
          Text(if (busy) "لحظة واحدة…" else if (registerMode) "اعمل الحساب وابدأ" else "دخول",
            fontWeight = FontWeight.Bold, fontSize = 17.sp)
        }
        Spacer(Modifier.height(8.dp))
        TextButton(
          onClick = { registerMode = !registerMode },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(if (registerMode) "عندك حساب؟ سجل دخولك"
          else "لسه معندكش حساب؟ اعمل حساب جديد")
        }
      }
    }
    Spacer(Modifier.height(16.dp))
    Text("الفلوس في إقرأ تشجيع على قراءة القرآن فقط ",
      fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center)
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
  var lastScreen by remember { mutableStateOf(state.screen) }
  LaunchedEffect(state.screen) {
    val navigated = state.screen != lastScreen
    lastScreen = state.screen
    if (navigated && !state.readingActive &&
      state.featureEnabled("ads_enabled") &&
      VideoAdGate.due(adContext, me?.username ?: "")) {
      VideoAdGate.markShown(adContext, me?.username ?: "")
      showVideoAd = true
    }
  }
  LaunchedEffect(state.readingActive) {
    if (state.readingActive) showVideoAd = false
  }
  // زر الرجوع يرجع لشاشة القراءة بدل الخروج من التطبيق
  BackHandler(enabled = state.screen != Screen.READING) {
    state.screen = Screen.READING
  }
  Scaffold(
    containerColor = Color.Transparent,
    topBar = {
      Column {
      Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        // الليفل على الشمال (آخر الصف في RTL) والجواهر على اليمين (أول الصف)
        // الضغط على عدّاد الجواهر يحوّل لشاشة السحب مباشرة
        // (خارج جلسة القراءة حتى لا نقاطع القارئ)
        GemCounter(
          me?.gems ?: 0,
          Modifier.clickable(enabled = !state.readingActive) {
            state.accountTab = 1
            state.screen = Screen.ACCOUNT
          },
        )
        Text(
          "إقرأ",
          fontSize = 22.sp, fontWeight = FontWeight.ExtraBold,
          color = MaterialTheme.colorScheme.primary,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
          // الجرس يختفي أثناء جلسة القراءة حتى لا يقاطع القارئ
          if (state.readingActive) Spacer(Modifier.width(48.dp))
          else IconButton(onClick = { state.screen = Screen.BROADCASTS }) {
            BadgedBox(badge = {
              if (state.unreadBroadcasts > 0) {
                Badge { Text(state.unreadBroadcasts.toString()) }
              }
            }) {
              Icon(Icons.Rounded.Notifications, contentDescription = "الإذاعة",
                tint = MaterialTheme.colorScheme.primary)
            }
          }
          Spacer(Modifier.width(4.dp))
          LevelBadge(me?.totalGems ?: 0, state.levelGems, serverLevel = me?.level)
        }
      }
      }
    },
    bottomBar = {
      if (!state.readingActive) Column {
        // البنر في كل الخانات ومنها إقرأ، وبيختفي مع التنقل
        // أول ما جلسة الميكروفون تبدأ (readingActive)
        FixedAdBanner(visible = state.featureEnabled("ads_enabled"))
        NavigationBar(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)) {
          NavigationBarItem(
            selected = state.screen == Screen.READING,
            onClick = { state.screen = Screen.READING },
            icon = { NavIcon(Icons.Rounded.MenuBook, state.screen == Screen.READING) },
            label = { Text("إقرأ") },
          )
          NavigationBarItem(
            selected = state.screen == Screen.ACCOUNT,
            onClick = { state.accountTab = 0; state.screen = Screen.ACCOUNT },
            icon = { NavIcon(Icons.Rounded.Person, state.screen == Screen.ACCOUNT) },
            label = { Text("حسابي") },
          )
          NavigationBarItem(
            selected = state.screen == Screen.LEADERBOARD,
            onClick = { state.screen = Screen.LEADERBOARD },
            icon = { NavIcon(Icons.Rounded.EmojiEvents, state.screen == Screen.LEADERBOARD) },
            label = { Text("الترتيب") },
          )
          if (me?.canAdmin == true) {
            NavigationBarItem(
              selected = state.screen == Screen.ADMIN,
              onClick = { state.screen = Screen.ADMIN },
              icon = {
                BadgedBox(badge = {
                  if (state.adminPendingWithdrawals > 0) {
                    Badge(containerColor = Color(0xFFC2410C), contentColor = Color.White) { Text(state.adminPendingWithdrawals.toString()) }
                  }
                }) {
                  NavIcon(Icons.Rounded.AdminPanelSettings, state.screen == Screen.ADMIN)
                }
              },
              label = { Text("الأدمن") },
            )
          }
          NavigationBarItem(
            selected = state.screen == Screen.SETTINGS,
            onClick = { state.screen = Screen.SETTINGS },
            icon = { NavIcon(Icons.Rounded.Settings, state.screen == Screen.SETTINGS) },
            label = { Text("الإعدادات") },
          )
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
        Screen.ACCOUNT -> AccountScreen(state)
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
  if (showVideoAd && !state.readingActive) {
    VideoAdOverlay(onClose = { showVideoAd = false })
  }
}

/** أيقونة تنقل سفلي تتفاعل: تكبر بنطّة ناعمة لما تبقى مختارة */
@Composable
private fun NavIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean) {
  val scale by animateFloatAsState(
    if (selected) 1.22f else 1f,
    spring(dampingRatio = 0.45f, stiffness = 420f), label = "navIcon",
  )
  Icon(icon, contentDescription = null, modifier = Modifier.scale(scale))
}

/** دخول شاشة ناعم: انزلاق خفيف وشفافية، خفيف ولا يعلق */
@Composable
private fun ScreenEnter(content: @Composable () -> Unit) {
  val progress = remember { androidx.compose.animation.core.Animatable(0f) }
  LaunchedEffect(Unit) {
    progress.animateTo(1f, androidx.compose.animation.core.tween(320))
  }
  Box(
    Modifier.fillMaxSize()
      .alpha(0.35f + 0.65f * progress.value)
      .offset(
        y = ((1f - progress.value) * 14).dp
      )
  ) { content() }
}

/**
 * كشف تعديل/نسخ مكررة (أحمد 1.0.25): توقيع التطبيق لازم يكون
 * توقيعنا والحزمة com.iqra.app، ولو اتعدلت النسخة ما تفتحش خالص.
 * فحص محلي دفاعي؛ الحماية الأقوى على الخادم (توقيع جهاز +
 * كابتشا + ربط حساب بجهاز واحد).
 */
@Composable
private fun appIntegrityOk(): Boolean {
  val context = androidx.compose.ui.platform.LocalContext.current
  return remember {
    runCatching {
      if (context.packageName != "com.iqra.app") return@runCatching false
      val info = if (Build.VERSION.SDK_INT >= 28) {
        context.packageManager.getPackageInfo(
          context.packageName,
          android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES)
      } else {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(
          context.packageName,
          android.content.pm.PackageManager.GET_SIGNATURES)
      }
      val certs = if (Build.VERSION.SDK_INT >= 28) {
        info.signingInfo?.apkContentsSigners
      } else {
        @Suppress("DEPRECATION") info.signatures
      }
      val digest = certs?.firstOrNull()?.let {
        java.security.MessageDigest.getInstance("SHA-256")
          .digest(it.toByteArray())
          .joinToString("") { b -> "%02x".format(b) }
      }
      digest == "587e5f390d5005b6a11951decb7edc32d1b3fad52ef96f7ade03577678d414a9"
    }.getOrDefault(true) // فشل الفحص نفسه لا يقفل على شرعي
  }
}

@Composable
private fun TamperedScreen() {
  Column(
    Modifier.fillMaxSize().padding(28.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Text("النسخة دي مش أصلية", fontSize = 24.sp,
      fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
      color = MaterialTheme.colorScheme.onSurface)
    Spacer(Modifier.height(12.dp))
    Text("حمّل «إقرأ» الأصلي من الرابط الرسمي عشان حسابك وجواهرك يبقوا في أمان",
      fontSize = 16.sp, textAlign = TextAlign.Center,
      color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}
