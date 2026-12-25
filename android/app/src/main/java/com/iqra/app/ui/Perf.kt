package com.iqra.app.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.iqra.app.data.DeviceProfile
import kotlinx.coroutines.delay

/**
 * طور زخرفة بسقف حسب الجهاز والعنصر (أحمد 1.0.61/1.0.69):
 * الضعيف ثابت خالص، والخلفيات البطيئة أهدى من شريط الليفل،
 * وكل الحلقات متزامنة على حدود زمنية عالمية فكتاباتها تتجمع
 * في إطارات واحدة بدل 60 كتابة موزعة على M31. غيره يهدى فورًا
 * مع إيقاف أنيميشن النظام أو توفير البطارية أو حرارة شديدة،
 * والحلقة تقف في الخلفية. القراءة ونواتها بره الموضوع تمامًا.
 */
@Composable
fun rememberDecorativePhase(
  durationMs: Long,
  maxFps: Int = 30,
  animated: Boolean = true,
  forceAnimated: Boolean = false,
): State<Float> {
  val context = LocalContext.current
  val profile = remember { DeviceProfile.current(context) }
  val phase = remember { mutableFloatStateOf(0.25f) }
  var resumed by remember { mutableStateOf(true) }
  var dynamicOn by remember {
    mutableStateOf(DeviceProfile.decorativeAnimationNow(context))
  }
  val lifecycleOwner = LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      resumed = event == Lifecycle.Event.ON_RESUME ||
        (resumed && event != Lifecycle.Event.ON_PAUSE &&
          event != Lifecycle.Event.ON_STOP)
      if (event == Lifecycle.Event.ON_RESUME) {
        dynamicOn = DeviceProfile.decorativeAnimationNow(context)
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }
  DisposableEffect(context) {
    val receiver = object : BroadcastReceiver() {
      override fun onReceive(c: Context?, intent: Intent?) {
        dynamicOn = DeviceProfile.decorativeAnimationNow(context)
      }
    }
    runCatching {
      context.registerReceiver(
        receiver,
        IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
      )
    }
    onDispose { runCatching { context.unregisterReceiver(receiver) } }
  }
  LaunchedEffect(
    durationMs, maxFps, profile.decorativeAnimation, resumed, dynamicOn,
    animated, forceAnimated,
  ) {
    // 1.0.70: كل الزخرفة ثابتة بطلب أحمد. الاستثناءات الصريحة
    // بس تتحرك حتى على الضعيف وبإيقاع خفيف: شريط تحميل الدخول
    // وفقاعاته وشريط تحميل صورة البروفايل.
    if (!animated || !resumed ||
        (!forceAnimated && (!profile.decorativeAnimation || !dynamicOn))) {
      phase.floatValue = 0.25f
      return@LaunchedEffect
    }
    val start = SystemClock.uptimeMillis() -
      (phase.floatValue * durationMs).toLong()
    val fps = if (forceAnimated) minOf(15, maxFps).coerceAtLeast(1)
      else minOf(profile.decorativeFps, maxFps).coerceAtLeast(1)
    var frameMs = (1000L / fps).coerceAtLeast(16L)
    var ticks = 0
    while (true) {
      val now = SystemClock.uptimeMillis()
      val elapsed = now - start
      phase.floatValue =
        (elapsed % durationMs).toFloat() / durationMs.toFloat()
      // محاذاة عالمية: كل عناصر الزخرفة تكتب على نفس حدود
      // الإطارات فتتجمع في رسمة واحدة بدل إطارات متفرقة.
      delay((frameMs - now % frameMs).coerceAtLeast(1L))
      // إعادة فحص الحالة المتغيرة كل ثوانٍ: حرارة متوسطة تهدي
      // الإيقاع للنصف قبل الخنق، وشديدة/توفير/إيقاف أنيميشن
      // يوقفوا الزخرفة من غير إعادة فتح.
      if (++ticks >= fps * 3) {
        ticks = 0
        if (!forceAnimated && !DeviceProfile.decorativeAnimationNow(context)) {
          dynamicOn = false
          phase.floatValue = 0.25f
          break
        }
        val baseFrameMs = (1000L / fps).coerceAtLeast(16L)
        frameMs = if (
          DeviceProfile.thermalStatus(context) >=
          PowerManager.THERMAL_STATUS_MODERATE
        ) {
          baseFrameMs * 2
        } else {
          baseFrameMs
        }
      }
    }
  }
  return phase
}
