package com.iqra.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.cos
import kotlin.math.sin

private data class TouchBurst(val id: Long, val x: Float, val y: Float)

/**
 * 1.0.70: نجوم وقلوب اللمس مستثناة صراحة من إلغاء الحركة بطلب
 * أحمد. طبقة خفيفة مؤقتة عند كل ضغطة، تقرأ اللمسة في مرحلة
 * Initial ولا تستهلكها، فلا تحجب أي زرار أو سكرول، وبلا رسائل
 * طايرة وبلا اهتزاز.
 */
@Composable
fun TouchSparkleOverlay(content: @Composable () -> Unit) {
  val bursts = remember { mutableStateListOf<TouchBurst>() }
  var nextId = remember { 0L }
  Box(
    Modifier.fillMaxSize().pointerInput(Unit) {
      awaitEachGesture {
        val down = awaitFirstDown(
          requireUnconsumed = false,
          pass = PointerEventPass.Initial,
        )
        bursts.add(TouchBurst(nextId++, down.position.x, down.position.y))
        if (bursts.size > 4) bursts.removeAt(0)
      }
    }
  ) {
    content()
    bursts.forEach { burst ->
      TouchBurstView(burst) { bursts.remove(burst) }
    }
  }
}

@Composable
private fun TouchBurstView(burst: TouchBurst, onDone: () -> Unit) {
  val progress = remember(burst.id) { Animatable(0f) }
  LaunchedEffect(burst.id) {
    progress.animateTo(1f, tween(650))
    onDone()
  }
  val star = rememberVectorPainter(Icons.Rounded.Star)
  val heart = rememberVectorPainter(Icons.Rounded.Favorite)
  val colors = listOf(
    Color(0xFFF5C542), Color(0xFFFF6B9D), Color(0xFF2DD4BF),
    Color(0xFF7DD3FC), Color(0xFFC084FC),
  )
  Canvas(Modifier.fillMaxSize()) {
    val t = progress.value
    val alpha = (1f - t).coerceIn(0f, 1f)
    for (i in 0 until 7) {
      val angle = (Math.PI * 2 * i / 7 + (burst.id % 5) * 0.3).toFloat()
      val dist = (34f + (i % 3) * 14f) * t * density
      val cx = burst.x + cos(angle) * dist
      val cy = burst.y + sin(angle) * dist - 18f * t * density
      val size = (13f + (i % 3) * 3f) * density * (0.5f + 0.6f * t)
      val painter = if (i % 3 == 1) heart else star
      rotate(degrees = t * (140f + i * 40f), pivot = Offset(cx, cy)) {
        translate(left = cx - size / 2, top = cy - size / 2) {
          with(painter) {
            draw(
              size = Size(size, size),
              alpha = alpha,
              colorFilter = ColorFilter.tint(
                colors[(i + burst.id.toInt()) % colors.size]
              ),
            )
          }
        }
      }
    }
    drawCircle(
      color = Color(0xFFF5C542).copy(alpha = alpha * 0.55f),
      radius = (10f + 34f * t) * density,
      center = Offset(burst.x, burst.y),
      style = Stroke(width = 2.5f * density * (1f - t) + 0.5f),
    )
  }
}
