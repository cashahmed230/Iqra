package com.iqra.app.audio

import kotlin.math.log10
import kotlin.math.sqrt

/**
 * كاشف صوت صريح وحذر (1.0.69).
 *
 * وظيفته الوحيدة توفير استدلال قلب السكوت الطويل. لا يعرف الجلسة
 * ولا ينهيها، وأي حالة غير مؤكدة ترجع للدفع. الوقفات القصيرة
 * والمد والغنة ونهايات الكلمات تعدي كاملة بفضل hangover طويل،
 * وبداية الكلام بعد سكوت طويل يسبقها pre-roll حتى لا تتاكل أول
 * كلمة ناعمة. القرار هنا على PCM الخام قبل MicGain.
 */
class VoiceActivityDetector {
  enum class Decision { PUSH, DROP_SILENCE, PUSH_PREROLL_THEN_CURRENT }

  private var noiseFloorDb = -62.0
  private var hangoverFrames = 0
  private var warmupFrames = WARMUP_FRAMES
  private var droppingSilence = false

  var speechFrames: Long = 0
    private set
  var silenceFrames: Long = 0
    private set
  var droppedSilenceFrames: Long = 0
    private set

  fun reset(resumeWarmup: Boolean = false) {
    noiseFloorDb = -62.0
    hangoverFrames = 0
    warmupFrames = if (resumeWarmup) RESUME_WARMUP_FRAMES else WARMUP_FRAMES
    droppingSilence = false
  }

  fun accept(shorts: ShortArray, count: Int): Decision {
    if (count <= 0) return Decision.PUSH
    val speech = runCatching { isSpeech(shorts, count) }.getOrDefault(true)
    if (warmupFrames > 0) {
      warmupFrames--
      if (speech) speechFrames++ else silenceFrames++
      if (speech) hangoverFrames = HANGOVER_FRAMES
      droppingSilence = false
      return Decision.PUSH
    }
    if (speech) {
      speechFrames++
      hangoverFrames = HANGOVER_FRAMES
      val wasDropping = droppingSilence
      droppingSilence = false
      return if (wasDropping) {
        Decision.PUSH_PREROLL_THEN_CURRENT
      } else {
        Decision.PUSH
      }
    }
    silenceFrames++
    if (hangoverFrames > 0) {
      hangoverFrames--
      droppingSilence = false
      return Decision.PUSH
    }
    droppingSilence = true
    droppedSilenceFrames++
    return Decision.DROP_SILENCE
  }

  private fun isSpeech(shorts: ShortArray, count: Int): Boolean {
    val sub = (count / SUBFRAMES).coerceAtLeast(1)
    var loudestDb = -120.0
    var speechLike = false
    var start = 0
    while (start < count) {
      val end = minOf(count, start + sub)
      var sumSq = 0.0
      var crossings = 0
      var prev = shorts[start].toInt()
      for (i in start until end) {
        val v = shorts[i].toInt()
        val x = v / 32768.0
        sumSq += x * x
        if ((prev < 0 && v >= 0) || (prev >= 0 && v < 0)) crossings++
        prev = v
      }
      val n = (end - start).coerceAtLeast(1)
      val rms = sqrt(sumSq / n)
      val db = if (rms <= 0.000001) -120.0 else 20.0 * log10(rms)
      loudestDb = maxOf(loudestDb, db)
      val zcr = crossings.toDouble() / n.toDouble()
      val enterDb = maxOf(noiseFloorDb + ENTER_ABOVE_FLOOR_DB, MIN_ENTER_DB)
      val fricativeDb = maxOf(noiseFloorDb + FRICATIVE_ABOVE_FLOOR_DB, MIN_FRICATIVE_DB)
      if (db >= enterDb || (zcr >= FRICATIVE_ZCR && db >= fricativeDb)) {
        speechLike = true
      }
      start = end
    }
    if (!speechLike) {
      // أرضية الضوضاء تتعلم من السكوت فقط وببطء، وسقفها -50dB:
      // قبل كده كانت تطلع لحد -35 فعتبة الدخول تبقى -25 وصوت
      // القراءة الواطي يتصنف سكوت ويترمي للأبد (النقطة البرتقالية
      // والمؤشر واقف مهما قرأ). دلوقتي أقصى عتبة -44dB.
      val target = loudestDb.coerceIn(MIN_FLOOR_DB, MAX_FLOOR_DB)
      noiseFloorDb += (target - noiseFloorDb) * 0.03
      noiseFloorDb = noiseFloorDb.coerceIn(MIN_FLOOR_DB, MAX_FLOOR_DB)
    }
    return speechLike
  }

  companion object {
    const val PREROLL_FRAMES = 6 // 300ms عند إطار 50ms
    const val HANGOVER_FRAMES = 24 // 1.2 ثانية بعد آخر كلام
    const val WARMUP_FRAMES = 60 // أول 3 ثواني تدفع كاملة
    const val RESUME_WARMUP_FRAMES = 20 // ثانية بعد صوت الشيخ
    private const val SUBFRAMES = 4
    private const val ENTER_ABOVE_FLOOR_DB = 6.0
    private const val FRICATIVE_ABOVE_FLOOR_DB = 4.0
    private const val MIN_ENTER_DB = -58.0
    private const val MIN_FRICATIVE_DB = -60.0
    private const val FRICATIVE_ZCR = 0.18
    private const val MIN_FLOOR_DB = -70.0
    private const val MAX_FLOOR_DB = -50.0
  }
}
