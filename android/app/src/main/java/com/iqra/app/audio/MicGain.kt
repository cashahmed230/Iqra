package com.iqra.app.audio

import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * حساسية ميكروفون قوية للصوت الواطي (أحمد 1.0.29): المستخدم ما
 * يعليش صوته، إحنا اللي نعلي الإشارة قبل ما توصل لمحرك التلاوة.
 *
 * - مرشح تمرير عالٍ خفيف يشيل همهمة/رجة الترددات الواطية.
 * - تقدير أرضية ضوضاء متكيف: السكوت والدوشة الثابتة ما يتضخموش.
 * - كسب تلقائي AGC سريع الهجوم وبطيء التحرير لحد 20 ضعف،
 *   يوصل الصوت الواطي لمستوى ثابت يلقطه المحرك.
 * - قص ناعم tanh يمنع التشويه لو الصوت علي فجأة.
 * البوابة الصارمة كما هي: التضخيم لا يعدي كلمة غلط.
 */
class MicGain {
  private var hpPrevIn = 0f
  private var hpPrevOut = 0f
  private var noiseFloor = 0.002f
  private var gain = 1f

  fun reset() {
    hpPrevIn = 0f
    hpPrevOut = 0f
    noiseFloor = 0.002f
    gain = 1f
  }

  /**
   * يعالج إطار PCM16 ويرجع عينات float في [-1,1] جاهزة للمحرك.
   * holdGain يجمد الكسب أثناء سكوت محذوف بالـVAD حتى لا تبدأ أول
   * كلمة واطية بعد وقفة طويلة من كسب 1؛ المرشح يفضل شغال.
   */
  fun process(
    shorts: ShortArray,
    count: Int,
    holdGain: Boolean = false,
    speechHint: Boolean = false,
  ): FloatArray {
    val out = FloatArray(count)
    if (count <= 0) return out
    var sumSq = 0.0
    for (i in 0 until count) {
      val x = shorts[i] / 32768f
      // تمرير عالٍ ~90Hz عند 16kHz
      val y = 0.965f * (hpPrevOut + x - hpPrevIn)
      hpPrevIn = x
      hpPrevOut = y
      out[i] = y
      sumSq += (y * y).toDouble()
    }
    val rms = sqrt(sumSq / count).toFloat()
    // أرضية الضوضاء تتبع الإطارات الهادية بس، وببطء
    if (rms < noiseFloor) {
      noiseFloor = (noiseFloor * 0.97f + rms * 0.03f).coerceIn(0.0004f, 0.015f)
    }
    val speechThreshold = maxOf(noiseFloor * 1.6f, 0.0008f)
    // VAD قرر إن الإطار كلام ويدفع للمحرك: الصوت الواطي جدًا
    // يتضخم حتى لو تحت عتبة MicGain القديمة، والدوشة المحذوفة
    // لا تتضخم لأن speechHint عندها false.
    val targetGain = if (rms > speechThreshold ||
      (speechHint && rms > 0.0008f)) {
      (TARGET_RMS / rms).coerceIn(0.3f, MAX_GAIN)
    } else {
      // سكوت/دوشة: ما نضخمش، ونرجع بالكسب بهدوء
      1f
    }
    // هجوم سريع عشان أول الكلمة الواطية ما تضيعش، تحرير أبطأ.
    // أثناء سكوت VAD المحذوف الكسب يتجمد بدل الهبوط لـ1.
    if (!holdGain) {
      val coeff = if (targetGain > gain) 0.55f else 0.08f
      gain += (targetGain - gain) * coeff
    }
    val g = gain
    for (i in 0 until count) {
      out[i] = tanh(out[i] * g * 1.15f).coerceIn(-1f, 1f)
    }
    return out
  }

  companion object {
    private const val TARGET_RMS = 0.14f
    private const val MAX_GAIN = 20f

    /** محاكاة سريعة للاختبار: RMS بعد المعالجة لإشارة جيبية واطية. */
    fun simulatedRms(amplitude: Float, frames: Int = 40): Float {
      val mg = MicGain()
      var last = 0f
      for (f in 0 until frames) {
        val s = ShortArray(800) { i ->
          val t = (f * 800 + i) / 16000.0
          (amplitude * 32767 * kotlin.math.sin(2 * Math.PI * 180 * t)).toInt()
            .toShort()
        }
        val out = mg.process(s, s.size, speechHint = true)
        var sum = 0.0
        for (v in out) sum += (v * v).toDouble()
        last = sqrt(sum / out.size).toFloat()
      }
      return last
    }
  }
}
