package com.iqra.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Star
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material.icons.rounded.MilitaryTech
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.iqra.app.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqra.app.AppState
import com.iqra.app.NetKind
import com.iqra.app.Screen
import com.iqra.app.audio.EnsembleQuranAsr
import com.iqra.app.data.Api
import com.iqra.app.data.boolOf
import com.iqra.app.data.DeviceProfile
import com.iqra.app.data.PerfTier
import com.iqra.app.data.Quran
import com.iqra.app.data.RECITERS
import com.iqra.app.data.egpShort
import com.iqra.app.data.egpText
import com.iqra.app.data.fmt
import com.iqra.app.data.items
import com.iqra.app.data.longOf
import com.iqra.app.data.relativeTime
import com.iqra.app.data.remainingTime
import com.iqra.app.data.strOf
import kotlinx.coroutines.launch
import org.json.JSONObject

// ---------------- حسابي ----------------

/**
 * عدد جسيمات زخرفة حسب قوة الجهاز (1.0.69): القوي بالعدد
 * المعتمد كاملًا، والمتوسط وضعيف الرسم ومنه M31 أقل بنفس الشكل
 * والألوان والحركة، فتقل مسارات الرسم كل إطار.
 */
@Composable
private fun decorativeCount(full: Int): Int {
  val context = LocalContext.current
  val profile = remember { DeviceProfile.current(context) }
  val factor = when {
    profile.tier == PerfTier.LOW -> 0.4f
    profile.weakGpuSoc -> 0.55f
    profile.tier == PerfTier.MEDIUM -> 0.75f
    else -> 1f
  }
  return (full * factor).toInt().coerceAtLeast(1)
}

/** شريط مية بيغلي تحت صورة البروفايل: نسبة وفاضل قد إيه */
@Composable
fun AvatarUploadBar(progress: Float, done: Boolean) {
  val shiftState = rememberDecorativePhase(1800, maxFps = 15, forceAnimated = true)
  val pct = (progress.coerceIn(0f, 1f) * 100).toInt()
  Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
    Box(
      Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(50))
        .background(Color.White.copy(alpha = 0.18f))
        .border(1.dp, Color(0xFF7DD3FC).copy(alpha = 0.8f), RoundedCornerShape(50)),
    ) {
      Box(
        Modifier.fillMaxWidth(progress.coerceIn(0.02f, 1f)).height(16.dp)
          .clip(RoundedCornerShape(50))
          .background(
            Brush.horizontalGradient(
              listOf(Color(0xFF0284C7), Color(0xFF38BDF8), Color(0xFF7DD3FC))
            )
          )
      )
      // فقاعات/موجة مية بتتحرك فوق الشريط
      Box(
        Modifier.fillMaxWidth(progress.coerceIn(0.02f, 1f)).height(6.dp)
          .align(Alignment.TopStart)
          .drawBehind {
            drawRect(Color.White.copy(alpha = 0.18f + 0.22f * shiftState.value))
          }
      )
      Text(
        if (done) "نزلت ✓ 100%" else "$pct% • فاضل ${100 - pct}%",
        color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold,
        modifier = Modifier.align(Alignment.Center),
      )
    }
  }
}


/**
 * خلفية بروفايل متحركة بهدوء: نور يتموّج ونجوم وجواهر صغيرة تطفو
 * حوالين الصورة والبطاقة. رسم Canvas خفيف واحد، بلا صور إضافية
 * وبلا زغللة، ويعمل فوق تدرج البطاقة في الفاتح والداكن.
 */
@Composable
private fun ProfileAnimatedBackground(modifier: Modifier = Modifier) {
  val phaseState = rememberDecorativePhase(9000, maxFps = 10, animated = false)
  val starCount = decorativeCount(22)
  val gemCount = decorativeCount(9)
  Canvas(modifier) {
    val phase = phaseState.value
    val w = size.width
    val h = size.height
    // هالات نور تنساب ببطء عبر البطاقة
    for (i in 0 until 3) {
      val t = (phase + i / 3f) % 1f
      val cx = w * (-0.15f + 1.3f * t)
      val cy = h * (0.18f + 0.22f * i) +
        kotlin.math.sin((phase + i * 0.37f) * 2f * Math.PI.toFloat()) * h * 0.035f
      drawCircle(
        brush = Brush.radialGradient(
          listOf(
            listOf(Color(0xFF38BDF8), Color(0xFFF3D27A), Color(0xFF35C4A5))[i]
              .copy(alpha = 0.20f),
            Color.Transparent,
          ),
          center = Offset(cx, cy),
          radius = w * 0.34f,
        ),
        radius = w * 0.34f,
        center = Offset(cx, cy),
      )
    }
    // نجوم صغيرة تلمع وتطفو
    for (i in 0 until starCount) {
      val seedX = ((i * 37) % 100) / 100f
      val seedY = ((i * 53) % 100) / 100f
      val drift = kotlin.math.sin((phase * 2f + i * 0.61f) * Math.PI.toFloat())
      val x = w * seedX + drift * 7f
      val y = h * seedY + kotlin.math.cos((phase * 2f + i * 0.43f) * Math.PI.toFloat()) * 6f
      val twinkle = 0.35f + 0.65f * kotlin.math.abs(
        kotlin.math.sin((phase * 3f + i * 0.71f) * Math.PI.toFloat())
      )
      val r = (2.2f + (i % 3) * 1.1f) * twinkle
      val star = Path().apply {
        moveTo(x, y - r * 2.2f)
        lineTo(x + r * 0.55f, y - r * 0.55f)
        lineTo(x + r * 2.2f, y)
        lineTo(x + r * 0.55f, y + r * 0.55f)
        lineTo(x, y + r * 2.2f)
        lineTo(x - r * 0.55f, y + r * 0.55f)
        lineTo(x - r * 2.2f, y)
        lineTo(x - r * 0.55f, y - r * 0.55f)
        close()
      }
      drawPath(star, Color(0xFFFDE68A).copy(alpha = 0.20f + 0.45f * twinkle))
    }
    // جواهر زرقاء صغيرة تصعد بهدوء ثم تعود من أسفل البطاقة
    for (i in 0 until gemCount) {
      val rise = (phase + i * 0.17f) % 1f
      val x = w * (0.07f + ((i * 29) % 86) / 100f) +
        kotlin.math.sin((phase * 2f + i) * Math.PI.toFloat()) * 8f
      val y = h * (1.04f - rise * 1.08f)
      val r = 5f + (i % 3) * 2.2f
      val gem = Path().apply {
        moveTo(x, y - r)
        lineTo(x + r * 0.85f, y - r * 0.15f)
        lineTo(x, y + r * 1.15f)
        lineTo(x - r * 0.85f, y - r * 0.15f)
        close()
      }
      drawPath(gem, Color(0xFF38BDF8).copy(alpha = 0.16f + 0.30f * (1f - rise)))
      drawCircle(Color.White.copy(alpha = 0.45f * (1f - rise)), r * 0.18f, Offset(x - r * 0.25f, y - r * 0.35f))
    }
  }
}


/**
 * خلفية ترتيب فخمة متحركة ومختلفة عن حسابي: أشعة ذهبية ملكية
 * تدور بهدوء من أعلى المنصة، ونجوم وجواهر صغيرة تنساب، بلا زغللة.
 */
@Composable
private fun LeaderboardAnimatedBackground(dark: Boolean, modifier: Modifier = Modifier) {
  val phaseState = rememberDecorativePhase(16000, maxFps = 10, animated = false)
  val rayCount = decorativeCount(12)
  val particleCount = decorativeCount(34)
  Canvas(modifier) {
    val phase = phaseState.value
    val w = size.width; val h = size.height
    // هالة ملكية ذهبية/فيروزية تتنفس فوق المنصة
    val breathe = 0.75f + 0.25f * kotlin.math.sin(phase * 2f * Math.PI.toFloat())
    drawCircle(
      brush = Brush.radialGradient(
        listOf(
          Color(0xFFF3D27A).copy(alpha = (if (dark) 0.24f else 0.20f) * breathe),
          Color(0xFF0B7A67).copy(alpha = if (dark) 0.16f else 0.10f),
          Color.Transparent,
        ),
        center = Offset(w * 0.5f, h * 0.16f), radius = w * 0.72f,
      ),
      radius = w * 0.72f, center = Offset(w * 0.5f, h * 0.16f),
    )
    // أشعة تتأرجح ببطء كإضاءة مسرح فخمة
    val cx = w * 0.5f; val cy = h * 0.14f
    for (i in 0 until rayCount) {
      val angle = (i / rayCount.toFloat()) * 2f * Math.PI.toFloat() +
        kotlin.math.sin(phase * 2f * Math.PI.toFloat()) * 0.10f
      val len = w * 0.62f
      val spread = 0.045f
      val ray = Path().apply {
        moveTo(cx, cy)
        lineTo(cx + kotlin.math.cos(angle - spread) * len,
          cy + kotlin.math.sin(angle - spread) * len)
        lineTo(cx + kotlin.math.cos(angle + spread) * len,
          cy + kotlin.math.sin(angle + spread) * len)
        close()
      }
      drawPath(ray, Color(0xFFF3D27A).copy(alpha = if (dark) 0.045f else 0.055f))
    }
    // قصاصات/نجوم صغيرة تنزل بهدوء وتلف
    val colors = listOf(Color(0xFFF3D27A), Color(0xFF38BDF8), Color(0xFF35C4A5), Color(0xFFF9A8D4))
    for (i in 0 until particleCount) {
      val fall = (phase * (0.55f + (i % 5) * 0.09f) + i * 0.173f) % 1f
      val x = w * (((i * 41) % 100) / 100f) +
        kotlin.math.sin((phase * 3f + i * 0.7f) * Math.PI.toFloat()) * 12f
      val y = h * fall
      val r = 2.4f + (i % 3) * 1.3f
      val alpha = (if (dark) 0.34f else 0.28f) * (1f - fall * 0.45f)
      if (i % 3 == 0) {
        val gem = Path().apply {
          moveTo(x, y - r * 1.5f); lineTo(x + r, y)
          lineTo(x, y + r * 1.7f); lineTo(x - r, y); close()
        }
        drawPath(gem, colors[i % colors.size].copy(alpha = alpha))
      } else {
        drawCircle(colors[i % colors.size].copy(alpha = alpha), r, Offset(x, y))
      }
    }
  }
}

/**
 * خلفية إعدادات متحركة تفاعلية الشكل: نجوم ثمانية إسلامية تدور
 * وموجات نور تنساب ونقاط تطفو. مختلفة عن الترتيب وحسابي، وخفيفة.
 */
@Composable
private fun SettingsAnimatedBackground(dark: Boolean, modifier: Modifier = Modifier) {
  val phaseState = rememberDecorativePhase(14000, maxFps = 10, animated = false)
  val pointCount = decorativeCount(24)
  Canvas(modifier) {
    val phase = phaseState.value
    val w = size.width; val h = size.height
    // هالات لونية تنساب عكس بعضها
    for (i in 0 until 3) {
      val t = (phase + i / 3f) % 1f
      val cx = w * (if (i % 2 == 0) -0.1f + 1.2f * t else 1.1f - 1.2f * t)
      val cy = h * (0.16f + i * 0.30f) +
        kotlin.math.sin((phase * 2f + i) * Math.PI.toFloat()) * h * 0.025f
      drawCircle(
        brush = Brush.radialGradient(
          listOf(
            listOf(Color(0xFF0B7A67), Color(0xFF7C3AED), Color(0xFFF59E0B))[i]
              .copy(alpha = if (dark) 0.20f else 0.13f),
            Color.Transparent,
          ),
          center = Offset(cx, cy), radius = w * 0.46f,
        ),
        radius = w * 0.46f, center = Offset(cx, cy),
      )
    }
    // موجات نور رفيعة تتموّج عبر الشاشة
    for (line in 0 until 4) {
      val baseY = h * (0.18f + line * 0.22f)
      val wave = Path()
      var x = 0f
      while (x <= w) {
        val y = baseY + kotlin.math.sin(
          (x / w * 2.2f + phase * 2f + line * 0.45f) * Math.PI.toFloat()
        ) * 16f
        if (x == 0f) wave.moveTo(x, y) else wave.lineTo(x, y)
        x += 18f
      }
      drawPath(
        wave,
        listOf(Color(0xFF35C4A5), Color(0xFF38BDF8), Color(0xFFF3D27A), Color(0xFFA78BFA))[line]
          .copy(alpha = if (dark) 0.16f else 0.13f),
        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.2f),
      )
    }
    // نجوم ثمانية مزخرفة تدور ببطء في أماكن ثابتة
    val centers = listOf(
      0.14f to 0.12f, 0.86f to 0.24f, 0.18f to 0.52f,
      0.84f to 0.66f, 0.50f to 0.88f,
    )
    centers.forEachIndexed { idx, (fx, fy) ->
      val cx = w * fx; val cy = h * fy
      val r = 24f + (idx % 3) * 9f
      val rot = phase * 2f * Math.PI.toFloat() * (if (idx % 2 == 0) 1f else -1f) + idx
      val star = Path()
      for (p in 0 until 16) {
        val angle = rot + p * Math.PI.toFloat() / 8f
        val rad = if (p % 2 == 0) r else r * 0.46f
        val x = cx + kotlin.math.cos(angle) * rad
        val y = cy + kotlin.math.sin(angle) * rad
        if (p == 0) star.moveTo(x, y) else star.lineTo(x, y)
      }
      star.close()
      drawPath(
        star,
        Color(0xFFC9A227).copy(alpha = if (dark) 0.20f else 0.16f),
        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f),
      )
      drawCircle(
        Color(0xFF38BDF8).copy(alpha = if (dark) 0.28f else 0.20f),
        3.5f, Offset(cx, cy),
      )
    }
    // نقاط نور تطفو لفوق
    for (i in 0 until pointCount) {
      val rise = (phase + i * 0.137f) % 1f
      val x = w * (((i * 47) % 100) / 100f) +
        kotlin.math.sin((phase * 3f + i) * Math.PI.toFloat()) * 9f
      val y = h * (1.02f - rise * 1.04f)
      drawCircle(
        Color.White.copy(alpha = (if (dark) 0.30f else 0.22f) * (1f - rise)),
        1.8f + (i % 3), Offset(x, y),
      )
    }
  }
}

