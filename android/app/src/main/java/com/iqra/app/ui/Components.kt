package com.iqra.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Canvas as GraphicsCanvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqra.app.data.DeviceProfile
import com.iqra.app.data.fmt
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** خلفية مزخرفة حسب شكل الصفحة المختار */
@Composable
fun PageBackground(style: PageStyle, dark: Boolean, content: @Composable () -> Unit) {
  val colors = if (dark) style.darkBg else style.lightBg
  val context = LocalContext.current
  val profile = remember { DeviceProfile.current(context) }
  Box(
    Modifier.fillMaxSize().background(Brush.verticalGradient(colors))
  ) {
    // زخرفة الخلفية بتتسجل مرة واحدة في Picture وتتعاد رسمتها
    // كصورة جاهزة (1.0.62)، بدل مئات المسارات بتتبني وتترسم كل
    // إطار على معالج رسم ضعيف زي M31. الشكل نفسه بالحرف،
    // والكاش بيتبني من جديد بس لو المقاس أو الشكل اتغير.
    Box(Modifier.fillMaxSize().drawWithCache {
      val ink = (if (dark) Color.White else style.accent).copy(alpha = if (dark) 0.05f else 0.07f)
      val step = 92f / profile.patternDensity
      val picture = android.graphics.Picture()
      val recordingCanvas = picture.beginRecording(
        size.width.toInt().coerceAtLeast(1),
        size.height.toInt().coerceAtLeast(1),
      )
      CanvasDrawScope().draw(
        this, layoutDirection, GraphicsCanvas(recordingCanvas), size,
      ) {
      when (style.pattern) {
        0 -> { // نجوم ثمانية
          var y = step / 2
          while (y < size.height + step) {
            var x = step / 2
            while (x < size.width + step) {
              val p = Path()
              for (i in 0 until 16) {
                val r = if (i % 2 == 0) 20f else 9f
                val a = i * PI / 8
                val px = x + (r * cos(a)).toFloat()
                val py = y + (r * sin(a)).toFloat()
                if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
              }
              p.close()
              drawPath(p, ink, style = Stroke(1.6f))
              x += step
            }
            y += step
          }
        }
        1 -> { // أقواس
          var y = 0f
          while (y < size.height + step) {
            var x = 0f
            while (x < size.width + step) {
              drawArc(ink, 180f, 180f, false, Offset(x, y), androidx.compose.ui.geometry.Size(step, step), style = Stroke(1.6f))
              x += step
            }
            y += step / 2
          }
        }
        2 -> { // معينات
          var row = 0
          var y = step / 2
          while (y < size.height + step) {
            var x = if (row % 2 == 0) step / 2 else step
            while (x < size.width + step) {
              val p = Path().apply {
                moveTo(x, y - 18f); lineTo(x + 13f, y); lineTo(x, y + 18f); lineTo(x - 13f, y); close()
              }
              drawPath(p, ink, style = Stroke(1.6f))
              x += step
            }
            y += step / 1.4f; row++
          }
        }
        3 -> { // نقاط ونجوم صغيرة
          var y = 30f / profile.patternDensity
          while (y < size.height) {
            var x = 30f / profile.patternDensity
            while (x < size.width) {
              drawCircle(ink, 2.4f, Offset(x, y))
              x += 54f / profile.patternDensity
            }
            y += 54f / profile.patternDensity
          }
        }
        4 -> { // موجات
          var y = 40f / profile.patternDensity
          while (y < size.height) {
            val p = Path()
            var x = 0f
            p.moveTo(0f, y)
            while (x < size.width) {
              p.quadraticBezierTo(x + 30f, y - 22f, x + 60f, y)
              p.quadraticBezierTo(x + 90f, y + 22f, x + 120f, y)
              x += 120f
            }
            drawPath(p, ink, style = Stroke(1.6f))
            y += 72f / profile.patternDensity
          }
        }
        5 -> { // شبكة
          var x = 0f
          while (x < size.width) { drawLine(ink, Offset(x, 0f), Offset(x, size.height), 1.2f); x += 46f / profile.patternDensity }
          var y = 0f
          while (y < size.height) { drawLine(ink, Offset(0f, y), Offset(size.width, y), 1.2f); y += 46f / profile.patternDensity }
        }
        7 -> { // زهور: خمس بتلات حول مركز
          var row = 0
          var y = step / 2
          while (y < size.height + step) {
            var x = if (row % 2 == 0) step / 2 else step
            while (x < size.width + step) {
              for (i in 0 until 5) {
                val a = i * 2 * PI / 5 - PI / 2
                drawCircle(ink, 9f, Offset(x + (11 * cos(a)).toFloat(), y + (11 * sin(a)).toFloat()), style = Stroke(1.6f))
              }
              drawCircle(ink, 3.2f, Offset(x, y))
              x += step
            }
            y += step / 1.25f; row++
          }
        }
        8 -> { // أوراق نعناع: قوسان متقابلان وعرق وسطي
          var row = 0
          var y = step / 2
          while (y < size.height + step) {
            var x = if (row % 2 == 0) step / 2 else step
            while (x < size.width + step) {
              val leaf = Path().apply {
                moveTo(x - 16f, y + 14f)
                quadraticBezierTo(x - 14f, y - 14f, x + 16f, y - 14f)
                quadraticBezierTo(x + 14f, y + 14f, x - 16f, y + 14f)
                close()
              }
              drawPath(leaf, ink, style = Stroke(1.6f))
              drawLine(ink, Offset(x - 13f, y + 11f), Offset(x + 13f, y - 11f), 1.3f)
              x += step
            }
            y += step / 1.25f; row++
          }
        }
        else -> { // ورقي بسيط: إطار داخلي
          drawRect(ink, Offset(14f, 14f), androidx.compose.ui.geometry.Size(size.width - 28f, size.height - 28f), style = Stroke(2f))
        }
      }
      }
      picture.endRecording()
      onDrawBehind {
        drawIntoCanvas { it.nativeCanvas.drawPicture(picture) }
      }
    })
    content()
  }
}

