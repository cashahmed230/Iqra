package com.iqra.app.audio

/**
 * قواعد أمان محرك رقم ٤ (Gemini) قبل ما أي حدث يوصل
 * StrictReadingGate. منطق نقي بلا أندرويد عشان يتختبر لوحده.
 *
 * ليه القواعد دي صارمة؟
 * نموذج Gemini للتفريغ الصوتي ما بيديش ثقة لكل كلمة، وهو في
 * أصله نموذج توليدي ممكن يهلوس أو يكمّل المتوقع لو اتغذى
 * بالكلمات المنتظرة. عشان كده:
 * - ما بنبعتش الكلمات المتوقعة للنموذج أبدًا (لا custom
 *   vocabulary ولا system instruction ولا source text)، فهو
 *   بيسمع الصوت بس وبيفرّغ اللي سمعه.
 * - التفريغ النهائي بس (final)؛ المؤقت (interim) بيتراجع
 *   وبيتغير فما يحرّكش أي تقدم.
 * - لازم التسلسل يبدأ بالكلمة الحالية نفسها ويمشي اللي بعدها
 *   بالترتيب؛ قفز لقدام = صفر قبول.
 * - كلمتين متتاليتين على الأقل؛ كلمة واحدة لوحدها من نموذج
 *   بلا ثقة كلمة ما تعديش.
 * - صوت حقيقي كفاية من VAD المحلي، وعدد الكلمات المقبولة
 *   مربوط بمدة الصوت فعليًا، فدفعة هلوسة طويلة من ضوضاء
 *   قصيرة تتقص أو تترفض.
 * - وفوق ده كله Gemini مساعد بس: مرشحه ما يوصلش البوابة إلا
 *   لو محرك محلي (Tilawa أو المساعدين) أكّد أول كلمة من نفس
 *   التسلسل في نافذة زمنية قصيرة. Gemini لوحده ما يفتحش
 *   جواهر أبدًا؛ دوره يمدّ التقدم بعد تأكيد محلي لما المحلي
 *   يكون متأخر ورا القارئ.
 */
object GeminiTranscriptGate {

  /** توحيد عربي للمطابقة: بلا تشكيل/تطويل، وهمزات وألفات موحدة. */
  fun normalizeArabic(text: String): String {
    val out = StringBuilder()
    for (c in text.lowercase()) {
      when (c) {
        in '\u064B'..'\u065F', '\u0670', '\u0640' -> Unit
        'ٱ', 'إ', 'أ', 'آ' -> out.append('ا')
        'ؤ' -> out.append('و')
        'ئ', 'ى' -> out.append('ي')
        'ة' -> out.append('ه')
        in '\u0621'..'\u064A' -> out.append(c)
        else -> out.append(' ')
      }
    }
    return out.toString().split(Regex("\\s+"))
      .filter { it.isNotBlank() }.joinToString(" ")
  }

  /**
   * عدد الكلمات المتتالية من أول المتوقع اللي ظهرت في التفريغ
   * بالترتيب. مسموح بكلمتين زيادة قبلها (بسملة/تنبيه) وكلمتين
   * بعدها بالكتير؛ غير كده التسلسل مش هو اللي اتقال دلوقتي.
   */
  fun matchCount(text: String, expected: List<ExpectedWord>): Int {
    if (expected.isEmpty()) return 0
    val heard = normalizeArabic(text).split(' ').filter { it.isNotBlank() }
    val wanted = expected.map { normalizeArabic(it.text) }
    if (heard.isEmpty() || wanted.first().isBlank()) return 0
    var best = 0
    val maxOffset = minOf(MAX_HEAD_WORDS, heard.size - 1)
    for (offset in 0..maxOffset) {
      if (heard[offset] != wanted.first()) continue
      var count = 0
      while (count < wanted.size && offset + count < heard.size &&
        heard[offset + count] == wanted[count]
      ) {
        count++
      }
      val tail = heard.size - (offset + count)
      if (tail <= MAX_TAIL_WORDS) best = maxOf(best, count)
    }
    return best
  }