/** فرقعة شماريخ كاملة للأول فقط عند دخول الترتيب — بصرية فقط */
@Composable
private fun ChampionFireworks(trigger: Int) {
  // 1.0.70: شماريخ الأول اتوقفت بطلب أحمد؛ الترتيب ثابت بنفس الشكل.
}

@Composable
fun AccountScreen(state: AppState) {
  val me = state.me
  val scope = rememberCoroutineScope()
  val context = LocalContext.current
  var avatarPreview by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
  var avatarError by remember { mutableStateOf("") }
  var avatarProgress by remember { mutableStateOf(-1f) }
  var avatarDone by remember { mutableStateOf(false) }
  var editName by remember { mutableStateOf(false) }
  var nameDraft by remember(me?.displayName) { mutableStateOf(me?.displayName ?: "") }
  var nameError by remember { mutableStateOf("") }
  var nameSaving by remember { mutableStateOf(false) }
  var copiedWhat by remember { mutableStateOf("") }
  // اختيار صورة بروفايل: أي صورة من المعرض مهما كان حجمها/نوعها،
  // تتفك بتصغير عينة وترفع مع شريط تقدم حقيقي تحت الصورة.
  // السبب القديم لعدم ظهور حاجة: حد 2 ميجا وأنواع محدودة كانت ترفض
  // أغلب صور الموبايل بصمت تقريبًا.
  val avatarPicker = rememberLauncherForActivityResult(
    ActivityResultContracts.GetContent()
  ) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    avatarDone = false
    avatarProgress = 0.03f
    avatarError = ""
    scope.launch(kotlinx.coroutines.Dispatchers.IO) {
      suspend fun show(p: Float) =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
          avatarProgress = p
        }
      runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
          val out = ByteArrayOutputStream()
          val buf = ByteArray(65_536)
          var total = 0L
          while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            out.write(buf, 0, n); total += n
            // قراءة الصورة أول 30% من الشريط
            show(0.03f + 0.27f * minOf(1f, total / 4_000_000f))
          }
          out.toByteArray()
        } ?: error("معرفناش نقرأ الصورة، جرّب صورة تانية")
        show(0.35f)
        // فك بتصغير عينة: صورة 50 ميجا بكسل ما تستهلكش ذاكرة ولا تنهار
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) {
          "الصورة دي مش سليمة، جرّب صورة تانية"
        }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 512 &&
          bounds.outHeight / (sample * 2) >= 512) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
          ?: error("الصورة دي مش سليمة، جرّب صورة تانية")
        show(0.45f)
        val side = minOf(src.width, src.height)
        val cropped = Bitmap.createBitmap(
          src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        val scaled = Bitmap.createScaledBitmap(cropped, 256, 256, true)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 84, out)
        val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
          avatarPreview = scaled.asImageBitmap(); avatarError = ""
          avatarProgress = 0.5f
        }
        val res = Api.uploadAvatar(b64) { p ->
          scope.launch(kotlinx.coroutines.Dispatchers.Main) {
            avatarProgress = 0.5f + 0.48f * p
          }
        }
        val url = res.strOf("avatar_url")
        // نجاح بلا رابط صورة = فشل ظاهر، مش «تم» والصورة ما اتغيرتش
        require(url.isNotBlank()) { "معرفناش نرفع الصورة، حاول تاني" }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
          if (url.isNotBlank()) {
            state.setAvatarUrl(url)
            // الصورة تتحدث لحظيًا في الترتيب محليًا بلا طلبات شبكة
            state.patchMyLeaderboardRow(avatar = url)
          }
          avatarProgress = 1f
          avatarDone = true
        }
        kotlinx.coroutines.delay(1_600)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
          // المعاينة تفضل ظاهرة: هي الصورة المرفوعة نفسها، ومسحها
          // كان بيرجع الافتراضية لو جلب الصورة من الخادم اتأخر/فشل
          avatarProgress = -1f
          avatarDone = false
        }
      }.onFailure { e ->
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
          avatarPreview = null
          avatarProgress = -1f
          avatarDone = false
          avatarError = e.message ?: "معرفناش نرفع الصورة، حاول تاني"
        }
      }
    }
  }
  var tab by remember { mutableStateOf(state.accountTab) } // 0 حسابي، 1 تبرع، 2 شحن، 3 سحب، 4 إثبات سحب
  LaunchedEffect(state.accountTab) { tab = state.accountTab }
  if (editName) {
    AlertDialog(
      onDismissRequest = { if (!nameSaving) editName = false },
      title = { Text("غيّر اسمك", fontWeight = FontWeight.ExtraBold) },
      text = {
        Column {
          OutlinedTextField(
            value = nameDraft,
            onValueChange = { if (it.length <= 40) nameDraft = it },
            singleLine = true,
            label = { Text("اسمك اللي الناس تشوفه") },
            supportingText = { Text("عربي أو إنجليزي ومسافات وإيموجي 😂❤️ • ${nameDraft.length}/40") },
            isError = nameError.isNotBlank(),
          )
          if (nameError.isNotBlank()) Text(nameError,
            color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        }
      },
      confirmButton = {
        Button(enabled = !nameSaving && nameDraft.trim().length >= 2, onClick = {
          // تحديث فوري في نفس اللحظة (أحمد 1.0.49): الاسم يبان
          // والحوار يقفل قبل رد الخادم، ولو فشل يرجع القديم
          val newName = nameDraft.trim()
          val oldName = state.me?.displayName ?: ""
          state.me = state.me?.copy(displayName = newName)
          state.patchMyLeaderboardRow(name = newName)
          editName = false; nameError = ""
          scope.launch {
            runCatching { Api.updateName(newName) }
              .onSuccess { res ->
                val saved = res.strOf("display_name", "name").ifBlank { newName }
                if (saved != newName) {
                  state.me = state.me?.copy(displayName = saved)
                  state.patchMyLeaderboardRow(name = saved)
                }
              }
              .onFailure {
                state.me = state.me?.copy(displayName = oldName)
                state.patchMyLeaderboardRow(name = oldName)
                state.showToast(it.message ?: "معرفناش نحفظ الاسم، حاول تاني")
              }
          }
        }) { Text("احفظ الاسم") }
      },
      dismissButton = {
        TextButton(enabled = !nameSaving, onClick = { editName = false }) { Text("إلغاء") }
      },
    )
  }
  Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp)) {
    // تبويبات كبسولة واحدة فخمة بدل شرائح متناثرة
    Row(
      Modifier.fillMaxWidth().clip(RoundedCornerShape(50))
        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
        .border(1.dp, Color(0xFFC9A227).copy(alpha = 0.45f), RoundedCornerShape(50))
        .padding(4.dp),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      listOf("حسابي", "تبرع", "شحن", "سحب", "إثبات سحب")
        .forEachIndexed { i, label ->
        val selected = tab == i
        val donationTab = i == 1
        val rechargeTab = i == 2
        val withdrawTab = i == 3
        Box(
          Modifier.weight(if (i == 4) 1.35f else 1f)
            .clip(RoundedCornerShape(50))
            .background(
              when {
                selected && donationTab -> Brush.linearGradient(
                  listOf(Color(0xFFF97316), Color(0xFFC2410C)))
                selected && rechargeTab -> Brush.linearGradient(
                  listOf(Color(0xFF16A34A), Color(0xFF0B7A67)))
                selected -> Brush.linearGradient(
                  listOf(Color(0xFF0B7A67), Color(0xFF06222B)))
                donationTab -> Brush.linearGradient(
                  listOf(
                    Color(0xFFF97316).copy(alpha = 0.24f),
                    Color(0xFFC2410C).copy(alpha = 0.24f),
                  ))
                rechargeTab -> Brush.linearGradient(
                  listOf(
                    Color(0xFF16A34A).copy(alpha = 0.22f),
                    Color(0xFF0B7A67).copy(alpha = 0.22f),
                  ))
                else -> Brush.linearGradient(
                  listOf(Color.Transparent, Color.Transparent))
              }
            )
            .border(
              if (donationTab || rechargeTab) 1.5.dp else 0.dp,
              when { donationTab -> Color(0xFFF97316); rechargeTab -> Color(0xFF16A34A); else -> Color.Transparent },
              RoundedCornerShape(50),
            )
            .clickable { tab = i; state.accountTab = i }
            .padding(horizontal = 3.dp, vertical = 10.dp),
          contentAlignment = Alignment.Center,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = if (i == 4) 11.sp else 12.sp,
              fontWeight = if (selected || donationTab || rechargeTab) {
                FontWeight.ExtraBold
              } else FontWeight.SemiBold,
              color = when {
                selected && (donationTab || rechargeTab) -> Color.White
                selected -> Color(0xFFF3D27A)
                donationTab -> Color(0xFFF97316)
                rechargeTab -> Color(0xFF16A34A)
                else -> MaterialTheme.colorScheme.onSurfaceVariant
              },
              maxLines = 1, softWrap = false)
            if (donationTab) {
              Spacer(Modifier.width(2.dp))
              Icon(
                Icons.Rounded.Favorite,
                contentDescription = null,
                tint = if (selected) Color.White else Color(0xFFF97316),
                modifier = Modifier.size(15.dp),
              )
            }
            if (rechargeTab || withdrawTab) {
              Spacer(Modifier.width(2.dp))
              GemIcon(Modifier.size(16.dp))
            }
          }
        }
      }
    }
    Spacer(Modifier.height(12.dp))
    when (tab) {
      0 -> Column(Modifier.verticalScroll(rememberScrollState())) {
        // بطاقة بروفايل فخمة: كحلي ليلي وفيروزي وذهبي، توهج ونجوم
        Box(
          Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp))
            .background(
              Brush.linearGradient(
                listOf(Color(0xFF04141F), Color(0xFF06222B),
                  Color(0xFF0B7A67), Color(0xFF0A4A5C))
              )
            )
            .border(1.5.dp, Brush.linearGradient(
              listOf(Color(0xFFF6D365), Color(0xFFC9A227), Color(0xFF8A6D1B))),
              RoundedCornerShape(30.dp))
            .padding(horizontal = 20.dp, vertical = 22.dp)
        ) {
          ProfileAnimatedBackground(Modifier.matchParentSize())
          Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Box(contentAlignment = Alignment.BottomEnd) {
              Box(
                Modifier.clip(CircleShape)
                  .border(3.dp, Brush.linearGradient(
                    listOf(Color(0xFFF6D365), Color(0xFFC9A227))), CircleShape)
                  .padding(4.dp)
                  .clickable { avatarPicker.launch("image/*") }
              ) {
                if (avatarPreview != null) {
                  Image(bitmap = avatarPreview!!, contentDescription = "صورة البروفايل",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(116.dp).clip(CircleShape))
                } else {
                  FramedAvatar(me?.displayName?.ifBlank { "؟" } ?: "؟", me?.avatarUrl, 1, 150)
                }
              }
              Box(
                Modifier.size(38.dp).clip(CircleShape)
                  .background(Brush.linearGradient(
                    listOf(Color(0xFFF6D365), Color(0xFFC9A227))))
                  .border(2.dp, Color.White, CircleShape)
                  .clickable { avatarPicker.launch("image/*") },
                contentAlignment = Alignment.Center,
              ) {
                Icon(Icons.Rounded.CameraAlt, contentDescription = "غيّر صورة البروفايل",
                  tint = Color(0xFF3A2A05), modifier = Modifier.size(20.dp))
              }
            }
            if (avatarProgress >= 0f) {
              Spacer(Modifier.height(10.dp))
              AvatarUploadBar(avatarProgress, avatarDone)
            }
            Spacer(Modifier.height(10.dp))
            Text(me?.displayName?.ifBlank { me?.username?.substringBefore("@") ?: "" } ?: "",
              color = Color.White, fontWeight = FontWeight.ExtraBold,
              fontSize = 27.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
              modifier = Modifier.clip(RoundedCornerShape(14.dp))
                .clickable { nameDraft = me?.displayName ?: ""; nameError = ""; editName = true }
                .padding(horizontal = 14.dp, vertical = 4.dp))
            Text("دوس على اسمك عشان تغيّره في أي وقت ✏️",
              color = Color(0xFFF3D27A), fontSize = 12.sp,
              fontWeight = FontWeight.SemiBold,
              modifier = Modifier.clickable {
                nameDraft = me?.displayName ?: ""; nameError = ""; editName = true
              })
            // بريد المستخدم ظاهر، والضغط عليه ينسخه على طول عشان
            // يبعته لأحمد، والتأكيد في مكانه من غير رسالة طايرة
            val email = me?.email?.ifBlank { me?.username?.takeIf { it.contains("@") } ?: "" } ?: ""
            if (email.isNotBlank()) {
              Spacer(Modifier.height(8.dp))
              Row(
                Modifier.clip(RoundedCornerShape(50))
                  .background(Color.White.copy(alpha = 0.12f))
                  .border(1.dp, Color(0xFFF3D27A).copy(alpha = 0.55f), RoundedCornerShape(50))
                  .clickable {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE)
                      as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("بريد إقرأ", email))
                    copiedWhat = "email"
                    scope.launch {
                      kotlinx.coroutines.delay(2_200)
                      if (copiedWhat == "email") copiedWhat = ""
                    }
                  }
                  .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = "انسخ البريد",
                  tint = Color(0xFFF3D27A), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(7.dp))
                Text(email, color = Color.White, fontSize = 13.sp,
                  fontWeight = FontWeight.SemiBold, maxLines = 1,
                  overflow = TextOverflow.Ellipsis)
              }
              Text(if (copiedWhat == "email") "اتنسخ ✓ الصقه وابعته على طول"
                   else "دوس على بريدك عشان يتنسخ",
                color = if (copiedWhat == "email") Color(0xFF8CF5C0) else Color.White.copy(alpha = 0.75f),
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 5.dp))
            }
            if ((me?.userId ?: 0) > 0) {
              Spacer(Modifier.height(8.dp))
              Row(
                Modifier.clip(RoundedCornerShape(50))
                  .background(Color.White.copy(alpha = 0.12f))
                  .border(1.dp, Color(0xFFF3D27A).copy(alpha = 0.55f), RoundedCornerShape(50))
                  .clickable {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE)
                      as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText(
                      "ID إقرأ", (me?.userId ?: 0).toString()))
                    copiedWhat = "id"
                    scope.launch {
                      kotlinx.coroutines.delay(2_200)
                      if (copiedWhat == "id") copiedWhat = ""
                    }
                  }
                  .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = "انسخ الـID",
                  tint = Color(0xFFF3D27A), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(7.dp))
                Text("ID ${fmt(me?.userId ?: 0)}", color = Color.White,
                  fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
              }
              Text(if (copiedWhat == "id") "اتنسخ ✓ الصقه وابعته على طول"
                   else "دوس على الـID بتاعك عشان يتنسخ",
                color = if (copiedWhat == "id") Color(0xFF8CF5C0)
                  else Color.White.copy(alpha = 0.75f),
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 5.dp))
            }
            Spacer(Modifier.height(7.dp))
            // شريط ليفل حسابي نفس خانة الليفل اللي فوق بالظبط:
            // من الشمال لليمين، LV والنجمة شمال، وكلها برتقاني بتغلي
            LevelBadge(
              totalGems = me?.effectiveReadingXpGems ?: 0,
              levelGems = state.levelGems,
              serverLevel = me?.level,
              modifier = Modifier.fillMaxWidth(),
              heightDp = 40,
              fillWidth = true,
            )
            Spacer(Modifier.height(10.dp))
            Text("دوس على صورتك عشان تغيّرها مجانًا في أي وقت",
              color = Color.White.copy(alpha = 0.88f), fontSize = 12.sp,
              modifier = Modifier.padding(top = 8.dp))
            if (avatarError.isNotBlank()) {
              Text(avatarError, color = Color(0xFFFFD7D7), fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp))
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
              GemIcon(Modifier.size(30.dp))
              Spacer(Modifier.width(8.dp))
              Text(fmt(me?.gems ?: 0), color = Color.White,
                fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false,
                fontSize = autoNumberSp(fmt(me?.gems ?: 0), 34f, 16f).sp)
            }
            Text("${fmt(me?.gems ?: 0)} جوهرة = ${egpText(me?.gems ?: 0, state.gemsPerEgp)}",
              color = Color(0xFFF3D27A), fontSize = 15.sp,
              fontWeight = FontWeight.Bold)
          }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          StatCard("كل اللي جمعته", fmt(me?.totalGems ?: 0),
            Icons.Rounded.Diamond, Modifier.weight(1f))
          StatCard("الختمة رقم", fmt(me?.khatma ?: 1),
            Icons.Rounded.MenuBook, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          StatCard(
            "واقف عند",
            "سورة ${Quran.surah(me?.surah ?: 1).name} • آية ${fmt(me?.ayah ?: 1)}",
            Icons.Rounded.Place, Modifier.weight(1f),
          )
          StatCard(
            "فاضل على الليفل الجاي",
            "${fmt(state.levelGems - ((me?.effectiveReadingXpGems ?: 0) % state.levelGems))} جوهرة",
            Icons.Rounded.Star, Modifier.weight(1f),
          )
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          StatCard(
            "إجمالي السحب",
            me?.totalWithdrawnGems?.let {
              "${fmt(it)} جوهرة\n= ${egpText(it, state.gemsPerEgp)}"
            } ?: "—",
            Icons.Rounded.Diamond, Modifier.weight(1f),
          )
          StatCard(
            "إجمالي تبرعك للبرنامج",
            me?.totalProgramDonationsGems?.let {
              "${fmt(it)} جوهرة\n= ${egpText(it, state.gemsPerEgp)}"
            } ?: "—",
            Icons.Rounded.Favorite, Modifier.weight(1f),
          )
        }
        Spacer(Modifier.height(14.dp))
        TajweedAccountCard(state)
        Spacer(Modifier.height(14.dp))
        GlassCard(Modifier.fillMaxWidth()) {
          Column(Modifier.padding(16.dp)) {
            Text("إزاي بتتحسب؟", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            Spacer(Modifier.height(6.dp))
            Text(
              "الجواهر هي الفلوس نفسها مش حاجتين منفصلين: كل حرف صح = جوهرة، وكل ${fmt(state.gemsPerEgp)} جوهرة = 1 جنيه. " +
                "أقل سحب ${fmt(state.minWithdrawGems)} جوهرة = ${egpText(state.minWithdrawGems, state.gemsPerEgp)} على فودافون كاش. " +
                "الفلوس دي تشجيع على قراءة القرآن بس",
              color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
              lineHeight = 22.sp,
            )
          }
        }
        Spacer(Modifier.height(14.dp))
        Button(
          onClick = { tab = 1; state.accountTab = 1 },
          Modifier.fillMaxWidth().height(58.dp),
          shape = RoundedCornerShape(18.dp),
          colors = androidx.compose.material3.ButtonDefaults.buttonColors(
            containerColor = Color(0xFFF97316), contentColor = Color.White),
        ) {
          Text("تبرع",
            fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
          Spacer(Modifier.width(8.dp))
          Icon(Icons.Rounded.Favorite, contentDescription = null,
            modifier = Modifier.size(23.dp))
        }
        Spacer(Modifier.height(10.dp))
        Button(
          onClick = { tab = 2; state.accountTab = 2 },
          Modifier.fillMaxWidth().height(58.dp),
          shape = RoundedCornerShape(18.dp),
          colors = androidx.compose.material3.ButtonDefaults.buttonColors(
            containerColor = Color(0xFF16A34A), contentColor = Color.White),
        ) {
          Text("شحن",
            fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
          Spacer(Modifier.width(8.dp))
          GemIcon(Modifier.size(26.dp))
        }
        Spacer(Modifier.height(10.dp))
        Button(
          onClick = { tab = 3; state.accountTab = 3 },
          Modifier.fillMaxWidth().height(58.dp),
          shape = RoundedCornerShape(18.dp),
          colors = androidx.compose.material3.ButtonDefaults.buttonColors(
            containerColor = Color(0xFFE60000), contentColor = Color.White),
        ) {
          Text("سحب",
            fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
          Spacer(Modifier.width(8.dp))
          GemIcon(Modifier.size(26.dp))
        }
        Spacer(Modifier.height(8.dp))
      }
      1 -> DonationTab(state)
      2 -> RechargeTab(state)
      3 -> WithdrawTab(state)
      else -> ProofsTab(state)
    }
  }
}