/** عداد جواهر بعدّ تصاعدي ونبضة عند الزيادة */
/** جوهرة مرسومة بأوجه وتدرجات ولمعة — رسم أصلي بلا أصول خارجية */
@Composable
fun GemIcon(modifier: Modifier = Modifier) {
  Canvas(modifier) {
    val w = size.width; val h = size.height
    fun pt(x: Float, y: Float) = Offset(w * x, h * y)
    fun facet(points: List<Offset>, color: Color) {
      val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        points.drop(1).forEach { lineTo(it.x, it.y) }
        close()
      }
      drawPath(path, color)
    }
    // جسم الجوهرة: تاج علوي وطرف سفلي
    facet(listOf(pt(.18f,.08f), pt(.82f,.08f), pt(1f,.38f), pt(0f,.38f)),
      Color(0xFF67E8F9))
    facet(listOf(pt(.18f,.08f), pt(.38f,.38f), pt(0f,.38f)), Color(0xFF22D3EE))
    facet(listOf(pt(.82f,.08f), pt(1f,.38f), pt(.62f,.38f)), Color(0xFF0891B2))
    facet(listOf(pt(.38f,.38f), pt(.62f,.38f), pt(.5f,.98f)), Color(0xFF06B6D4))
    facet(listOf(pt(0f,.38f), pt(.38f,.38f), pt(.5f,.98f)), Color(0xFF0E7490))
    facet(listOf(pt(1f,.38f), pt(.62f,.38f), pt(.5f,.98f)), Color(0xFF155E75))
    facet(listOf(pt(.30f,.08f), pt(.70f,.08f), pt(.62f,.38f), pt(.38f,.38f)),
      Color(0xFFCFFAFE))
    // لمعة
    drawCircle(Color.White.copy(alpha = .95f), radius = w * .07f, center = pt(.30f, .20f))
    drawLine(Color.White.copy(alpha = .8f), pt(.16f, .30f), pt(.42f, .12f), strokeWidth = w * .045f)
    val outline = Path().apply {
      moveTo(w * .18f, h * .08f); lineTo(w * .82f, h * .08f)
      lineTo(w, h * .38f); lineTo(w * .5f, h * .98f); lineTo(0f, h * .38f); close()
    }
    drawPath(outline, Color(0xFF164E63).copy(alpha = .55f), style = Stroke(width = w * .04f))
  }
}

/** حجم خط يصغر تلقائيًا كل ما الرقم يكبر (مليون/عشرة مليون)
 *  عشان الرقم ما يطلعش على مساحته ولا يدخل في اللي جنبه. */
