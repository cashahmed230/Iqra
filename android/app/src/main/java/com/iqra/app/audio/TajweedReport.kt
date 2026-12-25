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

/** دمج تقرير آية محلي فورًا في تقرير الحساب المعروض، قبل رد الخادم. */
fun mergeLocalTajweedReport(current: JSONObject?, ayahReport: JSONObject): JSONObject {
  val base = current?.let { JSONObject(it.toString()) } ?: JSONObject()
  val categories = base.optJSONObject("categories") ?: JSONObject()
  val ayahCategories = ayahReport.optJSONObject("categories") ?: JSONObject()
  for ((cat, label) in TajweedCategories.labels) {
    val old = categories.optJSONObject(cat) ?: JSONObject()
      .put("label", label).put("notes", 0).put("opportunities", 0)
      .put("weighted_penalty", 0.0)
    val add = ayahCategories.optJSONObject(cat) ?: JSONObject()
    val notes = old.optInt("notes", 0) + add.optInt("notes", 0)
    val opp = old.optInt("opportunities", 0) + add.optInt("opportunities", 0)
    val oldScore = if (old.has("score") && !old.isNull("score")) old.optDouble("score") else 100.0
    val addScore = if (add.has("score") && !add.isNull("score")) add.optDouble("score") else null
    val oldOpp = old.optInt("opportunities", 0)
    val addOpp = add.optInt("opportunities", 0)
    val score = when {
      opp <= 0 && notes == 0 -> JSONObject.NULL
      addScore == null -> if (oldOpp > 0 || old.optInt("notes", 0) > 0) oldScore.roundToInt() else JSONObject.NULL
      oldOpp + addOpp > 0 ->
        ((oldScore * oldOpp + addScore * addOpp) / (oldOpp + addOpp)).roundToInt()
      else -> minOf(oldScore, addScore).roundToInt()
    }
    categories.put(cat, JSONObject()
      .put("label", label)
      .put("notes", notes)
      .put("opportunities", opp)
      .put("score", score))
  }

  val recent = mutableListOf<JSONObject>()
  recent.add(ayahReport)
  base.optJSONArray("recent")?.let { arr ->
    for (i in 0 until arr.length()) {
      val item = arr.optJSONObject(i) ?: continue
      if (item.optInt("surah") == ayahReport.optInt("surah") &&
        item.optInt("ayah") == ayahReport.optInt("ayah") &&
        item.optLong("finished_at_ms") == ayahReport.optLong("finished_at_ms")) continue
      recent.add(item)
    }
  }
  val ayahs = base.optInt("ayahs", 0) + 1
  val words = base.optInt("words", 0) + ayahReport.optInt("word_count", 0)
  val notes = base.optInt("notes", 0) + ayahReport.optInt("notes_count", 0)
  val oldScore = if (base.has("score") && !base.isNull("score")) base.optDouble("score") else 100.0
  val oldWords = base.optInt("words", 0)
  val ayahScore = if (ayahReport.has("score") && !ayahReport.isNull("score")) {
    ayahReport.optDouble("score")
  } else null
  val score: Any = when {
    ayahScore == null && oldWords == 0 -> JSONObject.NULL
    ayahScore == null -> oldScore.roundToInt().coerceIn(0, 100)
    words > 0 -> ((oldScore * oldWords + ayahScore *
      ayahReport.optInt("word_count", 0)) / words).roundToInt().coerceIn(0, 100)
    else -> ayahScore.roundToInt().coerceIn(0, 100)
  }

  return JSONObject()
    .put("score", score)
    .put("ayahs", ayahs)
    .put("words", words)
    .put("notes", notes)
    .put("categories", categories)
    .put("recent", JSONArray().also { arr -> recent.take(10).forEach { arr.put(it) } })
    .put("updated_at_ms", System.currentTimeMillis())
}
