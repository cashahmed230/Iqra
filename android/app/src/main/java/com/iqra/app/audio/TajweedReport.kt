package com.iqra.app.audio

import com.iqra.app.data.Quran
import dev.tilawa.TilawaEvent
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * تقرير تجويد تقريبي من ملاحظات Word Microscope.
 *
 * ده تقرير وملاحظات بس: ما يمنعش تقدم، ما يمسش بوابة القراءة،
 * وما يغيرش جواهر آية اتقرت حروفها صح. المحرك بيبعت ملاحظات
 * خطأ فقط، مش درجة نجاح لكل كلمة، فالنسبة تقديرية ولازم تتقال
 * كده في الواجهة.
 */
object TajweedCategories {
  val labels: Map<String, String> = linkedMapOf(
    "ghunna" to "الغنة",
    "madd" to "المدود",
    "qalqalah" to "القلقلة",
    "tafkheem" to "التفخيم",
    "short_vowel" to "الحركات القصيرة",
    "shadda" to "الشدة",
    "vowel_length" to "طول الحركة",
  )

  fun categoryOf(errorClass: String): String? = when (errorClass.lowercase()) {
    "ghunna" -> "ghunna"
    "madd_natural", "long_vowel" -> "madd"
    "qalqalah" -> "qalqalah"
    "tafkheem" -> "tafkheem"
    "short_vowel" -> "short_vowel"
    "missing_shadda" -> "shadda"
    "vowel_length" -> "vowel_length"
    // consonant_* مش مفعلة في الجلسة أصلًا حتى ما توقفش قارئ
    // صح بإنذار كاذب؛ فما نعرضش مخارج بلا قياس حقيقي.
    else -> null
  }

  fun weight(category: String): Double = when (category) {
    "ghunna", "madd", "qalqalah", "tafkheem" -> 10.0
    "shadda" -> 8.0
    else -> 6.0
  }
}

data class TajweedNote(
  val id: String,
  val category: String,
  val errorClass: String,
  val wordIndex: Int,
  val confidence: Double,
  val state: String,
)

class TajweedCollector {
  private val notesByAyah = mutableMapOf<String, MutableMap<String, TajweedNote>>()

  @Synchronized
  fun onChecker(event: TilawaEvent.Checker) {
    val category = TajweedCategories.categoryOf(event.errorClass) ?: return
    val key = "${event.location.surah}:${event.location.ayah}"
    val notes = notesByAyah.getOrPut(key) { mutableMapOf() }
    when (event.state) {
      "resolved", "uncertain" -> {
        notes.remove(event.id)
        notes.entries.removeAll {
          it.value.wordIndex == event.location.word &&
            it.value.errorClass == event.errorClass
        }
      }
      "confirmed" -> {
        notes[event.id] = TajweedNote(
          id = event.id,
          category = category,
          errorClass = event.errorClass,
          wordIndex = event.location.word,
          confidence = event.confidence.coerceIn(0.0, 1.0),
          state = event.state,
        )
      }
      "suspected" -> {
        if (event.due) {
          notes[event.id] = TajweedNote(
            id = event.id,
            category = category,
            errorClass = event.errorClass,
            wordIndex = event.location.word,
            // الشبهة أضعف من المؤكد، فوزنها في التقرير أقل.
            confidence = (event.confidence.coerceIn(0.0, 1.0) * 0.55),
            state = event.state,
          )
        }
      }
    }
  }