fun autoNumberSp(text: String, base: Float, min: Float = 8f, shift: Int = 0): Float {
  // كلمة الوحدة (جوهرة/جنيه) ما تزودش طول الرقم في الحساب
  val numericLen = text.count { it.isDigit() || it == ',' || it == '.' }
  val len = (if (numericLen > 0) numericLen else text.length) + shift
  val factor = when {
    len <= 6 -> 1f
    len == 7 -> 0.88f
    len == 8 -> 0.78f
    len == 9 -> 0.68f
    len == 10 -> 0.60f
    len == 11 -> 0.53f
    len == 12 -> 0.47f
    len == 13 -> 0.42f
    len == 14 -> 0.38f
    len == 15 -> 0.35f
    len == 16 -> 0.32f
    else -> 0.28f
  }
  return (base * factor).coerceAtLeast(min)
}

@Composable
fun GemCounter(gems: Long, modifier: Modifier = Modifier) {
  // 1.0.70: العدد يظهر فورًا ثابتًا، بلا عدّ تصاعدي ولا نبضة.
  Row(
    modifier.clip(RoundedCornerShape(50))
      .background(Brush.verticalGradient(listOf(Color(0xFF12A58C), Color(0xFF065F56))))
      .padding(horizontal = 12.dp, vertical = 5.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    GemIcon(Modifier.size(24.dp))
    Spacer(Modifier.width(6.dp))
    Text(fmt(gems), fontWeight = FontWeight.ExtraBold,
      fontSize = autoNumberSp(fmt(gems), 16f, min = 6f).sp, color = Color.White,
      maxLines = 1, softWrap = false)
  }
}

/**
 * خانة الليفل استامبة واحدة لازقة وثابتة في 1.0.70 بلا فقاعات:
 * LV أقصى الشمال، جنبها رقم الليفل والنجمة، ورقم المتبقي على اليمين،
 * والنصوص واضحة فوق الموجة الثابتة بظل. الليفل من الخادم لو موجود (طبيعي +
 * تعديل أدمن يدوي منفصل عن الجواهر).
 */
@Composable
fun LevelBadge(
    totalGems: Long, levelGems: Long = 10_000,
    modifier: Modifier = Modifier, serverLevel: Long? = null,
    widthDp: Int = 152, heightDp: Int = 27, fillWidth: Boolean = false,
) {
    val per = if (levelGems > 0) levelGems else 10_000
    val level = serverLevel ?: (totalGems / per)
    val progress = (totalGems % per).toFloat() / per.toFloat()
    // 1.0.70: تقدم الليفل فوري ثابت، بلا نبضة ولا شماريخ ولا
    // فقاعات نهائيًا بطلب أحمد.
    val animatedProgress = progress
    val remaining = per - (totalGems % per)
    val levelContext = LocalContext.current
    val levelProfile = remember { DeviceProfile.current(levelContext) }
    // موجة ثابتة بنفس الشكل، بخطوات أقل على المتوسط وضعيف الرسم
    // ومنه M31؛ بلا طور متحرك وبلا فقاعات.
    val waveSteps = when {
      levelProfile.weakGpuSoc -> 18
      levelProfile.tier == com.iqra.app.data.PerfTier.MEDIUM -> 24
      else -> 36
    }
    val shadow = androidx.compose.ui.text.TextStyle(
        shadow = androidx.compose.ui.graphics.Shadow(
            Color.Black.copy(alpha = 0.65f), Offset(0f, 1f), 2.5f,
        ),
    )
    Box(modifier) {
      CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
      val scale = heightDp / 27f
      Box(
          (if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(widthDp.dp))
              .height(heightDp.dp)
              .clip(RoundedCornerShape(50))
              .border(1.2.dp, Color(0xFFFDE68A).copy(alpha = 0.85f), RoundedCornerShape(50)),
      ) {
        // خلفية الاستامبة ثابتة: تدرج برتقاني وموجة ثابتة على
        // الكبسولة كلها، والجزء المنجز أفتح، بلا فقاعات نهائيًا
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            val radius = androidx.compose.ui.geometry.CornerRadius(h / 2f, h / 2f)
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    listOf(Color(0xFFC2410C), Color(0xFFEA580C), Color(0xFF9A3412)),
                ), cornerRadius = radius,
            )
            val fillW = w * animatedProgress.coerceIn(0f, 1f)
            if (fillW > 0f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color(0xFFF97316), Color(0xFFF59E0B), Color(0xFFFDE68A)),
                    ),
                    topLeft = Offset(0f, 0f),
                    size = androidx.compose.ui.geometry.Size(fillW, h),
                    cornerRadius = radius,
                )
            }
            val wavePath = Path()
            val steps = waveSteps
            for (i in 0..steps) {
                val x = w * i / steps
                val y = h * 0.30f +
                    sin((i.toFloat() / steps * 2.6f + 0.25f) * 2f * PI.toFloat()) * h * 0.13f
                if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
            }
            drawPath(wavePath, Color.White.copy(alpha = 0.40f),
                style = Stroke(width = h * 0.10f))
        }
        Row(
            Modifier.fillMaxSize().padding(start = 10.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("LV", fontWeight = FontWeight.ExtraBold, fontSize = (11 * scale).sp,
                color = Color.White, style = shadow)
            Spacer(Modifier.width((3 * scale).dp))
            Text(fmt(level), fontWeight = FontWeight.ExtraBold,
                fontSize = (autoNumberSp(fmt(level), 15f, 8f, shift = 2) * scale).sp,
                color = Color.White, style = shadow, maxLines = 1, softWrap = false)
            Spacer(Modifier.width((3 * scale).dp))
            // نجمة فخمة في ميدالية ذهبية صغيرة تليق بالبروفايل
            Box(
                Modifier.size((20 * scale).dp).clip(CircleShape)
                    .background(Brush.radialGradient(
                        listOf(Color(0xFFFFF7CC), Color(0xFFF59E0B), Color(0xFFB45309))))
                    .border(1.dp, Color.White.copy(alpha = 0.75f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Star, contentDescription = "الليفل",
                    tint = Color(0xFFFFD600),
                    modifier = Modifier.size((15 * scale).dp))
            }
            Spacer(Modifier.weight(1f))
            Text(fmt(remaining), fontWeight = FontWeight.ExtraBold,
                fontSize = (autoNumberSp(fmt(remaining), 10f, 7f) * scale).sp,
                color = Color.White, style = shadow, maxLines = 1, softWrap = false)
        }
      }
      }
    }
}