@Composable
fun TajweedAccountCard(state: AppState) {
  val report = state.tajweedReport
  val categories = listOf(
    "ghunna" to "الغنة",
    "madd" to "المدود",
    "qalqalah" to "القلقلة",
    "tafkheem" to "التفخيم",
    "short_vowel" to "الحركات القصيرة",
    "shadda" to "الشدة",
    "vowel_length" to "طول الحركة",
  )
  val categoryLabels = categories.toMap()
  GlassCard(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text("نسبة التجويد", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
          Text(
            "ملاحظات تقريبية من محرك التلاوة، للتعلم بس. ما تمنعش تقدمك ولا تمس جواهرك.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 20.sp,
          )
        }
        val score = report?.takeIf { it.has("score") && !it.isNull("score") }
          ?.optInt("score", -1)?.takeIf { it >= 0 }
        Box(
          Modifier.size(72.dp).clip(CircleShape)
            .background(Brush.linearGradient(
              listOf(Color(0xFF0B7A67), Color(0xFF06222B))))
            .border(2.dp, Color(0xFFF3D27A), CircleShape),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            if (score != null) "${fmt(score)}٪" else "—",
            color = Color(0xFFF3D27A),
            fontWeight = FontWeight.ExtraBold,
            fontSize = 20.sp,
          )
        }
      }
      Spacer(Modifier.height(10.dp))
      if (report == null || report.optInt("ayahs", 0) <= 0) {
        Text(
          "لسه مفيش قياس تجويد. اقرأ آية بالمايك وهتلاقي هنا نسبتك وملاحظات الغنة والمدود والقلقلة والتفخيم وآخر آيات قريتها.",
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          fontSize = 14.sp,
          lineHeight = 22.sp,
        )
        return@Column
      }
      Text(
        "أحدث ${fmt(report.optInt("ayahs", 0))} آية اتقاست • " +
          "${fmt(report.optInt("words", 0))} كلمة • " +
          "${fmt(report.optInt("notes", 0))} ملاحظة",
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.height(12.dp))
      val cats = report.optJSONObject("categories")
      categories.forEach { (key, label) ->
        val item = cats?.optJSONObject(key)
        val catScore = item?.takeIf { it.has("score") && !it.isNull("score") }
          ?.optInt("score", -1)?.takeIf { it >= 0 }
        val notes = item?.optInt("notes", 0) ?: 0
        val opportunities = item?.optInt("opportunities", 0) ?: 0
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(label, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            modifier = Modifier.width(118.dp))
          Box(
            Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(50))
              .background(MaterialTheme.colorScheme.surfaceVariant)
          ) {
            if (catScore != null) {
              Box(
                Modifier.fillMaxWidth((catScore / 100f).coerceIn(0.02f, 1f))
                  .height(10.dp).clip(RoundedCornerShape(50))
                  .background(Brush.horizontalGradient(
                    listOf(Color(0xFF0B7A67), Color(0xFFF3D27A))))
              )
            }
          }
          Spacer(Modifier.width(8.dp))
          Text(
            if (catScore != null) "${fmt(catScore)}٪" else "—",
            fontWeight = FontWeight.ExtraBold,
            fontSize = 13.sp,
            modifier = Modifier.width(48.dp),
          )
        }
        Text(
          if (opportunities > 0) {
            "${fmt(notes)} ملاحظة من ${fmt(opportunities)} فرصة في الآيات اللي اتقاست"
          } else if (notes > 0) {
            "${fmt(notes)} ملاحظة"
          } else {
            "من غير ملاحظات لحد دلوقتي"
          },
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          fontSize = 12.sp,
          modifier = Modifier.padding(start = 118.dp, top = 2.dp, bottom = 8.dp),
        )
      }
      Spacer(Modifier.height(4.dp))
      Text("أحدث 10 آيات اتقاست", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
      Spacer(Modifier.height(8.dp))
      val recent = report.optJSONArray("recent")
      if (recent == null || recent.length() == 0) {
        Text("لسه مفيش آيات في التقرير.",
          color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
      } else {
        for (i in 0 until minOf(10, recent.length())) {
          val item = recent.optJSONObject(i) ?: continue
          val itemScore = item.takeIf { it.has("score") && !it.isNull("score") }
            ?.optInt("score", -1)?.takeIf { it >= 0 }
          val surahName = item.optString("surah_name")
            .ifBlank { Quran.surah(item.optInt("surah", 1)).name }
          val whenText = relativeTime(item.optLong("finished_at_ms", 0L).toString())
          val engineText = when (item.optString("engine")) {
            "full" -> "النموذج الكامل"
            "asr" -> "البديل الاحتياطي"
            else -> "النموذج الخفيف"
          }
          Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
              .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
              .padding(horizontal = 12.dp, vertical = 10.dp)
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Text(
                "سورة $surahName • آية ${fmt(item.optInt("ayah", 0))}",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                modifier = Modifier.weight(1f),
              )
              Text(
                if (itemScore != null) "${fmt(itemScore)}٪" else "بلا قياس",
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary,
                fontSize = 14.sp,
              )
            }
            Text(
              listOf(whenText, engineText, "${fmt(item.optInt("notes_count", 0))} ملاحظة")
                .filter { it.isNotBlank() }.joinToString(" • "),
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              fontSize = 12.sp,
            )
            val words = item.optJSONArray("words")
            if (words == null || words.length() == 0) {
              Text(
                if (itemScore == null) {
                  "البديل الاحتياطي ما بيقيسش التجويد، فمفيش نسبة مخترعة."
                } else {
                  "من غير ملاحظات تجويد في الآية دي."
                },
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              for (j in 0 until minOf(3, words.length())) {
                val word = words.optJSONObject(j) ?: continue
                val catsText = word.optJSONArray("categories")?.let { arr ->
                  List(arr.length()) { arr.optString(it) }
                    .mapNotNull { categoryLabels[it] }
                    .joinToString("، ")
                }.orEmpty()
                Text(
                  "كلمة «${word.optString("word")}» ${fmt(word.optInt("score", 0))}٪" +
                    if (catsText.isNotBlank()) " • $catsText" else "",
                  fontSize = 13.sp,
                  fontWeight = FontWeight.SemiBold,
                )
              }
            }
          }
          Spacer(Modifier.height(8.dp))
        }
      }
    }
  }
}

@Composable
fun StatCard(
  title: String, value: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
  modifier: Modifier = Modifier,
) {
  GlassCard(modifier) {
    Column(Modifier.padding(14.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
          Box(
            Modifier.size(30.dp).clip(CircleShape)
              .background(Brush.linearGradient(
                listOf(Color(0xFF0B7A67), Color(0xFFC9A227)))),
            contentAlignment = Alignment.Center,
          ) {
            Icon(icon, contentDescription = null, tint = Color.White,
              modifier = Modifier.size(17.dp))
          }
          Spacer(Modifier.width(8.dp))
        }
        Text(title, fontSize = 12.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          fontWeight = FontWeight.SemiBold, maxLines = 1)
      }
      Spacer(Modifier.height(8.dp))
      Text(value, fontWeight = FontWeight.ExtraBold,
        fontSize = autoNumberSp(value, 17f, 10f).sp,
        maxLines = 2, lineHeight = 23.sp)
    }
  }
}