  @Synchronized
  fun buildAyahReport(
    surah: Int,
    ayah: Int,
    engine: String,
    finishedAtMs: Long = System.currentTimeMillis(),
  ): JSONObject {
    val offset = Quran.basmalaOffset(surah, ayah)
    val words = Quran.words(surah, ayah).drop(offset)
      .filter { w -> w.any { it in '\u0621'..'\u064A' || it == '\u0671' } }
    val wordCount = words.size.coerceAtLeast(1)
    val notes = notesByAyah.remove("$surah:$ayah")?.values?.toList().orEmpty()

    val opportunities = opportunities(surah, ayah, words)
    val categoryNotes = TajweedCategories.labels.keys.associateWith { cat ->
      notes.filter { it.category == cat }
    }
    val categories = JSONObject()
    for ((cat, label) in TajweedCategories.labels) {
      val catNotes = categoryNotes[cat].orEmpty()
      val opp = opportunities[cat] ?: 0
      val penalty = catNotes.sumOf {
        TajweedCategories.weight(cat) * (0.35 + 0.65 * it.confidence)
      }
      val score = if (opp <= 0 && catNotes.isEmpty()) null else {
        (100.0 - penalty * 100.0 / maxOf(opp, catNotes.size, 1) / 10.0)
          .coerceIn(0.0, 100.0)
      }
      categories.put(cat, JSONObject()
        .put("label", label)
        .put("notes", catNotes.size)
        .put("opportunities", opp)
        .put("score", score?.roundToInt() ?: JSONObject.NULL))
    }

    val wordPenalty = mutableMapOf<Int, Double>()
    val wordCategories = mutableMapOf<Int, MutableSet<String>>()
    notes.forEach { note ->
      val p = TajweedCategories.weight(note.category) *
        (0.35 + 0.65 * note.confidence)
      wordPenalty[note.wordIndex] = (wordPenalty[note.wordIndex] ?: 0.0) + p
      wordCategories.getOrPut(note.wordIndex) { mutableSetOf() }.add(note.category)
    }
    val wordReports = wordPenalty.entries
      .map { (idx, penalty) ->
        val score = (100.0 - penalty).coerceIn(0.0, 100.0).roundToInt()
        JSONObject()
          .put("word_index", idx)
          .put("word", words.getOrNull(idx - 1) ?: "")
          .put("score", score)
          .put("categories", JSONArray(wordCategories[idx]?.toList().orEmpty()))
      }
      .sortedBy { it.optInt("score", 100) }
      .take(3)

    val totalPenalty = notes.sumOf {
      TajweedCategories.weight(it.category) * (0.35 + 0.65 * it.confidence)
    }
    val ayahScore = (100.0 - totalPenalty / wordCount)
      .coerceIn(0.0, 100.0).roundToInt()

    return JSONObject()
      .put("surah", surah)
      .put("ayah", ayah)
      .put("surah_name", Quran.surah(surah).name)
      .put("score", ayahScore)
      .put("word_count", wordCount)
      .put("notes_count", notes.size)
      .put("engine", engine)
      .put("finished_at_ms", finishedAtMs)
      .put("categories", categories)
      .put("words", JSONArray().also { arr -> wordReports.forEach { arr.put(it) } })
  }

  @Synchronized
  fun clear() = notesByAyah.clear()

  private fun opportunities(
    surah: Int,
    ayah: Int,
    words: List<String>,
  ): MutableMap<String, Int> {
    val out = TajweedCategories.labels.keys.associateWith { 0 }.toMutableMap()
    fun add(cat: String, n: Int = 1) {
      out[cat] = (out[cat] ?: 0) + n
    }

    val tajweedWords = runCatching { Quran.tajweedWords(surah, ayah) }
      .getOrDefault(emptyList())
    if (tajweedWords.isNotEmpty()) {
      tajweedWords.forEach { segments ->
        segments.forEach { (_, code) ->
          when (code) {
            'g', 'f', 'c', 'i', 'a' -> add("ghunna")
            'q' -> add("qalqalah")
            'm', 'o', 'p', 'n' -> add("madd")
          }
        }
      }
    }

    val text = words.joinToString(" ")
    if ((out["ghunna"] ?: 0) == 0) {
      add("ghunna", text.count { it == 'ن' || it == 'م' })
    }
    if ((out["qalqalah"] ?: 0) == 0) {
      add("qalqalah", text.count { it in "قطبجد" })
    }
    if ((out["madd"] ?: 0) == 0) {
      add("madd", text.count { it in "اوىٰ" })
    }
    add("tafkheem", text.count { it in "خصضغطقظ" })
    add("short_vowel", text.count { it in "\u064B\u064C\u064D\u064E\u064F\u0650" })
    add("shadda", text.count { it == '\u0651' })
    add("vowel_length", (out["madd"] ?: 0) + (out["short_vowel"] ?: 0))
    return out
  }
}