/** فرقعة شماريخ احتفالية عند صعود ليفل — جسيمات فقط، بلا كلام وبلا اهتزاز */
@Composable
fun LevelUpBurst(trigger: Int) {
    // 1.0.70: اتوقفت الحركة بطلب أحمد؛ الشكل والجواهر ثابتة.
}


/** كارت زجاجي Glassmorphism: سطح شفاف بلمعة وحد ذهبي رفيع، روحه على باقي الشاشات */
@Composable
fun GlassCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
  val shape = RoundedCornerShape(22.dp)
  Box(
    modifier.clip(shape)
      .background(
        Brush.linearGradient(
          listOf(
            MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
            MaterialTheme.colorScheme.surface.copy(alpha = 0.45f),
          )
        )
      )
      .border(1.dp, Color(0xFFC9A227).copy(alpha = 0.45f), shape)
  ) { content() }
}

/**
 * اسم الشخص في الترتيبين: لحد ١٠ حروف بس والباقي نقاط،
 * عشان متابعة والجواهر/التفاح ما يغطوش الاسم ولا يزحموه.
 * العدّ بالحرف الظاهر (grapheme) مش بوحدة UTF-16، فالحرف
 * المركّب أو الإيموجي يتحسب حرفًا واحدًا وما يتقطعش نصه.
 */
fun leaderboardName(name: String, isMe: Boolean = false): String {
  val clean = name.trim()
  val iterator = java.text.BreakIterator.getCharacterInstance()
  iterator.setText(clean)
  var count = 0
  var end = clean.length
  var truncated = false
  var next = iterator.next()
  while (next != java.text.BreakIterator.DONE) {
    count++
    if (count == 10) {
      end = next
      truncated = next < clean.length
      break
    }
    next = iterator.next()
  }
  val shown = if (truncated) clean.substring(0, end).trimEnd() + "..." else clean
  return if (isMe) "$shown (أنت)" else shown
}