  /**
   * قبول نهائي لمرشح Gemini قبل التأييد المحلي: يرجع عدد
   * الكلمات المسموح بيه أو صفر. [voicedMs] مدة الصوت الحقيقي
   * اللي اتبعت من آخر تفريغ نهائي (بعد VAD المحلي).
   */
  fun acceptedCount(
    text: String,
    expected: List<ExpectedWord>,
    voicedMs: Long,
  ): Int {
    if (voicedMs < MIN_VOICED_MS) return 0
    val matched = matchCount(text, expected)
    if (matched < MIN_WORDS) return 0
    // سقف زمني: كلمة قرآن سريعة جدًا حوالين ١٠٠ms على الأقل،
    // فهلوسة ١٠ كلمات من نص ثانية ضوضاء تتقص لحد الممكن.
    val plausible = (voicedMs / MIN_MS_PER_WORD).toInt() + 1
    val capped = minOf(matched, plausible, MAX_ADVANCE_WORDS)
    return if (capped >= MIN_WORDS) capped else 0
  }

  const val MIN_WORDS = 2
  const val MIN_VOICED_MS = 400L
  const val MIN_MS_PER_WORD = 100L
  const val MAX_ADVANCE_WORDS = 12
  private const val MAX_HEAD_WORDS = 2
  private const val MAX_TAIL_WORDS = 2
}

/** مرشح Gemini مستني تأييد محلي، بلقطة المتوقع وقت وصوله. */
data class GeminiCandidate(
  val expected: List<ExpectedWord>,
  val count: Int,
  val atMs: Long,
) {
  val first: ExpectedWord get() = expected.first()
  val last: ExpectedWord get() = expected[count - 1]
}

/**
 * تأييد محلي إلزامي: مرشح Gemini ما يتحررش للبوابة إلا لو
 * حدث محلي أكّد أول كلمة من تسلسله (أو أبعد) خلال النافذة،
 * ولسه مرشح Gemini أبعد من التأكيد المحلي فبيضيف تقدم حقيقي.
 * لو المحلي عدّى المرشح كله، المرشح يترمي. ولو مفيش تأييد
 * في النافذة، يترمي بصمت والمحلي يكمل لوحده زي محرك رقم ١.
 */
class GeminiCorroborator(
  private val windowMs: Long = CORROBORATION_WINDOW_MS,
) {
  private var pending: GeminiCandidate? = null
  private var localEndKey: String? = null
  private var localAtMs: Long = 0L

  val hasPending: Boolean get() = pending != null

  fun clear() {
    pending = null
    localEndKey = null
    localAtMs = 0L
  }

  /**
   * مرشح جديد من Gemini. يرجع المرشح لو التأييد المحلي موجود
   * أصلًا ولسه صالح، وإلا يحفظه مستني ويرجع null.
   */
  @Synchronized
  fun onGeminiCandidate(
    candidate: GeminiCandidate,
    nowMs: Long,
  ): GeminiCandidate? {
    val confirmedIdx = localIndexIn(candidate, nowMs)
    if (confirmedIdx != null) {
      return if (candidate.count - 1 > confirmedIdx) candidate else null
    }
    val old = pending
    if (old == null || nowMs - old.atMs > windowMs ||
      candidate.first.key() == old.first.key() && candidate.count >= old.count ||
      candidate.first.key() != old.first.key()
    ) {
      pending = candidate
    }
    return null
  }

  /**
   * حدث موضع محلي (Tilawa/المساعدين) وصل لنهاية [endSurah]...
   * يرجع مرشح Gemini المعلّق لو التأكيد ده بيحرره.
   */
  @Synchronized
  fun onLocalConfirmed(
    endSurah: Int,
    endAyah: Int,
    endWord: Int,
    nowMs: Long,
  ): GeminiCandidate? {
    localEndKey = "$endSurah:$endAyah:$endWord"
    localAtMs = nowMs
    val candidate = pending ?: return null
    if (nowMs - candidate.atMs > windowMs) {
      pending = null
      return null
    }
    val idx = candidate.expected.indexOfFirst {
      it.surah == endSurah && it.ayah == endAyah && it.word == endWord
    }
    if (idx < 0) return null // تأكيد بره تسلسل المرشح: ما يحرروش
    pending = null
    return if (candidate.count - 1 > idx) candidate else null
  }

  private fun localIndexIn(candidate: GeminiCandidate, nowMs: Long): Int? {
    val key = localEndKey ?: return null
    if (nowMs - localAtMs > windowMs) return null
    val idx = candidate.expected.indexOfFirst { it.key() == key }
    return idx.takeIf { it >= 0 }
  }

  private fun ExpectedWord.key(): String = "$surah:$ayah:$word"

  companion object {
    const val CORROBORATION_WINDOW_MS = 4_000L
  }
}