/**
 * تقرير التجويد أحدث 10 آيات بس (طلب أحمد تجريبي 1.0.73):
 * الأرقام ما تتراكمش لمية ألف ومليون. أي تقرير جاي من الخادم أو
 * الكاش يتعاد حسابه من أحدث 10 آيات في recent بس: عدد الآيات
 * والكلمات والملاحظات وفرص كل قاعدة ونسبها، فالأرقام تفضل صغيرة
 * وواضحة وما تدخلش في بعض.
 */
fun normalizeTajweedReportLatest10(report: JSONObject?): JSONObject? {
  if (report == null) return null
  val rawRecent = report.optJSONArray("recent") ?: return report
  val items = mutableListOf<JSONObject>()
  for (i in 0 until rawRecent.length()) {
    rawRecent.optJSONObject(i)?.let { items.add(it) }
  }
  if (items.isEmpty()) return report
  // الأحدث أولًا بوقت الإتمام، ولو الوقت غايب نثق في ترتيب الخادم
  val recent = items.sortedByDescending {
    it.optLong("finished_at_ms", 0L)
  }.take(10)

  val categories = JSONObject()
  for ((cat, label) in TajweedCategories.labels) {
    var notes = 0
    var opportunities = 0
    var weightedScore = 0.0
    var scoreWeight = 0
    recent.forEach { item ->
      val c = item.optJSONObject("categories")?.optJSONObject(cat)
        ?: return@forEach
      val n = c.optInt("notes", 0).coerceAtLeast(0)
      val opp = c.optInt("opportunities", 0).coerceAtLeast(0)
      notes += n
      opportunities += opp
      if (c.has("score") && !c.isNull("score")) {
        val w = maxOf(opp, n, 1)
        weightedScore += c.optDouble("score").coerceIn(0.0, 100.0) * w
        scoreWeight += w
      }
    }
    categories.put(cat, JSONObject()
      .put("label", label)
      .put("notes", notes)
      .put("opportunities", opportunities)
      .put(
        "score",
        if (scoreWeight > 0) {
          (weightedScore / scoreWeight).roundToInt().coerceIn(0, 100)
        } else JSONObject.NULL,
      ))
  }

  val words = recent.sumOf {
    it.optInt("word_count", 0).coerceAtLeast(0)
  }
  val notes = recent.sumOf {
    it.optInt("notes_count", 0).coerceAtLeast(0)
  }
  var weightedScore = 0.0
  var scoreWeight = 0
  recent.forEach { item ->
    if (item.has("score") && !item.isNull("score")) {
      val w = maxOf(item.optInt("word_count", 0), 1)
      weightedScore += item.optDouble("score").coerceIn(0.0, 100.0) * w
      scoreWeight += w
    }
  }
  return JSONObject()
    .put(
      "score",
      if (scoreWeight > 0) {
        (weightedScore / scoreWeight).roundToInt().coerceIn(0, 100)
      } else JSONObject.NULL,
    )
    .put("ayahs", recent.size)
    .put("words", words)
    .put("notes", notes)
    .put("categories", categories)
    .put("recent", JSONArray().also { arr -> recent.forEach { arr.put(it) } })
    .put("latest_limit", 10)
    .put("updated_at_ms", System.currentTimeMillis())
}

/** دمج تقرير آية محلي فورًا، والتقرير كله أحدث 10 آيات بس. */
fun mergeLocalTajweedReport(current: JSONObject?, ayahReport: JSONObject): JSONObject {
  val recent = mutableListOf<JSONObject>()
  recent.add(ayahReport)
  current?.optJSONArray("recent")?.let { arr ->
    for (i in 0 until arr.length()) {
      val item = arr.optJSONObject(i) ?: continue
      if (item.optInt("surah") == ayahReport.optInt("surah") &&
        item.optInt("ayah") == ayahReport.optInt("ayah") &&
        item.optLong("finished_at_ms") == ayahReport.optLong("finished_at_ms")) continue
      recent.add(item)
    }
  }
  val candidate = JSONObject().put(
    "recent",
    JSONArray().also { arr -> recent.forEach { arr.put(it) } },
  )
  return normalizeTajweedReportLatest10(candidate) ?: candidate
}