/** شارة «ترتيبك = الرقم» الذهبية جنب الوقت المتبقي في الترتيبين. */
@Composable
fun MyRankPill(rank: Long) {
  val label = if (rank > 0) "ترتيبك = ${fmt(rank)}" else "ترتيبك = —"
  Box(
    Modifier.clip(RoundedCornerShape(50))
      .background(
        Brush.horizontalGradient(
          listOf(Color(0xFFF6D365), Color(0xFFC9A227), Color(0xFF8A6D1F)),
        ),
      )
      .border(1.dp, Color(0xFFFFE9A8).copy(alpha = 0.8f), RoundedCornerShape(50))
      .padding(horizontal = 12.dp, vertical = 5.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      label,
      // خط أسود على نفس الخلفية الذهبية بطلب أحمد، أوضح من الأبيض.
      color = Color.Black,
      fontWeight = FontWeight.ExtraBold,
      fontSize = if (label.length <= 14) 14.sp else 12.sp,
      maxLines = 1,
      softWrap = false,
    )
  }
}

/** صف الوقت المتبقي وترتيبك على الشمال في نفس الصف. */
@Composable
fun CountdownRankRow(countdown: String, rank: Long) {
  Row(
    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(
      countdown,
      Modifier.weight(1f),
      fontWeight = FontWeight.ExtraBold, fontSize = 14.sp,
      color = MaterialTheme.colorScheme.primary,
      maxLines = 1,
    )
    Spacer(Modifier.width(8.dp))
    MyRankPill(rank)
  }
}

@Composable
fun SectionTitle(text: String) {
  Text(text, style = MaterialTheme.typography.titleLarge,
    modifier = Modifier.padding(vertical = 8.dp))
}

@Composable
fun EmptyNote(text: String) {
  Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
  }
}

@Composable
fun AvatarCircle(name: String, size: Int = 44) {
  Box(
    Modifier.size(size.dp).clip(CircleShape)
      .background(Brush.linearGradient(listOf(Color(0xFF0FA38A), Color(0xFFC9A227)))),
    contentAlignment = Alignment.Center,
  ) {
    Text(name.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold,
      fontSize = (size / 2.4).sp)
  }
}

/**
 * صورة بروفايل داخل إطار ترتيب حقيقي (صورة بمركز شفاف من drawable):
 * الأول ذهبي بأجنحة فخمة، الثاني فضي، الثالث برونزي، وكل عشرة بعدها
 * إطار مختلف (٤-١٠ فيروزي، ١١-٢٠ بنفسجي، ٢١-٣٠ أزرق، ٣١-٤٠ وردي،
 * ٤١-٥٠ برتقالي). خارج أعلى ٥٠ صورة دائرية نظيفة بلا إطار وبلا
 * مساحة فارغة حولها.
 *
 * هندسة الأصول الموحدة: الصورة 512×427، فتحة الصورة في المنتصف
 * تمامًا وقطرها 213px (٤١٫٦٪ من العرض، ٥٠٪ من الارتفاع). لذلك
 * الحاوية بنسبة 512:427، والصورة دائرة قطرها [size] في المنتصف
 * (أكبر من الفتحة بشعرة حتى لا يظهر فراغ عند الحافة)، والإطار
 * فوقها يملأ الحاوية كلها فلا تُقص الأجنحة أبدًا. تبديل الأصول
 * بنفس الهندسة لا يحتاج أي تعديل هنا.
 */