@Composable
fun WithdrawTab(state: AppState) {
  val scope = rememberCoroutineScope()
  val me = state.me
  var phone by remember { mutableStateOf("") }
  // المنزلق يفتح على الكل المتاح فعليًا دائمًا: الخادم يحسب أكبر
  // مبلغ بعد جنيهات كاملة وباقي حد السحب اليومي والطلب المستني.
  // قبل وصوله نحسب محليًا بنفس القواعد، لا الرصيد الخام وحده.
  val perEgp = if (state.gemsPerEgp > 0) state.gemsPerEgp else 5000
  val balanceMax = ((me?.gems ?: 0) / perEgp) * perEgp
  val localMax = if (state.dailyWithdrawEgpLimit > 0)
    minOf(balanceMax, state.dailyWithdrawEgpLimit * perEgp) else balanceMax
  val maxWithdraw = (me?.withdrawMaxGems ?: localMax).coerceAtLeast(0)
  // لو الرصيد أقل من جنيه كامل، الكل هو الرصيد نفسه ويبان المنزلق
  // على آخره بدل ما يقف عند صفر ومداه جنيه كامل
  val defaultAmount = if (maxWithdraw > 0) maxWithdraw
    else if (me?.withdrawPending == true) 0 else (me?.gems ?: 0)
  var amountText by remember {
    mutableStateOf(if (defaultAmount > 0) defaultAmount.toString() else "")
  }
  var sliderTouched by remember { mutableStateOf(false) }
  // كل دخول لشاشة السحب يرجع للكل المتاح، وتحديث الرصيد في الخلفية
  // يظبطه على الكل الجديد ما دام المستخدم لسه ما حرّكش/كتبش بنفسه
  LaunchedEffect(Unit) {
    sliderTouched = false
    amountText = if (defaultAmount > 0) defaultAmount.toString() else ""
    state.refreshMe()
  }
  LaunchedEffect(defaultAmount) {
    if (!sliderTouched)
      amountText = if (defaultAmount > 0) defaultAmount.toString() else ""
  }
  var sending by remember { mutableStateOf(false) }
  var withdrawError by remember { mutableStateOf("") }
  var confirm by remember { mutableStateOf(false) }
  // آخر طلبات محفوظة تتعرض فورًا، والتحديث في الخلفية بهدوء
  val myWithdrawals = state.myWithdrawals
  LaunchedEffect(Unit) { state.refreshMyWithdrawals() }

  val amount = amountText.replace(",", "").toLongOrNull() ?: 0
  val phoneOk = phone.length == 11 && phone.all { it.isDigit() } && phone.startsWith("01")
  val amountOk = amount >= state.minWithdrawGems && amount <= maxWithdraw &&
    amount <= (me?.gems ?: 0) && amount % perEgp == 0L

  Column(Modifier.verticalScroll(rememberScrollState())) {
    // بطاقة فودافون كاش
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
      colors = CardDefaults.cardColors(containerColor = Color.Transparent)) {
      Box(
        Modifier.fillMaxWidth()
          .background(Brush.linearGradient(listOf(Color(0xFFE60000), Color(0xFF8F0000))))
          .padding(18.dp)
      ) {
        Column {
          // صورة فودافون كاش اللي بعتها أحمد (1.0.20) ظاهرة كاملة
          // بعرض البطاقة من غير قص ولا تشويه
          Image(
            painter = painterResource(R.drawable.vodafone_cash),
            contentDescription = "فودافون كاش",
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth()
              .aspectRatio(741f / 414f)
              .clip(RoundedCornerShape(18.dp))
              .border(1.5.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(18.dp)),
          )
          Spacer(Modifier.height(12.dp))
          Text("رصيدك: ${fmt(me?.gems ?: 0)} = ${egpText(me?.gems ?: 0, state.gemsPerEgp)}",
            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        }
      }
    }
    Spacer(Modifier.height(16.dp))
    OutlinedTextField(
      value = phone,
      onValueChange = { phone = it.filter { c -> c.isDigit() }.take(11) },
      label = { Text("رقم فودافون كاش (11 رقم)") },
      placeholder = { Text("01xxxxxxxxx") },
      singleLine = true,
      isError = phone.isNotEmpty() && !phoneOk,
      supportingText = {
        Text(if (phone.isEmpty() || phoneOk) "لازم الرقم يكون 11 رقم ويبدأ بـ 01"
        else "الرقم مش مظبوط، لازم 11 رقم ويبدأ بـ 01")
      },
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(14.dp),
    )
    Spacer(Modifier.height(14.dp))
    // شريط منزلق متحرك لاختيار مبلغ السحب بسهولة ومرونة، والكتابة اليدوية موجودة برضو
    GlassCard(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          GemIcon(Modifier.size(22.dp))
          Spacer(Modifier.width(8.dp))
          Text(
            if (amount > 0) "${fmt(amount)} جوهرة = ${egpText(amount, state.gemsPerEgp)}"
            else "حرّك الشريط واختار مبلغ السحب",
            fontWeight = FontWeight.ExtraBold, fontSize = 16.sp,
            color = MaterialTheme.colorScheme.primary,
          )
        }
        // المنزلق شغال دايمًا من صفر لحد الكل: كان معطّلًا صامتًا لو
        // الرصيد أقل من أقل سحب فيحركه أحمد ومفيش حاجة تحصل. دلوقتي
        // الحركة تغيّر المبلغ والجنيهات فورًا وتتزامن مع خانة الرقم،
        // وزر السحب بس هو اللي يستنى الوصول لأقل سحب.
        val sliderMax = maxOf(defaultAmount, 1L)
        Slider(
          value = amount.coerceIn(0, sliderMax).toFloat(),
          onValueChange = { v ->
            sliderTouched = true
            val snapped = if (v >= sliderMax.toFloat()) sliderMax
              else ((v.toLong() + perEgp / 2) / perEgp) * perEgp
            amountText = snapped.coerceIn(0, sliderMax).toString()
          },
          valueRange = 0f..sliderMax.toFloat(),
          steps = if (sliderMax >= perEgp)
            ((sliderMax / perEgp) - 1).toInt().coerceAtLeast(0) else 0,
          enabled = true,
          colors = SliderDefaults.colors(
            thumbColor = Color(0xFFC9A227),
            activeTrackColor = MaterialTheme.colorScheme.primary,
            inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
          ),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("صفر • أقل سحب ${fmt(state.minWithdrawGems)}", fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
          Text("الكل ${fmt(sliderMax)}", fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
        }
        if ((me?.gems ?: 0) < state.minWithdrawGems) {
          Spacer(Modifier.height(6.dp))
          Text(
            "فاضلك ${fmt(state.minWithdrawGems - (me?.gems ?: 0))} جوهرة على أقل سحب، كمّل قراءة شوية",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold)
        }
        if (me?.withdrawPending == true) {
          Spacer(Modifier.height(6.dp))
          Text(
            "عندك طلب سحب لسه بيتراجع، أول ما يخلص تقدر تطلب تاني",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold)
        } else if (maxWithdraw in 1 until balanceMax) {
          Spacer(Modifier.height(6.dp))
          Text(
            "ده أكبر مبلغ متاح ليك النهاردة بعد حد السحب اليومي",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold)
        }
      }
    }
    Spacer(Modifier.height(10.dp))
    OutlinedTextField(
      value = amountText,
      onValueChange = {
        sliderTouched = true
        amountText = it.filter { c -> c.isDigit() }
      },
      label = { Text("عدد الجواهر اللي هتسحبها ") },
      placeholder = { Text(fmt(state.minWithdrawGems)) },
      singleLine = true,
      isError = amountText.isNotEmpty() && !amountOk,
      supportingText = {
        Text(when {
          amountText.isEmpty() -> "أقل سحب ${fmt(state.minWithdrawGems)} جوهرة = ${egpText(state.minWithdrawGems, state.gemsPerEgp)}"
          amount < state.minWithdrawGems -> "أقل سحب ${fmt(state.minWithdrawGems)} جوهرة، كمّل قراءة شوية "
          amount > (me?.gems ?: 0) -> "رصيدك مش مكفي المبلغ ده"
          amount % perEgp != 0L -> "المبلغ لازم يكون مضاعف ${fmt(perEgp)} جوهرة (جنيهات كاملة)"
          else -> "هيوصلك ${egpText(amount, state.gemsPerEgp)} على رقمك"
        })
      },
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(14.dp),
    )
    if (amount >= state.minWithdrawGems) {
      Spacer(Modifier.height(8.dp))
      Text(" اللي هيوصلك: ${egpText(amount, state.gemsPerEgp)} (${egpShort(amount, state.gemsPerEgp)})",
        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
    }
    Spacer(Modifier.height(14.dp))
    Button(
      onClick = { confirm = true },
      enabled = phoneOk && amountOk && !sending &&
        state.featureEnabled("withdraw_enabled") && state.featureEnabled("withdrawals_enabled"),
      modifier = Modifier.fillMaxWidth().height(56.dp),
      shape = RoundedCornerShape(16.dp),
    ) {
      Text(if (sending) "بيتبعت الطلب…" else "اطلب السحب",
        fontWeight = FontWeight.Bold, fontSize = 17.sp)
    }
    if (!state.featureEnabled("withdraw_enabled") || !state.featureEnabled("withdrawals_enabled")) {
      Spacer(Modifier.height(8.dp))
      Text("السحب واقف مؤقتًا من الإدارة، جرّب بعدين",
        color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
    }
    Spacer(Modifier.height(8.dp))
    Text("طلبك بيتراجع من الإدارة الأول، والفلوس بتوصل فوريًا إلى حد أقصى 72 ساعة على رقمك. خليك متأكد من الرقم قبل ما تبعت.",
      fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

    if (myWithdrawals.isNotEmpty()) {
      Spacer(Modifier.height(18.dp))
      SectionTitle("طلبات السحب بتاعتي")
      myWithdrawals.forEach { w ->
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = RoundedCornerShape(14.dp)) {
          Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
              val gems = w.longOf("amount_gems", "gems", "amount")
              Text("${egpText(gems, state.gemsPerEgp)} • ${fmt(gems)}", fontWeight = FontWeight.SemiBold)
              Text("${w.strOf("phone")} • ${relativeTime(w.strOf("created_at", "date"))}",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StatusChip(w.strOf("status"))
          }
        }
      }
    }
  }

  if (withdrawError.isNotBlank()) {
    Spacer(Modifier.height(8.dp))
    Text(withdrawError, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
  }

  if (confirm) {
    AlertDialog(
      onDismissRequest = { confirm = false },
      title = { Text("تأكيد طلب السحب") },
      text = {
        Text("هتسحب ${fmt(amount)} جوهرة = ${egpText(amount, state.gemsPerEgp)}\nعلى رقم فودافون كاش: $phone\n\nاتأكد إن الرقم صح، لأن التحويل هيروح عليه.")
      },
      confirmButton = {
        TextButton(onClick = {
          confirm = false
          sending = true
          // خصم فوري في نفس اللحظة، والخادم يؤكد في الخلفية
          val before = state.me
          before?.let {
            state.me = it.copy(gems = (it.gems - amount).coerceAtLeast(0))
          }
          withdrawError = ""
          sliderTouched = false
          amountText = ""
          val withdrawSignature = "$phone|$amount"
          val withdrawKey = state.store.pendingIdempotencyKey(
            state.me?.username.orEmpty(), "withdraw", withdrawSignature,
          )
          scope.launch {
            try {
              val res = Api.withdraw(phone, amount, withdrawKey)
              state.store.clearPendingIdempotencyKey(
                state.me?.username.orEmpty(), "withdraw",
                withdrawSignature,
              )
              if (res.has("gems")) {
                state.me?.let {
                  state.me = it.copy(gems = res.optLong("gems", it.gems))
                }
              }
              state.refreshMyWithdrawals()
              state.pollOnce()
            } catch (e: Exception) {
              state.me = before
              withdrawError = e.message ?: "معرفناش نبعت الطلب، حاول تاني"
            } finally { sending = false }
          }
        }) { Text("أيوه، ابعت الطلب") }
      },
      dismissButton = { TextButton(onClick = { confirm = false }) { Text("راجع الرقم") } },
    )
  }
}

@Composable
fun StatusChip(status: String) {
  val (label, color) = when (status.lowercase()) {
    "approved", "paid", "done", "completed" -> "اتحول" to Color(0xFF0E6B4F)
    "rejected", "cancelled", "canceled" -> "اترفض" to Color(0xFFB3261E)
    else -> "قيد المراجعة" to Color(0xFFB8860B)
  }
  Box(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f))
    .padding(horizontal = 10.dp, vertical = 4.dp)) {
    Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
  }
}

@Composable
fun ProofsTab(state: AppState) {
  // آخر إثباتات محفوظة فورًا بلا دوّار، وتتحدث في الخلفية
  val items = state.proofs
  LaunchedEffect(Unit) { state.refreshProofs() }
  // الأدمن بس: الضغط على متبرع أو صاحب سحب يفتح تفاصيله كاملة
  // ويتحكم فيه زي الترتيب (حظر وكل حاجة). الخادم ما بيبعتش
  // اسم المستخدم أصلًا لغير الأدمن.
  val scope = rememberCoroutineScope()
  var adminDetail by remember { mutableStateOf<JSONObject?>(null) }
  fun openAdminDetail(username: String) {
    if (state.me?.isAdmin != true || username.isBlank()) return
    scope.launch {
      runCatching { Api.adminUser(username) }
        .onSuccess { adminDetail = it.optJSONObject("user") ?: it }
    }
  }
  when {
    items.isEmpty() -> EmptyNote(
      "لسه مفيش سحوبات أو تبرعات. خليك أول واحد يقرأ ويسحب أو يتبرع 🧡")
    else -> LazyColumn {
      items(items) { w ->
        val gems = w.longOf("amount_gems", "gems", "amount")
        val egp = w.optDouble("amount_egp", -1.0)
        val kind = w.strOf("kind", "type").lowercase()
        val isDonation = kind in setOf(
          "program_donation", "donation", "donation_program",
        ) || w.boolOf("is_donation", "donation")
        if (isDonation) {
          val donorName = if (w.boolOf("anonymous", "is_anonymous")) {
            "فاعل خير"
          } else {
            w.strOf(
              "donor_name", "donor_display_name", "display_name",
              "username", "user",
            ).ifBlank { "فاعل خير" }
          }
          Card(
            Modifier.fillMaxWidth().padding(vertical = 4.dp)
              .border(1.5.dp, Color(0xFFF97316), RoundedCornerShape(18.dp))
              .clickable {
                openAdminDetail(w.strOf("donor_username", "username", "user"))
              },
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
              containerColor = Color(0xFFF97316).copy(alpha = 0.13f),
            ),
          ) {
            Row(
              Modifier.padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Box(
                Modifier.size(48.dp).clip(CircleShape)
                  .background(Brush.linearGradient(
                    listOf(Color(0xFFF97316), Color(0xFFC2410C)))),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  Icons.Rounded.Favorite,
                  contentDescription = null,
                  tint = Color.White,
                  modifier = Modifier.size(27.dp),
                )
              }
              Spacer(Modifier.width(12.dp))
              Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Box(
                    Modifier.clip(RoundedCornerShape(50))
                      .background(Color(0xFFF97316))
                      .padding(horizontal = 10.dp, vertical = 3.dp),
                  ) {
                    Text(
                      "تبرع",
                      color = Color.White,
                      fontWeight = FontWeight.ExtraBold,
                      fontSize = 13.sp,
                    )
                  }
                  Spacer(Modifier.width(8.dp))
                  Text(
                    donorName,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Text(
                  listOf(
                    "تبرع للبرنامج",
                    relativeTime(w.strOf("created_at", "date", "paid_at")),
                  ).filter { it.isNotBlank() }.joinToString(" • "),
                  fontSize = 12.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Text(
                    fmt(gems),
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFFC2410C),
                    fontSize = 17.sp,
                  )
                  Spacer(Modifier.width(4.dp))
                  GemIcon(Modifier.size(20.dp))
                }
                Text(
                  egpText(gems, state.gemsPerEgp),
                  fontSize = 12.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        } else {
          Card(
            Modifier.fillMaxWidth().padding(vertical = 4.dp)
              .clickable {
                openAdminDetail(w.strOf("username", "user"))
              },
            shape = RoundedCornerShape(16.dp)) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
              AvatarCircle(w.strOf("display_name", "username", "user", default = "؟"))
              Spacer(Modifier.width(12.dp))
              Column(Modifier.weight(1f)) {
                Text(w.strOf("display_name", "username", "user"), fontWeight = FontWeight.SemiBold)
                Text(relativeTime(w.strOf("created_at", "date", "paid_at")),
                  fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
              Column(horizontalAlignment = Alignment.End) {
                Text(if (egp >= 0) "${fmt(egp.toLong())} جنيه" else egpText(gems, state.gemsPerEgp),
                  fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text(" ${fmt(gems)}", fontSize = 12.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            }
          }
        }
      }
    }
  }
  adminDetail?.let { detail ->
    AdminUserDialog(state, detail,
      onClose = { adminDetail = null },
      onChanged = {
        adminDetail = null
        state.refreshProofs()
        state.refreshAdminUsers()
      })
  }
}

// ---------------- الترتيب ----------------

/** شارة مكافأة قصيرة: «مكافأة = الرقم» وأيقونة جوهرة بس. */
@Composable
private fun ExpectedRewardPill(amount: Long, onPodium: Boolean = false) {
  val label = "مكافأة = ${fmt(amount)}"
  val fontSize = when {
    onPodium && label.length <= 16 -> 11.sp
    onPodium && label.length <= 20 -> 10.sp
    onPodium -> 9.sp
    label.length <= 16 -> 13.sp
    label.length <= 20 -> 12.sp
    label.length <= 24 -> 11.sp
    else -> 10.sp
  }
  Box(
    Modifier.fillMaxWidth()
      .clip(RoundedCornerShape(50))
      .background(
        if (onPodium) Color.White.copy(alpha = 0.22f)
        else Color(0xFFC9A227).copy(alpha = 0.16f),
      )
      .border(
        1.dp,
        if (onPodium) Color.White.copy(alpha = 0.55f)
        else Color(0xFFC9A227).copy(alpha = 0.55f),
        RoundedCornerShape(50),
      )
      .padding(horizontal = 4.dp, vertical = 3.dp),
    contentAlignment = Alignment.Center,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        label,
        color = if (onPodium) Color.White else MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.ExtraBold,
        fontSize = fontSize,
        maxLines = 1,
        softWrap = false,
        textAlign = TextAlign.Center,
      )
      Spacer(Modifier.width(3.dp))
      GemIcon(Modifier.size(if (onPodium) 13.dp else 15.dp))
    }
  }
}

@Composable
fun LeaderboardScreen(state: AppState) {
  var selectedPeriod by remember { mutableStateOf("daily") }
  val rewardsEnabled = state.leaderboardRewardConfig.normalized().enabled
  // تعطيل المكافآت يشيل خانات اليوم/الأسبوع/الشهر والمكافآت من
  // عند المستخدمين؛ الترتيب نفسه يفضل ظاهرًا من بيانات اليوم.
  val period = if (rewardsEnabled) selectedPeriod else "daily"
  // للأدمن فقط: الضغط على أي مستخدم يفتح تفاصيله كاملة زي لوحة الأدمن
  val scope = rememberCoroutineScope()
  var adminDetail by remember { mutableStateOf<JSONObject?>(null) }
  var publicProfileRow by remember { mutableStateOf<JSONObject?>(null) }
  fun openAdminDetail(username: String) {
    if (state.me?.isAdmin != true || username.isBlank()) return
    scope.launch {
      runCatching { Api.adminUser(username) }
        .onSuccess { adminDetail = it.optJSONObject("user") ?: it }
    }
  }
  // آخر ترتيب محفوظ لكل فترة يتعرض فورًا — مفيش دوّار ولا شاشة
  // تحميل أبدًا مهما كان الجلب صعب، والتحديث صامت في الخلفية
  val items = state.leaderboardByPeriod[period] ?: emptyList()
  LaunchedEffect(period, state.gemBurst) { state.refreshLeaderboard(period) }
  // صورة أي مستخدم تتغير تظهر عند الكل على طول أثناء فتح الترتيب
  LaunchedEffect(period) {
    while (true) {
      kotlinx.coroutines.delay(15_000)
      // الشاشة فضلت مفتوحة عبر نهاية الفترة: كاش الفترة اللي
      // خلصت يتشال حتى لو التحديث اللي بعده فشل.
      state.pruneExpiredLeaderboardCache()
      state.refreshLeaderboard(period)
    }
  }
  // فرقعة شماريخ للأول فقط أول ما يدخل الترتيب، مرة واحدة في الدخول
  var championCelebrated by remember { mutableStateOf(false) }
  var championTrigger by remember { mutableStateOf(0) }
  val firstIsMe = items.firstOrNull()
    ?.strOf("username", "user")
    ?.equals(state.me?.username, ignoreCase = true) == true &&
    state.me?.username?.isNotBlank() == true
  val cachedMyRank = state.leaderboardMeByPeriod[period]
    ?.longOf("rank", default = -1) ?: -1
  LaunchedEffect(firstIsMe, cachedMyRank) {
    if (!championCelebrated && (firstIsMe || cachedMyRank == 1L)) {
      championCelebrated = true
      championTrigger++
    }
  }
  Box(Modifier.fillMaxSize()) {
    LeaderboardAnimatedBackground(state.dark, Modifier.matchParentSize())
  Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
    SectionTitle("ترتيب القراء ")
    if (rewardsEnabled) {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("daily" to "اليوم", "weekly" to "الأسبوع", "monthly" to "الشهر").forEach { (k, label) ->
          FilterChip(
            selected = selectedPeriod == k,
            onClick = { selectedPeriod = k },
            label = { Text(label) },
          )
        }
      }
      Spacer(Modifier.height(12.dp))
    }
    val myInfo = state.leaderboardMeByPeriod[period]
    val myListedIndex = items.indexOfFirst {
      it.strOf("username", "user")
        .equals(state.me?.username, ignoreCase = true)
    }
    // رقم الترتيب تسلسلي بلا تكرار: اللي في القائمة رقمه موضعه
    // فيها (16 ثم 17 عند التعادل)، وبره الخمسين رقم الخادم.
    val myRank = if (myListedIndex >= 0) {
      (myListedIndex + 1).toLong()
    } else {
      myInfo?.longOf("rank", default = -1) ?: -1
    }
    // جواهر الفترة من صف «أنت» أو صفي المدرج أيهما أحدث: صف
    // «أنت» القديم/الناقص ما يخفيش قراءة باينة في القائمة.
    val myGems = maxOf(
      myInfo?.longOf("gems", "total_gems", "earned", "score") ?: 0L,
      items.getOrNull(myListedIndex)
        ?.longOf("gems", "total_gems", "earned", "score") ?: 0L,
    )
    val iAmListed = myListedIndex >= 0
    var rewardNowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(period) {
      while (true) {
        rewardNowMillis = System.currentTimeMillis()
        kotlinx.coroutines.delay(1_000)
      }
    }
    val rewardConfig = state.leaderboardRewardConfig.normalized()
    val rewardMeta = state.leaderboardRewardMetaByPeriod[period]
    val periodTotalGems = listOf(
      "period_total_gems", "total_period_gems", "period_gems",
    ).firstNotNullOfOrNull { key ->
      rewardMeta?.optLong(key, 0L)?.takeIf { it > 0 }
    } ?: items.sumOf { it.longOf("gems", "total_gems", "earned", "score") }
    val rewardPool = rewardMeta?.optLong("reward_pool_gems", 0L)
      ?.takeIf { it > 0 }
      ?: leaderboardRewardPool(periodTotalGems, rewardConfig)
    val expectedRewards = leaderboardRewardsFromPool(rewardPool, rewardConfig)
    if (rewardsEnabled) GlassCard(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
      CountdownRankRow(
        leaderboardCountdownText(period, rewardNowMillis, state.dailyTasksConfig.leaderboardDailyResetHourCairo),
        myRank,
      )
    }
    // صف «أنت» بيظهر دايمًا حتى لو القائمة فاضية أو لسه ما قرأش
    // في الفترة: محدش يفتح الترتيب ويلاقي نفسه غايب (1.0.74)
    LazyColumn {
        if (items.isEmpty()) {
          item {
            EmptyNote("لسه مفيش قراءة متسجلة في الفترة دي. ابدأ أنت وكون الأول ")
          }
        }
        // منصة الأوائل: الأول والثاني والثالث بأشكال فخمة مميزة
        item {
          val top = items.take(3)
          Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
          ) {
            // ترتيب المنصة بصريًا: الثاني، الأول في النص أطول، الثالث
            listOf(1, 0, 2).forEach { idx ->
              val u = top.getOrNull(idx)
              if (u == null) { Spacer(Modifier.weight(1f)); return@forEach }
              val username = u.strOf("username", "user")
              val displayName = u.strOf("display_name").ifBlank { username.substringBefore("@") }
              val gems = u.longOf("gems", "total_gems", "earned", "score")
              val isMe = username.equals(state.me?.username, ignoreCase = true)
              val (grad, icon) = when (idx) {
                0 -> listOf(Color(0xFFF6D365), Color(0xFFC9A227), Color(0xFF8A6D1F)) to Icons.Rounded.EmojiEvents
                1 -> listOf(Color(0xFFE8EEF2), Color(0xFF9AA7B1), Color(0xFF5F6B73)) to Icons.Rounded.WorkspacePremium
                else -> listOf(Color(0xFFF0B27A), Color(0xFFB87333), Color(0xFF7C4A1E)) to Icons.Rounded.MilitaryTech
              }
              Column(
                Modifier.weight(1f)
                  .clip(RoundedCornerShape(20.dp))
                  .clickable { publicProfileRow = u }
                  .background(Brush.verticalGradient(grad))
                  .then(if (isMe) Modifier.border(2.dp, Color(0xFF0B7A67), RoundedCornerShape(20.dp)) else Modifier)
                  .padding(horizontal = 6.dp, vertical = if (idx == 0) 16.dp else 11.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                Icon(icon, contentDescription = null, tint = Color.White,
                  modifier = Modifier.size(if (idx == 0) 40.dp else 30.dp))
                Spacer(Modifier.height(6.dp))
                FramedAvatar(displayName.ifBlank { "؟" }, u.strOf("avatar_url").ifBlank { null }, (idx + 1).toLong(), if (idx == 0) 40 else 34)
                Spacer(Modifier.height(6.dp))
                Text(leaderboardName(displayName, isMe),
                  color = Color.White, fontWeight = FontWeight.ExtraBold,
                  fontSize = if (idx == 0) 15.sp else 13.sp, maxLines = 1,
                  overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                  modifier = Modifier.fillMaxWidth())
                if (u.latestBadge() != null) {
                  Spacer(Modifier.height(3.dp))
                  LatestBadgePill(u, onPodium = true)
                }
                Text(fmt(idx + 1), color = Color.White.copy(alpha = 0.92f),
                  fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                  GemIcon(Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text(fmt(gems), color = Color.White, fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp)
                }
                if (rewardsEnabled && idx < rewardConfig.winnerCount) {
                  Spacer(Modifier.height(3.dp))
                  ExpectedRewardPill(
                    expectedRewards.getOrElse(idx) { 0L }, onPodium = true,
                  )
                }
                if (u.firstStreak() >= 2) {
                  Spacer(Modifier.height(3.dp))
                  FirstStreakPill(u.firstStreak(), onPodium = true)
                }
                Spacer(Modifier.height(4.dp))
                LeaderboardSupportPill(
                  state = state,
                  board = "reading",
                  period = period,
                  row = u,
                  onPodium = true,
                )
                Spacer(Modifier.height(4.dp))
                LeaderboardFollowPill(state, u, onPodium = true)
              }
            }
          }
          Spacer(Modifier.height(8.dp))
        }
        // باقي القائمة منزلقة، وصف «أنت» باسمه وترتيبه زي ما هو
        items(
          items.drop(3).withIndex().toList(),
          key = { (i, u) ->
            "lb-${i + 4}-" +
              u.strOf("username", "user").ifBlank { "row" }
          },
        ) { (i, u) ->
          val index = i + 3
          val username = u.strOf("username", "user")
          val displayName = u.strOf("display_name").ifBlank { username.substringBefore("@") }
          val gems = u.longOf("gems", "total_gems", "earned", "score")
          val rank = (index + 1).toLong()
          val isMe = username.equals(state.me?.username, ignoreCase = true)
          GlassCard(
            Modifier.fillMaxWidth().padding(vertical = 4.dp)
              .then(if (isMe) Modifier.border(1.5.dp, Color(0xFFC9A227), RoundedCornerShape(22.dp)) else Modifier)
              .clickable { publicProfileRow = u }
          ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
              Box(
                Modifier.size(38.dp).clip(CircleShape)
                  .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
              ) {
                Text(fmt(rank), fontSize = 15.sp, fontWeight = FontWeight.ExtraBold,
                  color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
              Spacer(Modifier.width(10.dp))
              FramedAvatar(displayName.ifBlank { "؟" }, u.strOf("avatar_url").ifBlank { null }, rank, 32)
              Spacer(Modifier.width(10.dp))
              Column(Modifier.weight(1f)) {
                Text(leaderboardName(displayName, isMe),
                  fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1,
                  overflow = TextOverflow.Ellipsis)
                val lvl = u.longOf("level", default = -1)
                if (lvl >= 0) Text("ليفل ${fmt(lvl)}", fontSize = 12.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (u.latestBadge() != null) {
                  Spacer(Modifier.height(3.dp))
                  LatestBadgePill(u)
                }
                if (rewardsEnabled && rank <= rewardConfig.winnerCount) {
                  Spacer(Modifier.height(3.dp))
                  ExpectedRewardPill(
                    expectedRewards.getOrElse((rank - 1).toInt()) { 0L },
                  )
                }
                if (u.firstStreak() >= 2) {
                  Spacer(Modifier.height(3.dp))
                  FirstStreakPill(u.firstStreak())
                }
                // متابعة تحت الاسم مش جنبه، فالاسم ياخد عرض
                // الصف كله والجواهر بس اللي على الطرف.
                if (!username.equals(state.me?.username, ignoreCase = true)) {
                  Spacer(Modifier.height(4.dp))
                  Box(Modifier.width(92.dp)) {
                    LeaderboardFollowPill(state, u)
                  }
                }
              }
              Spacer(Modifier.width(8.dp))
              Row(verticalAlignment = Alignment.CenterVertically) {
                GemIcon(Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(fmt(gems), fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.primary)
              }
            }
          }
        }
        // صف «أنت» دايمًا لو مش في أعلى 50: برقمه لو معروف،
        // وبجواهره على أي حال، وحتى لو لسه صفر في الفترة دي
        if (!iAmListed) {
          item {
            Spacer(Modifier.height(8.dp))
            GlassCard(
              Modifier.fillMaxWidth()
                .border(1.5.dp, Color(0xFFC9A227), RoundedCornerShape(22.dp))
            ) {
              Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                  Modifier.size(38.dp).clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(Color(0xFF12A58C), Color(0xFF065F56)))),
                  contentAlignment = Alignment.Center,
                ) {
                  Text(if (myRank > 0) fmt(myRank) else "—", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold,
                    color = Color.White)
                }
                Spacer(Modifier.width(10.dp))
                FramedAvatar(state.me?.displayName?.ifBlank { "؟" } ?: "؟", myInfo?.strOf("avatar_url")?.ifBlank { null } ?: state.me?.avatarUrl, myRank.coerceAtLeast(1), 32)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                  Text(leaderboardName(state.me?.displayName?.ifBlank { state.me?.username?.substringBefore("@") ?: "" } ?: "", isMe = true),
                    fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                  Text(
                    when {
                      myRank > 0 -> "ترتيبك الحالي"
                      myGems > 0 -> "جواهرك في الفترة دي"
                      else -> "لسه ما قرأتش في الفترة دي، ابدأ وادخل الترتيب"
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                  if (myInfo?.latestBadge() != null) {
                    Spacer(Modifier.height(3.dp))
                    myInfo?.let { LatestBadgePill(it) }
                  }
                  if (rewardsEnabled && myRank in 1..rewardConfig.winnerCount.toLong()) {
                    Spacer(Modifier.height(3.dp))
                    ExpectedRewardPill(
                      expectedRewards.getOrElse((myRank - 1).toInt()) { 0L },
                    )
                  }
                  if ((myInfo?.firstStreak() ?: 0L) >= 2) {
                    Spacer(Modifier.height(3.dp))
                    FirstStreakPill(myInfo?.firstStreak() ?: 0L)
                  }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                  GemIcon(Modifier.size(18.dp))
                  Spacer(Modifier.width(4.dp))
                  Text(fmt(myGems), fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary)
                }
              }
            }
            Spacer(Modifier.height(10.dp))
          }
        }
    }
  }
    ChampionFireworks(championTrigger)
  }
  publicProfileRow?.let { row ->
    PublicProfileDialog(
      state = state,
      row = row,
      onClose = { publicProfileRow = null },
      onAdminDetail = { username ->
        publicProfileRow = null
        openAdminDetail(username)
      },
    )
  }
  adminDetail?.let { detail ->
    AdminUserDialog(state, detail,
      onClose = { adminDetail = null },
      onChanged = {
        adminDetail = null
        state.refreshLeaderboard(period)
        state.refreshAdminUsers()
      })
  }
}

// ---------------- الإذاعة / الإشعارات ----------------

@Composable
fun BroadcastsScreen(state: AppState) {
  val scope = rememberCoroutineScope()
  val context = LocalContext.current
  var confirmDeleteId by remember { mutableStateOf<String?>(null) }
  var confirmDeleteAll by remember { mutableStateOf(false) }
  // أول ما يفتح الجرس الأرقام تتلغي على طول كأنه قرأ كل حاجة
  // (أحمد 1.0.53)، مش لازم يضغط على الرسالة نفسها
  LaunchedEffect(Unit) {
    state.markAllBroadcastsRead()
    state.refreshBroadcasts(notify = false)
  }
  // وطول ما الجرس مفتوح أي إشعار يوصل يبقى مقروء على طول
  LaunchedEffect(state.broadcasts.map { it.strOf("id", "_id") }) {
    if (state.unreadBroadcasts > 0) state.markAllBroadcastsRead()
  }
  Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.weight(1f)) { SectionTitle("الإذاعة والإشعارات ") }
      if (state.broadcasts.isNotEmpty()) {
        TextButton(onClick = { confirmDeleteAll = true }) {
          Icon(Icons.Rounded.Delete, contentDescription = null,
            tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(4.dp))
          Text("حذف الكل", color = MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.Bold)
        }
      }
    }
    if (state.broadcasts.isEmpty()) {
      EmptyNote("مفيش رسائل من الإدارة لسه. أول ما توصل رسالة هتلاقيها هنا ويجيلك إشعار بيها.")
    } else {
      LazyColumn {
        items(state.broadcasts.take(50)) { b ->
          val id = b.strOf("id", "_id")
          val read = id in state.store.readBroadcastIds()
          val winnerNotice = com.iqra.app.data.isLeaderboardWinnerBroadcast(b) ||
            com.iqra.app.data.isStreakBadgeBroadcast(b)
          val image = b.strOf("image_url", "image")
          val link = b.strOf("link_url", "link", "url")
          Card(
            Modifier.fillMaxWidth().padding(vertical = 5.dp)
              .clickable {
                if (id.isNotBlank()) {
                  state.store.markBroadcastRead(id)
                  state.refreshUnread()
                  scope.launch { runCatching { Api.markBroadcastRead(id) } }
                }
                if (link.isNotBlank()) runCatching {
                  // روابط الإذاعة https/http بس؛ intent/file/tel
                  // وغيرها ما تتفتحش من إشعار أبدًا.
                  val uri = Uri.parse(link)
                  if (uri.scheme.equals("https", true) ||
                    uri.scheme.equals("http", true)) {
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                  }
                }
              },
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
              containerColor = if (winnerNotice) Color(0xFFC9A227).copy(alpha = 0.20f)
              else if (read) MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
              else Color(0xFFC9A227).copy(alpha = 0.16f)),
          ) {
            Column(Modifier.padding(16.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                if (winnerNotice) GemIcon(Modifier.size(26.dp))
                else Icon(Icons.Rounded.Notifications, contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(com.iqra.app.data.broadcastDisplayTitle(b),
                  fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (!read) Box(Modifier.size(10.dp).clip(CircleShape)
                  .background(MaterialTheme.colorScheme.error))
                IconButton(onClick = { confirmDeleteId = id },
                  modifier = Modifier.size(36.dp)) {
                  Icon(Icons.Rounded.Delete,
                    contentDescription = "امسح الإشعار ده من عندك",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp))
                }
              }
              val body = com.iqra.app.data.broadcastDisplayBody(b)
              if (body.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(body, fontSize = 14.sp)
              }
              if (image.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                NetImage(
                  url = image,
                  modifier = Modifier.fillMaxWidth().height(180.dp)
                    .clip(RoundedCornerShape(14.dp)),
                )
              }
              if (link.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text("افتح الرابط ", color = MaterialTheme.colorScheme.primary,
                  fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
              }
              val date = relativeTime(b.strOf("created_at", "date"))
              if (date.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(date, fontSize = 12.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            }
          }
        }
      }
    }
  }
  // تأكيد نعم/لا قبل الحذف، والحذف من عنده هو بس (أحمد 1.0.53)
  confirmDeleteId?.let { delId ->
    AlertDialog(
      onDismissRequest = { confirmDeleteId = null },
      title = { Text("تمسح الإشعار ده؟") },
      text = { Text("هيتمسح من عندك انت بس، مش عند الناس كلها.") },
      confirmButton = {
        TextButton(onClick = {
          state.deleteBroadcastMine(delId)
          confirmDeleteId = null
        }) { Text("نعم، امسح", color = MaterialTheme.colorScheme.error,
          fontWeight = FontWeight.Bold) }
      },
      dismissButton = {
        TextButton(onClick = { confirmDeleteId = null }) { Text("لا") }
      },
    )
  }
  if (confirmDeleteAll) {
    AlertDialog(
      onDismissRequest = { confirmDeleteAll = false },
      title = { Text("تمسح كل الإشعارات؟") },
      text = { Text("هتتمسح من عندك انت بس، مش عند الناس كلها.") },
      confirmButton = {
        TextButton(onClick = {
          state.deleteAllBroadcastsMine()
          confirmDeleteAll = false
        }) { Text("نعم، امسح الكل", color = MaterialTheme.colorScheme.error,
          fontWeight = FontWeight.Bold) }
      },
      dismissButton = {
        TextButton(onClick = { confirmDeleteAll = false }) { Text("لا") }
      },
    )
  }
}

// ---------------- الإعدادات ----------------

@Composable
fun SettingsScreen(state: AppState) {
  val scope = rememberCoroutineScope()
  Box(Modifier.fillMaxSize()) {
    SettingsAnimatedBackground(state.dark, Modifier.matchParentSize())
  Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
      .padding(horizontal = 16.dp, vertical = 10.dp)
  ) {
    // زخرفة كلاسيكية فخمة: خط ذهبي ونجمة في النص
    Row(Modifier.fillMaxWidth().padding(bottom = 14.dp),
      verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.weight(1f).height(1.5.dp)
        .background(Brush.horizontalGradient(listOf(Color.Transparent, Color(0xFFC9A227)))))
      Text("  ۞  ", color = Color(0xFFC9A227), fontSize = 16.sp)
      Box(Modifier.weight(1f).height(1.5.dp)
        .background(Brush.horizontalGradient(listOf(Color(0xFFC9A227), Color.Transparent))))
    }

    // لوحة الأدمن أول خانة في الإعدادات، للأدمن بس؛ المستخدم
    // العادي ما يشوفهاش أصلًا (طلب أحمد تجريبي 1.0.73).
    if (state.me?.canAdmin == true) {
      GlassCard(
        Modifier.fillMaxWidth().clickable { state.screen = Screen.ADMIN }
      ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Rounded.AdminPanelSettings,
            contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Spacer(Modifier.width(12.dp))
          Column(Modifier.weight(1f)) {
            Text("لوحة الأدمن", fontWeight = FontWeight.ExtraBold)
            Text(
              if (state.adminPendingWithdrawals > 0) {
                "طلبات سحب مستنية: ${fmt(state.adminPendingWithdrawals)}"
              } else "إدارة التطبيق والمستخدمين والسحب",
              fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          if (state.adminPendingWithdrawals > 0) {
            Box(
              Modifier.clip(CircleShape)
                .background(Color(0xFFC2410C))
                .padding(horizontal = 8.dp, vertical = 2.dp),
              contentAlignment = Alignment.Center,
            ) {
              Text(fmt(state.adminPendingWithdrawals), color = Color.White,
                fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.width(8.dp))
          }
          Text("‹", fontSize = 22.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      Spacer(Modifier.height(12.dp))
    }

    // تبديل الحساب العائلي بنفس الجيميل: ما يظهرش إلا لو
    // الصلاحية مفعّلة أو فيه حسابات إضافية (1.0.74).
    FamilyAccountSection(state)

    GlassCard(Modifier.fillMaxWidth()) {
      Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (state.dark) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
          contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
          Text("الوضع الداكن", fontWeight = FontWeight.SemiBold)
          Text(if (state.dark) "شغال دلوقتي " else "الوضع الفاتح شغال ",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = state.dark, onCheckedChange = {
          state.theme = if (it) "dark" else "light"
          state.saveSettings()
        })
      }
    }

    Spacer(Modifier.height(12.dp))
    GlassCard(Modifier.fillMaxWidth()) {
      Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.MenuBook,
          contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
          Text("داكن للمصحف فقط", fontWeight = FontWeight.SemiBold)
          Text(if (state.mushafDark) "صفحة المصحف سودة والحروف بيضة" else "صفحة المصحف كريمية زي ما هي",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = state.mushafDark, onCheckedChange = {
          state.mushafDark = it
          state.saveSettings()
        })
      }
    }

    Spacer(Modifier.height(12.dp))
    GlassCard(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Rounded.Notifications,
            contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Spacer(Modifier.width(12.dp))
          Column(Modifier.weight(1f)) {
            Text("تذكير", fontWeight = FontWeight.SemiBold)
            Text(
              if (state.reminderEnabled)
                "هنفكرك تكمل قراءتك كل ${state.reminderIntervalHours} ساعة"
              else "التذكير متعطل، وباقي الإشعارات شغالة زي ما هي",
              fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Switch(checked = state.reminderEnabled, onCheckedChange = {
            state.reminderEnabled = it
            state.store.reminderEnabled = it
            com.iqra.app.Reminder.schedule(state.appContext)
          })
        }
        if (state.reminderEnabled) {
          Spacer(Modifier.height(10.dp))
          var reminderMenu by remember { mutableStateOf(false) }
          val reminderOptions = listOf(
            1 to "كل ساعة", 3 to "كل ٣ ساعات", 6 to "كل ٦ ساعات",
            12 to "كل ١٢ ساعة", 24 to "كل يوم",
          )
          Box(Modifier.fillMaxWidth()) {
            Card(
              Modifier.fillMaxWidth().clickable { reminderMenu = true },
              shape = RoundedCornerShape(14.dp),
            ) {
              Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                  reminderOptions.firstOrNull { it.first == state.reminderIntervalHours }?.second
                    ?: "كل ساعة",
                  fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("▾", fontSize = 18.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            }
            DropdownMenu(expanded = reminderMenu,
              onDismissRequest = { reminderMenu = false }) {
              reminderOptions.forEach { (hours, label) ->
                DropdownMenuItem(
                  text = { Text(label,
                    fontWeight = if (state.reminderIntervalHours == hours)
                      FontWeight.Bold else FontWeight.Normal) },
                  onClick = {
                    state.reminderIntervalHours = hours
                    state.store.reminderIntervalHours = hours
                    com.iqra.app.Reminder.schedule(state.appContext)
                    reminderMenu = false
                  },
                )
              }
            }
          }
        }
      }
    }

    Spacer(Modifier.height(16.dp))
    Text("اللغة", fontWeight = FontWeight.Bold, fontSize = 17.sp)
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      listOf("ar" to "العربية", "en" to "English").forEach { (code, label) ->
        Button(onClick = { state.language = code; state.saveSettings() },
          modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(14.dp),
          colors = androidx.compose.material3.ButtonDefaults.buttonColors(
            containerColor = if (state.language == code) MaterialTheme.colorScheme.primary
              else MaterialTheme.colorScheme.surfaceVariant)) {
          Text(label, fontWeight = FontWeight.Bold)
        }
      }
    }
    Spacer(Modifier.height(16.dp))
    Text("شكل الصفحة", fontWeight = FontWeight.Bold, fontSize = 17.sp)
    Text("اختار الشكل اللي يريح عينك، وهيتحفظ على حسابك",
      fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(10.dp))
    // خانة منسدلة واحدة زي القراء بالظبط: تدوس تختار الشكل ويتحفظ فورًا
    var shapeMenu by remember { mutableStateOf(false) }
    val currentStyle = pageStyle(state.shape)
    Box(Modifier.fillMaxWidth()) {
      Card(
        Modifier.fillMaxWidth().clickable { shapeMenu = true },
        shape = RoundedCornerShape(14.dp),
      ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
          Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(10.dp))
              .background(Brush.linearGradient(
                if (state.dark) currentStyle.darkBg else currentStyle.lightBg)),
            contentAlignment = Alignment.Center,
          ) {
            Text("۞", fontSize = 17.sp,
              color = if (state.dark) Color(0xFFF2EDE0) else Color(0xFF22301F))
          }
          Spacer(Modifier.width(10.dp))
          Text(currentStyle.name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
          Text("▾", fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      DropdownMenu(expanded = shapeMenu, onDismissRequest = { shapeMenu = false },
        modifier = Modifier.heightIn(max = 280.dp)) {
        (PAGE_STYLES + EXTRA_STYLES).forEach { style ->
          DropdownMenuItem(
            text = { Text(style.name, fontWeight = if (state.shape == style.id) FontWeight.Bold else FontWeight.Normal) },
            leadingIcon = {
              Box(
                Modifier.size(28.dp).clip(RoundedCornerShape(8.dp))
                  .background(Brush.linearGradient(
                    if (state.dark) style.darkBg else style.lightBg)),
                contentAlignment = Alignment.Center,
              ) {
                Text("۞", fontSize = 14.sp,
                  color = if (state.dark) Color(0xFFF2EDE0) else Color(0xFF22301F))
              }
            },
            trailingIcon = if (state.shape == style.id) {
              { Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp)) }
            } else null,
            onClick = {
              state.shape = style.id
              state.saveSettings()
              shapeMenu = false
            },
          )
        }
      }
    }

    Spacer(Modifier.height(16.dp))
    Text("خط المصحف", fontWeight = FontWeight.Bold, fontSize = 17.sp)
    Text("اختار الخط لوحده، من غير ما شكل الصفحة وألوانها تتغير",
      fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(10.dp))
    var fontMenu by remember { mutableStateOf(false) }
    val currentFont = quranFontOption(state.font)
    Box(Modifier.fillMaxWidth()) {
      Card(Modifier.fillMaxWidth().clickable { fontMenu = true }, shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text(currentFont.name, fontWeight = FontWeight.Bold)
            Text("بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ", fontFamily = currentFont.family, fontSize = 19.sp)
          }
          Text("▾", fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      DropdownMenu(expanded = fontMenu, onDismissRequest = { fontMenu = false },
        modifier = Modifier.heightIn(max = 380.dp)) {
        QURAN_FONTS.forEach { option ->
          DropdownMenuItem(
            text = { Column {
              Text(option.name, fontWeight = if (state.font == option.id) FontWeight.Bold else FontWeight.Normal)
              Text("بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ", fontFamily = option.family, fontSize = 20.sp)
            } },
            trailingIcon = if (state.font == option.id) {
              { Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp)) }
            } else null,
            onClick = { state.font = option.id; state.saveSettings(); fontMenu = false },
          )
        }
      }
    }

    Spacer(Modifier.height(8.dp))
    Text("صوت القارئ", fontWeight = FontWeight.Bold, fontSize = 17.sp)
    Spacer(Modifier.height(8.dp))
    // خانة منسدلة واحدة: تدوس تختار الشيخ ويتحفظ على طول
    var reciterMenu by remember { mutableStateOf(false) }
    val currentReciter = RECITERS.firstOrNull { it.folder == state.reciter } ?: RECITERS.first()
    Box(Modifier.fillMaxWidth()) {
      Card(
        Modifier.fillMaxWidth().clickable { reciterMenu = true },
        shape = RoundedCornerShape(14.dp),
      ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Rounded.Headphones, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
          Spacer(Modifier.width(10.dp))
          Text(currentReciter.name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
          Text("▾", fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      DropdownMenu(expanded = reciterMenu, onDismissRequest = { reciterMenu = false },
        modifier = Modifier.heightIn(max = 280.dp)) {
        RECITERS.forEach { r ->
          DropdownMenuItem(
            text = { Text(r.name, fontWeight = if (state.reciter == r.folder) FontWeight.Bold else FontWeight.Normal) },
            leadingIcon = if (state.reciter == r.folder) {
              { Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp)) }
            } else null,
            onClick = {
              state.reciter = r.folder
              state.saveSettings()
              reciterMenu = false
            },
          )
        }
      }
    }


    Spacer(Modifier.height(16.dp))
    Text("محرك القراءة", fontWeight = FontWeight.Bold, fontSize = 17.sp)
    Spacer(Modifier.height(10.dp))
    // محركات مرقمة في مربع واحد (أحمد): 1 الافتراضي المفعل،
    // 2 تنزيل حوالي 65 ميجا، 3 تنزيل حوالي 88 ميجا، 4 محرك 1
    // + مساعد Gemini الاختياري بمفتاح المستخدم نفسه.
    var engineChoice by remember { mutableStateOf(state.tilawa.engineChoice) }
    var modelBusy by remember { mutableStateOf(false) }
    var modelError by remember { mutableStateOf("") }
    var fullProgress by remember { mutableStateOf(state.tilawa.fullDownloadProgress) }
    var fullDownloading by remember { mutableStateOf(state.tilawa.fullDownloading) }
    var fullDownloaded by remember { mutableStateOf(state.tilawa.fullDownloaded) }
    var downloadJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var confirmMeteredDownload by remember { mutableStateOf(0) }
    var geminiHasKey by remember { mutableStateOf(state.tilawa.geminiHasKey) }
    var geminiKeyInput by remember { mutableStateOf("") }
    var geminiMsg by remember { mutableStateOf("") }
    val fastContext = LocalContext.current
    var fastDownloaded by remember {
      mutableStateOf(EnsembleQuranAsr.fastDownloaded(fastContext))
    }
    var fastDownloading by remember { mutableStateOf(false) }
    var fastProgress by remember { mutableStateOf(0) }
    LaunchedEffect(fullDownloading) {
      while (fullDownloading) {
        fullProgress = state.tilawa.fullDownloadProgress
        fullDownloaded = state.tilawa.fullDownloaded
        kotlinx.coroutines.delay(250L)
        fullDownloading = state.tilawa.fullDownloading
      }
      fullProgress = state.tilawa.fullDownloadProgress
      fullDownloaded = state.tilawa.fullDownloaded
    }
    fun chooseEngine(choice: Int) {
      if (modelBusy) return
      modelBusy = true
      modelError = ""
      scope.launch {
        val ok = runCatching { state.tilawa.setEngineChoice(choice) }
          .getOrDefault(false)
        engineChoice = state.tilawa.engineChoice
        fullDownloaded = state.tilawa.fullDownloaded
        fastDownloaded = EnsembleQuranAsr.fastDownloaded(fastContext)
        if (!ok) {
          modelError = when (choice) {
            2 -> "نزّل محرك رقم ٢ الأول من الزرار اللي تحت"
            3 -> "نزّل محرك رقم ٣ الأول من الزرار اللي تحت"
            4 -> "حط مفتاح Gemini بتاعك الأول من الخانة اللي تحت"
            else -> "معرفناش نبدّل المحرك دلوقتي، حاول تاني"
          }
        }
        modelBusy = false
      }
    }
    fun startFullDownload() {
      if (fullDownloading || fullDownloaded) return
      if (state.netKind() == NetKind.OFFLINE) {
        modelError = "مفيش نت دلوقتي، وصّل نت وحاول تاني"
        return
      }
      modelError = ""
      fullDownloading = true
      downloadJob = scope.launch {
        try {
          val ok = state.tilawa.downloadFull { pct -> fullProgress = pct }
          fullDownloaded = state.tilawa.fullDownloaded
          if (ok) {
            chooseEngine(2)
          } else {
            modelError = state.tilawa.fullDownloadError
              .ifBlank { "معرفناش ننزّل محرك رقم ٢، حاول تاني" }
          }
        } catch (e: kotlinx.coroutines.CancellationException) {
          // إيقاف مقصود، والجزئي محفوظ للاستئناف.
        } finally {
          fullDownloading = false
          fullProgress = state.tilawa.fullDownloadProgress
          fullDownloaded = state.tilawa.fullDownloaded
        }
      }
    }
    fun startFastDownload() {
      if (fastDownloading || fastDownloaded) return
      if (state.netKind() == NetKind.OFFLINE) {
        modelError = "مفيش نت دلوقتي، وصّل نت وحاول تاني"
        return
      }
      modelError = ""
      fastDownloading = true
      scope.launch {
        val ok = runCatching {
          kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            EnsembleQuranAsr.downloadFast(fastContext) { pct -> fastProgress = pct }
          }
        }.getOrDefault(false)
        fastDownloaded = EnsembleQuranAsr.fastDownloaded(fastContext)
        fastDownloading = false
        if (ok && fastDownloaded) {
          chooseEngine(3)
        } else if (!ok) {
          modelError = "معرفناش ننزّل محرك رقم ٣، حاول تاني والجزئي محفوظ للاستئناف"
        }
      }
    }
    GlassCard(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(16.dp)) {
        listOf(
          Triple(1, "محرك رقم ١", "الافتراضي"),
          Triple(2, "محرك رقم ٢", "تنزيل حوالي ٦٥ ميجا"),
          Triple(3, "محرك رقم ٣", "تنزيل حوالي ٨٨ ميجا"),
          Triple(4, "محرك رقم ٤", "مساعد Gemini بمفتاحك، اختياري"),
        ).forEach { (choice, title, subtitle) ->
          val selected = engineChoice == choice
          Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
              .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else Color.Transparent
              )
              .border(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant,
                RoundedCornerShape(14.dp),
              )
              .clickable(enabled = !modelBusy) {
                when {
                  choice == 2 && !fullDownloaded ->
                    modelError = "نزّل محرك رقم ٢ الأول من الزرار اللي تحت"
                  choice == 3 && !fastDownloaded ->
                    modelError = "نزّل محرك رقم ٣ الأول من الزرار اللي تحت"
                  choice == 4 && !geminiHasKey ->
                    modelError = "حط مفتاح Gemini بتاعك الأول من الخانة اللي تحت"
                  else -> chooseEngine(choice)
                }
              }
              .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.MenuBook,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
              Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
              Text(
                subtitle,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp,
              )
            }
            if (selected) {
              Text("شغال", fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
            }
          }
          Spacer(Modifier.height(8.dp))
        }
        if (fullDownloading || fullProgress in 1..99) {
          Box(
            Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(50))
              .background(MaterialTheme.colorScheme.surfaceVariant)
          ) {
            Box(
              Modifier.fillMaxWidth((fullProgress / 100f).coerceIn(0.02f, 1f))
                .height(12.dp).clip(RoundedCornerShape(50))
                .background(Brush.horizontalGradient(
                  listOf(Color(0xFF0B7A67), Color(0xFFF3D27A))))
            )
          }
          Text(
            "تنزيل محرك رقم ٢: ${fmt(fullProgress)}٪ من حوالي ٦٥ ميجا",
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
          )
        }
        if (fastDownloading || fastProgress in 1..99) {
          Box(
            Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(50))
              .background(MaterialTheme.colorScheme.surfaceVariant)
          ) {
            Box(
              Modifier.fillMaxWidth((fastProgress / 100f).coerceIn(0.02f, 1f))
                .height(12.dp).clip(RoundedCornerShape(50))
                .background(Brush.horizontalGradient(
                  listOf(Color(0xFF0B7A67), Color(0xFFF3D27A))))
            )
          }
          Text(
            "تنزيل محرك رقم ٣: ${fmt(fastProgress)}٪ من حوالي ٨٨ ميجا",
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
          )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          Button(
            onClick = {
              when {
                fullDownloading -> {
                  downloadJob?.cancel()
                  fullDownloading = false
                }
                fullDownloaded -> chooseEngine(2)
                state.netKind() == NetKind.METERED -> confirmMeteredDownload = 2
                state.netKind() == NetKind.OFFLINE ->
                  modelError = "مفيش نت دلوقتي، وصّل نت وحاول تاني"
                else -> startFullDownload()
              }
            },
            enabled = !modelBusy,
            modifier = Modifier.weight(1f).height(50.dp),
            shape = RoundedCornerShape(14.dp),
          ) {
            Text(
              when {
                fullDownloading -> "أوقف تنزيل ٢"
                fullDownloaded -> "محرك رقم ٢ منزّل"
                state.tilawa.fullPartBytes > 0 -> "كمّل تنزيل ٢"
                else -> "نزّل محرك رقم ٢"
              },
              fontWeight = FontWeight.Bold,
            )
          }
          if (fullDownloaded || state.tilawa.fullPartBytes > 0) {
            OutlinedButton(
              onClick = {
                scope.launch {
                  state.tilawa.deleteFullModel()
                  engineChoice = state.tilawa.engineChoice
                  fullDownloaded = false
                  fullProgress = 0
                }
              },
              enabled = !modelBusy && !fullDownloading,
              modifier = Modifier.height(50.dp),
              shape = RoundedCornerShape(14.dp),
            ) { Text("احذف ٢", fontWeight = FontWeight.Bold) }
          }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          Button(
            onClick = {
              when {
                fastDownloading -> Unit
                fastDownloaded -> chooseEngine(3)
                state.netKind() == NetKind.METERED -> confirmMeteredDownload = 3
                state.netKind() == NetKind.OFFLINE ->
                  modelError = "مفيش نت دلوقتي، وصّل نت وحاول تاني"
                else -> startFastDownload()
              }
            },
            enabled = !modelBusy && !fastDownloading,
            modifier = Modifier.weight(1f).height(50.dp),
            shape = RoundedCornerShape(14.dp),
          ) {
            Text(
              when {
                fastDownloading -> "بينزّل ٣…"
                fastDownloaded -> "محرك رقم ٣ منزّل"
                EnsembleQuranAsr.fastPartBytes(fastContext) > 0 -> "كمّل تنزيل ٣"
                else -> "نزّل محرك رقم ٣"
              },
              fontWeight = FontWeight.Bold,
            )
          }
          if (fastDownloaded || EnsembleQuranAsr.fastPartBytes(fastContext) > 0) {
            OutlinedButton(
              onClick = {
                scope.launch {
                  if (engineChoice == 3) {
                    runCatching { state.tilawa.setEngineChoice(1) }
                    engineChoice = state.tilawa.engineChoice
                  }
                  EnsembleQuranAsr.deleteFast(fastContext)
                  fastDownloaded = false
                  fastProgress = 0
                }
              },
              enabled = !modelBusy && !fastDownloading,
              modifier = Modifier.height(50.dp),
              shape = RoundedCornerShape(14.dp),
            ) { Text("احذف ٣", fontWeight = FontWeight.Bold) }
          }
        }

        // محرك رقم ٤: مساعد Gemini اختياري بمفتاح المستخدم.
        // الشرح والخطوات هنا عشان المستخدم يجيب مفتاحه بنفسه،
        // والمفتاح يتحفظ مشفرًا على الجهاز بس.
        Spacer(Modifier.height(14.dp))
        Text(
          "مفتاح Gemini لمحرك رقم ٤",
          fontWeight = FontWeight.Bold, fontSize = 15.sp,
        )
        Text(
          "ده اختياري خالص، ومحرك رقم ١ هو الافتراضي زي ما هو. " +
            "لو شغّلت محرك رقم ٤ صوتك وقت القراءة هيروح لجوجل " +
            "مباشرة بمفتاحك انت، وGemini مساعد بس: ما بيعدّيش " +
            "كلمة لوحده، لازم المحرك المحلي يأكدها الأول. " +
            "مفتاحك بيتحفظ مشفرًا على جهازك بس، ومش بيتبعت لينا " +
            "ولا بيظهر بعد ما تحفظه. الاستخدام على حسابك عند " +
            "جوجل وله حدود مجانية، وبعدها ممكن يحتاج تفعيل دفع " +
            "عندهم لو عديت الحد.",
          fontSize = 13.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          lineHeight = 20.sp,
          modifier = Modifier.padding(top = 6.dp),
        )
        Text(
          "تجيب المفتاح ازاي؟\n" +
            "١- دوس زرار «افتح صفحة المفتاح» وسجّل دخول بحساب جوجل.\n" +
            "٢- وافق على الشروط؛ لو حسابك جديد جوجل هيعملك مشروع ومفتاح لوحده.\n" +
            "٣- لو عندك مشروع قديم: Dashboard ثم Projects ثم Import projects، وبعدين API Keys ثم Create API key.\n" +
            "٤- انسخ المفتاح والصقه هنا ودوس «احفظ وفعّل محرك رقم ٤».",
          fontSize = 13.sp,
          lineHeight = 20.sp,
          modifier = Modifier.padding(top = 8.dp),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
          onClick = {
            runCatching {
              fastContext.startActivity(
                Intent(
                  Intent.ACTION_VIEW,
                  Uri.parse("https://aistudio.google.com/apikey"),
                ),
              )
            }.onFailure {
              geminiMsg = "معرفناش نفتح الصفحة، افتح aistudio.google.com/apikey من المتصفح"
            }
          },
          modifier = Modifier.fillMaxWidth().height(50.dp),
          shape = RoundedCornerShape(14.dp),
        ) { Text("افتح صفحة المفتاح", fontWeight = FontWeight.Bold) }
        if (geminiHasKey) {
          Text(
            "المفتاح محفوظ على جهازك.",
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 10.dp),
          )
          Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Button(
              onClick = { chooseEngine(4) },
              enabled = !modelBusy && engineChoice != 4,
              modifier = Modifier.weight(1f).height(50.dp),
              shape = RoundedCornerShape(14.dp),
            ) {
              Text(
                if (engineChoice == 4) "محرك رقم ٤ شغال" else "فعّل محرك رقم ٤",
                fontWeight = FontWeight.Bold,
              )
            }
            OutlinedButton(
              onClick = {
                state.tilawa.clearGeminiKey()
                geminiHasKey = false
                geminiKeyInput = ""
                engineChoice = state.tilawa.engineChoice
                geminiMsg = "المفتاح اتمسح من جهازك، ورجعنا لمحرك رقم ١"
              },
              enabled = !modelBusy,
              modifier = Modifier.height(50.dp),
              shape = RoundedCornerShape(14.dp),
            ) { Text("احذف المفتاح", fontWeight = FontWeight.Bold) }
          }
        } else {
          OutlinedTextField(
            value = geminiKeyInput,
            onValueChange = { geminiKeyInput = it.trim() },
            label = { Text("الصق مفتاح Gemini هنا") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            shape = RoundedCornerShape(14.dp),
          )
          Button(
            onClick = {
              if (state.tilawa.saveGeminiKey(geminiKeyInput)) {
                geminiHasKey = true
                geminiKeyInput = ""
                geminiMsg = "المفتاح اتحفظ على جهازك"
                chooseEngine(4)
              } else {
                geminiMsg = "المفتاح شكله مش مظبوط، انسخه كامل من صفحة جوجل والصقه تاني"
              }
            },
            enabled = !modelBusy && geminiKeyInput.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(50.dp)
              .padding(top = 10.dp),
            shape = RoundedCornerShape(14.dp),
          ) { Text("احفظ وفعّل محرك رقم ٤", fontWeight = FontWeight.Bold) }
        }
        if (geminiMsg.isNotBlank()) {
          Text(
            geminiMsg,
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 8.dp),
          )
        }
        if (state.tilawa.geminiLastError.isNotBlank()) {
          Text(
            state.tilawa.geminiLastError,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
          )
        }
        if (modelBusy) {
          Text(
            "بنبدّل المحرك…",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
          )
        }
        if (modelError.isNotBlank()) {
          Text(
            modelError,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 8.dp),
          )
        }
        Text(
          "المحرك الشغال دلوقتي: محرك رقم " + when (engineChoice) {
            2 -> "٢"
            3 -> "٣"
            4 -> "٤"
            else -> "١"
          },
          fontSize = 12.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(top = 8.dp),
        )
      }
    }
    if (confirmMeteredDownload != 0) {
      val choice = confirmMeteredDownload
      val remainingMb = if (choice == 2) {
        ((state.tilawa.fullRemainingBytes + 1_048_575L) / 1_048_576L)
          .coerceAtLeast(1L)
      } else {
        88L
      }
      AlertDialog(
        onDismissRequest = { confirmMeteredDownload = 0 },
        title = { Text("تنزيل على بيانات الموبايل؟") },
        text = {
          Text(
            "انت شغال دلوقتي ببيانات موبايل أو شبكة محسوبة " +
              "بالاستهلاك. اللي فاضل تنزيله من محرك رقم " +
              (if (choice == 2) "٢" else "٣") +
              " حوالي ${fmt(remainingMb)} ميجا وهيتخصم من باقتك. " +
              "محرك رقم ١ شغال أصلًا من غير التنزيل ده. " +
              "تكمل ولا تستنى واي فاي؟"
          )
        },
        confirmButton = {
          TextButton(onClick = {
            confirmMeteredDownload = 0
            if (choice == 2) startFullDownload() else startFastDownload()
          }) {
            Text("نعم، نزّل دلوقتي", fontWeight = FontWeight.Bold)
          }
        },
        dismissButton = {
          TextButton(onClick = { confirmMeteredDownload = 0 }) {
            Text("لا، هستنى واي فاي")
          }
        },
      )
    }

    Spacer(Modifier.height(16.dp))
    GlassCard(Modifier.fillMaxWidth().clickable { state.startTour() }) {
      Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.MenuBook, contentDescription = null,
          tint = Color(0xFF16A34A), modifier = Modifier.size(30.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
          Text("شرح طريقة الاستخدام", fontWeight = FontWeight.Bold, fontSize = 16.sp)
          Text("جولة سريعة على خانات التطبيق كلها",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("‹", fontSize = 26.sp, color = Color(0xFF16A34A),
          fontWeight = FontWeight.Bold)
      }
    }

    Spacer(Modifier.height(16.dp))
    // التواصل مع الدعم الفني: أيقونة واتساب الخضراء، والرقم من تحكمات الأدمن
    val supportContext = LocalContext.current
    GlassCard(Modifier.fillMaxWidth().clickable {
      runCatching {
        supportContext.startActivity(Intent(Intent.ACTION_VIEW,
          Uri.parse("https://wa.me/" + state.supportWhatsappIntl)))
      }
    }) {
      Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
          Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF25D366)),
          contentAlignment = Alignment.Center,
        ) {
          Image(
            painter = painterResource(R.drawable.whatsapp_white),
            contentDescription = "واتساب",
            modifier = Modifier.size(30.dp),
          )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
          Text("التواصل مع الدعم الفني", fontWeight = FontWeight.Bold, fontSize = 16.sp)
          Text("دوس هنا وكلمنا واتساب على طول",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("‹", fontSize = 26.sp, color = Color(0xFF25D366),
          fontWeight = FontWeight.Bold)
      }
    }

    Spacer(Modifier.height(16.dp))
    // مشاركة التطبيق (أحمد 2026-12-28): ضغطة واحدة تنسخ رسالة المشاركة
    // في الكليبورد تلقائيًا وتفتح صفحة التحميل على طول.
    GlassCard(Modifier.fillMaxWidth().clickable {
      val shareText = "ده تطبيق لي قراءة القرآن 🌺 وكل ما تقراء هتاخد فلوس 🤑 تشجيع ليك علشان تقراء فقط 🤲\n" +
        "ده رابط التحميل 👇\nhttps://your-server.example.com"
      runCatching {
        val cm = supportContext.getSystemService(Context.CLIPBOARD_SERVICE)
          as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("مشاركة إقرأ", shareText))
      }
      runCatching {
        supportContext.startActivity(Intent(Intent.ACTION_VIEW,
          Uri.parse("https://your-server.example.com")))
      }
    }) {
      Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
          Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF16A34A)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(Icons.Rounded.Share, contentDescription = "مشاركة التطبيق",
            tint = Color.White, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
          Text("مشاركة التطبيق", fontWeight = FontWeight.Bold, fontSize = 16.sp)
          Text("دوس هنا وهيتنسخ رابط التحميل وتتفتح صفحة التحميل",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("‹", fontSize = 26.sp, color = Color(0xFF16A34A),
          fontWeight = FontWeight.Bold)
      }
    }

    Spacer(Modifier.height(16.dp))
    OutlinedButton(
      onClick = { scope.launch { state.logout() } },
      modifier = Modifier.fillMaxWidth().height(52.dp),
      shape = RoundedCornerShape(14.dp),
    ) {
      Icon(Icons.Rounded.Logout, contentDescription = null)
      Spacer(Modifier.width(8.dp))
      Text("تسجيل الخروج", fontWeight = FontWeight.SemiBold)
    }
    Spacer(Modifier.height(20.dp))
  }
  }
}