@Composable
fun FramedAvatar(name: String, imageUrl: String? = null, rank: Long = 0, size: Int = 44) {
  val frameRes = when {
    rank == 1L -> com.iqra.app.R.drawable.frame_gold
    rank == 2L -> com.iqra.app.R.drawable.frame_silver
    rank == 3L -> com.iqra.app.R.drawable.frame_bronze
    rank in 4..10 -> com.iqra.app.R.drawable.frame_teal
    rank in 11..20 -> com.iqra.app.R.drawable.frame_purple
    rank in 21..30 -> com.iqra.app.R.drawable.frame_blue
    rank in 31..40 -> com.iqra.app.R.drawable.frame_pink
    rank in 41..50 -> com.iqra.app.R.drawable.frame_orange
    else -> 0
  }
  val url = imageUrl?.takeIf { it.isNotBlank() }?.let {
    if (it.startsWith("/")) com.iqra.app.data.Api.BASE + it else it
  }
  // الصورة الشخصية أو حرف الاسم، دائرة في المنتصف تحت الإطار
  @Composable
  fun Face(diameter: Float, ring: Boolean = false) {
    Box(
      Modifier.size(diameter.dp).clip(CircleShape)
        .background(Brush.linearGradient(listOf(Color(0xFF0FA38A), Color(0xFFC9A227))))
        .then(
          if (ring) Modifier.border(
            2.dp, Color(0xFFC9A227).copy(alpha = 0.55f), CircleShape)
          else Modifier
        ),
      contentAlignment = Alignment.Center,
    ) {
      if (url != null) {
        NetImage(url, Modifier.fillMaxSize().clip(CircleShape), fallbackText = name.take(1).uppercase())
      } else {
        Text(name.take(1).uppercase(), color = Color.White,
          fontWeight = FontWeight.Bold, fontSize = (diameter / 2.4f).sp)
      }
    }
  }
  if (frameRes == 0) {
    Face(size.toFloat(), ring = true)
  } else {
    // قطر الفتحة 213 من عرض 512: عرض الحاوية = size × 512/213
    val frameWidth = size * 512f / 213f
    val frameHeight = frameWidth * 427f / 512f
    // على الشاشات الضيقة تصغر الحاوية كلها بنفس النسبة، فلا يتشوه
    // الإطار ولا تنزاح الفتحة عن الصورة
    BoxWithConstraints {
      val scale = if (maxWidth.value.isFinite() && maxWidth.value > 0f)
        minOf(1f, maxWidth.value / frameWidth) else 1f
      Box(
        Modifier.size((frameWidth * scale).dp, (frameHeight * scale).dp),
        contentAlignment = Alignment.Center,
      ) {
        Face(size * 1.04f * scale)
        androidx.compose.foundation.Image(
          painter = androidx.compose.ui.res.painterResource(frameRes),
          contentDescription = null,
          contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
          modifier = Modifier.fillMaxSize(),
        )
      }
    }
  }
}

/** جواهر تطير من الآية لعداد الجواهر فوق على اليمين */
@Composable
fun FlyingGems(trigger: Int, modifier: Modifier = Modifier) {
    // 1.0.70: الجواهر الطايرة مستثناة صراحة من إلغاء الحركة بطلب
    // أحمد؛ باقي الحركة ثابتة ما عدا شريط تحميل الدخول وفقاعاته
    // وشريط تحميل صورة البروفايل ونجوم/قلوب اللمس.
    if (trigger == 0) return
    val progress = remember(trigger) { Animatable(0f) }
    LaunchedEffect(trigger) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(1250))
    }
    val p = progress.value
    if (p >= 1f) return
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        // سبب الطيران للشمال عند أحمد: Modifier.offset بنسخة اللامدا
        // يستخدم placeRelative، فينعكس اتجاه X في RTL والموجب يروح
        // شمال الشاشة فعليًا. الحل absoluteOffset الفيزيائي: الموجب
        // يمين الشاشة دائمًا. النهاية عند عدّاد الجواهر أعلى اليمين
        // (نحو 64dp من الحافة اليمنى و60dp من الأعلى).
        val density = androidx.compose.ui.platform.LocalDensity.current
        val endX = w / 2f - with(density) { 64.dp.toPx() }
        val endY = -h / 2f + with(density) { 60.dp.toPx() }
        (0 until 9).forEach { i ->
            val delayFrac = i * 0.045f
            val local = ((p - delayFrac) / (1f - delayFrac)).coerceIn(0f, 1f)
            if (local <= 0f) return@forEach
            val startX = (i - 4f) * 34f
            val startY = h * 0.10f + (i % 3) * 22f
            // منحنى تربيعي: يطلع لفوق وبعدين يروح للعداد
            val ctrlX = startX * 0.4f + w * 0.18f
            val ctrlY = -h * 0.28f
            val q = 1f - local
            val x = q * q * startX + 2f * q * local * ctrlX + local * local * endX
            val y = q * q * startY + 2f * q * local * ctrlY + local * local * endY
            val alpha = if (local < 0.82f) 1f else 1f - (local - 0.82f) / 0.18f
            GemIcon(
                Modifier.align(Alignment.Center)
                    .absoluteOffset { IntOffset(x.toInt(), y.toInt()) }
                    .alpha(alpha)
                    .scale(1.15f - local * 0.45f)
                    .size((30 - i % 3 * 5).dp),
            )
        }
    }
}


/** زرار ثلاثي الأبعاد بتأثير ضغط حقيقي */
@Composable
fun Press3DButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    topColor: Color = Color(0xFF0FA38A),
    bottomColor: Color = Color(0xFF065F56),
    contentColor: Color = Color.White,
    height: androidx.compose.ui.unit.Dp = 62.dp,
) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    // 1.0.70: وش الزرار ثابت، بلا حركة ضغط.
    val offsetY = 0.dp
    Box(modifier.height(height + 6.dp)) {
        Box(
            Modifier.fillMaxWidth().height(height)
                .align(Alignment.BottomCenter)
                .clip(RoundedCornerShape(18.dp))
                .background(bottomColor)
        )
        Box(
            Modifier.fillMaxWidth().height(height)
                .align(Alignment.TopCenter)
                .offset(y = offsetY)
                .clip(RoundedCornerShape(18.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            androidx.compose.ui.graphics.lerp(topColor, Color.White, 0.22f),
                            topColor,
                        )
                    )
                )
                .clickable(interactionSource = interaction, indication = null) { onClick() },
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = contentColor,
                        modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(text, color = contentColor, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// كاش صور في الذاكرة بحجم DeviceProfile فعليًا (1.0.61): الضعيف
// ما ياخدش 24MB ثابتة من هيب صغير، وصف الترتيب ما يفكش الصورة
// بالحجم الكامل من القرص كل مرة يظهر.
@Volatile private var netImageMemoryCache:
  android.util.LruCache<String, android.graphics.Bitmap>? = null

private fun netImageCache(context: android.content.Context):
  android.util.LruCache<String, android.graphics.Bitmap> =
  netImageMemoryCache ?: synchronized(NetImageCacheLock) {
    netImageMemoryCache ?: object :
      android.util.LruCache<String, android.graphics.Bitmap>(
        (DeviceProfile.current(context).imageCacheBytes / 1024)
          .toInt().coerceAtLeast(1024),
      ) {
      override fun sizeOf(
        key: String,
        value: android.graphics.Bitmap,
      ): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }.also { netImageMemoryCache = it }
  }

private object NetImageCacheLock

/** مسح صورة واحدة من الذاكرة والقرص، زي صورة مستخدم اتحذف. */
fun evictNetImage(context: android.content.Context, url: String) {
  if (url.isBlank()) return
  runCatching { netImageMemoryCache?.remove(url) }
  runCatching {
    val fileName = java.security.MessageDigest.getInstance("SHA-256")
      .digest(url.toByteArray(Charsets.UTF_8))
      .joinToString("") { "%02x".format(it) } + ".img"
    java.io.File(java.io.File(context.cacheDir, "images"), fileName).delete()
  }
}

/** تفريغ كاش الصور عند ضغط الذاكرة؛ الصور ترجع من القرص/النت */
fun trimNetImageCache(level: Int) {
  val cache = netImageMemoryCache ?: return
  // ضغط المقدمة RUNNING_LOW/CRITICAL أهم وقت الجلسة (1.0.62)،
  // مش مستويات الخلفية بس
  if (
    level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE ||
    level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
  ) {
    cache.evictAll()
  } else if (
    level >= android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
    level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
  ) {
    cache.trimToSize(cache.maxSize() / 2)
  }
}

/** صورة من النت مع كاش على الجهاز (من غير مكتبات تقيلة) */
@Composable
fun NetImage(url: String, modifier: Modifier = Modifier, fallbackText: String = "") {
  val context = LocalContext.current
  var bitmap by androidx.compose.runtime.remember(url) {
    androidx.compose.runtime.mutableStateOf(
      netImageCache(context).get(url)?.asImageBitmap())
  }
  androidx.compose.runtime.LaunchedEffect(url) {
    if (bitmap != null) return@LaunchedEffect
    bitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
      runCatching {
        val dir = java.io.File(context.cacheDir, "images").apply { mkdirs() }
        val fileName = java.security.MessageDigest.getInstance("SHA-256")
          .digest(url.toByteArray(Charsets.UTF_8))
          .joinToString("") { "%02x".format(it) } + ".img"
        val file = java.io.File(dir, fileName)
        fun download(): Boolean {
          // HTTPS بس، وفحص Host مطابق تمامًا مش بادئة نصية:
          // نطاق شرير يبدأ بنفس نص خادمنا ما ياخدش هيدرزنا.
          val uri = runCatching { java.net.URI(url) }.getOrNull()
            ?: return false
          if (!uri.scheme.equals("https", ignoreCase = true) ||
            uri.host.isNullOrBlank()) return false
          val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
          conn.connectTimeout = 15_000
          conn.readTimeout = 20_000
          conn.instanceFollowRedirects = false
          // هيدرز التطبيق لروابط خادمنا بس (صورة البروفايل المرفوعة
          // كانت بتترفض 426/403 من غيرها فما ظهرتش أبدًا 1.0.47)،
          // ومفيش بصمة ولا توكن كابتشا يتسرب لخادم خارجي
          val baseHost = runCatching {
            java.net.URI(com.iqra.app.data.Api.BASE).host
          }.getOrNull()
          if (baseHost != null &&
            uri.host.equals(baseHost, ignoreCase = true)) {
            conn.setRequestProperty("X-App-Version",
              com.iqra.app.data.Api.appVersion)
            conn.setRequestProperty("X-App-Cert-Sha256",
              com.iqra.app.Integrity.certSha256())
            com.iqra.app.RecaptchaPool.cachedHourlyToken()
              ?.let { conn.setRequestProperty("X-Recaptcha-Token", it) }
          }
          if (conn.responseCode !in 200..299) { conn.disconnect(); return false }
          // كتابة ذرية: إغلاق مفاجئ أثناء التنزيل لا يسيب صورة نصف
          // محملة في الكاش تظهر مكسورة/فاضية في كل دخول بعد كده
          val tmp = java.io.File(dir, file.name + ".part")
          // حد حجم عملي أثناء البث: رابط صورة ضخم ما يملاش
          // القرص ولا يضغط الذاكرة، والجزئي يتمسح عند التجاوز.
          val maxBytes = 8L * 1024 * 1024
          if (conn.contentLengthLong > maxBytes) {
            conn.disconnect(); return false
          }
          var total = 0L
          var tooBig = false
          conn.inputStream.use { input ->
            tmp.outputStream().use { output ->
              val buf = ByteArray(16 * 1024)
              while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                if (total > maxBytes) { tooBig = true; break }
                output.write(buf, 0, read)
              }
            }
          }
          if (tooBig || tmp.length() == 0L) { tmp.delete(); return false }
          if (file.exists()) file.delete()
          return tmp.renameTo(file) || runCatching {
            tmp.copyTo(file, overwrite = true); tmp.delete(); true
          }.getOrDefault(false)
        }
        if (file.exists() && file.length() > 8L * 1024 * 1024) {
          file.delete()
        }
        if (!file.exists() || file.length() == 0L) {
          if (!download()) return@runCatching null
        }
        // فك بمقاس حسب قوة الجهاز بدل الحجم الكامل: صورة بروفايل
        // كبيرة ما تاكلش رام جهاز ضعيف وهي بتتعرض صغيرة
        val maxDecodePx = when (DeviceProfile.current(context).tier) {
          com.iqra.app.data.PerfTier.LOW -> 384
          com.iqra.app.data.PerfTier.MEDIUM -> 512
          com.iqra.app.data.PerfTier.HIGH -> 768
        }
        fun decodeSampled(): android.graphics.Bitmap? {
          val bounds = android.graphics.BitmapFactory.Options()
            .apply { inJustDecodeBounds = true }
          android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
          var sample = 1
          while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDecodePx) {
            sample *= 2
          }
          return android.graphics.BitmapFactory.decodeFile(
            file.absolutePath,
            android.graphics.BitmapFactory.Options()
              .apply { inSampleSize = sample },
          )
        }
        var bmp = decodeSampled()
        if (bmp == null) {
          // كاش تالف: امسح واجلب من جديد مرة واحدة بدل صورة فاضية للأبد
          runCatching { file.delete() }
          if (download()) bmp = decodeSampled()
        }
        bmp?.also { netImageCache(context).put(url, it) }?.asImageBitmap()
      }.getOrNull()
    }
  }
  val bmp = bitmap
  if (bmp != null) {
    androidx.compose.foundation.Image(
      bitmap = bmp,
      contentDescription = null,
      contentScale = androidx.compose.ui.layout.ContentScale.Crop,
      modifier = modifier,
    )
  } else {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant),
      contentAlignment = Alignment.Center) {
      if (fallbackText.isNotBlank()) Text(fallbackText, color = Color.White,
        fontWeight = FontWeight.Bold, fontSize = 20.sp)
      else Icon(Icons.Rounded.Image, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
    }
  }
}
