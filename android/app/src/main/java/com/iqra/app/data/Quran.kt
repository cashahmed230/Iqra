package com.iqra.app.data

import android.content.Context
import org.json.JSONArray

data class Surah(val number: Int, val name: String, val ayahs: List<String>)

object Quran {
  private var surahs: List<Surah> = emptyList()
  private var tajweed: List<List<String>> = emptyList()
  // طبقة عرض مطابقة للرسم العثماني في مصحف المدينة حرفيًا
  // (Tanzil Uthmani 1.1 بعلامات الوقف والسجدة)، بلا تعديلات
  // وضوح؛ متحاذية خانة خانة مع البوابة، والبوابة والجواهر
  // على quran.json بلا أي تغيير.
  private var displayWordsData: List<List<List<String>>> = emptyList()
  private var displayTajweedData:
    List<List<List<List<Pair<String, Char?>>>>> = emptyList()
  private var pageInfo: List<List<List<Int>>> = emptyList()
  // كاش تحليل التجويد: التحليل كان يتكرر مع كل كلمة منطوقة فيرسم ببطء
  private val tajweedCache =
    java.util.concurrent.ConcurrentHashMap<Int, List<List<Pair<String, Char?>>>>()
  // كاش آيات الصفحة وكلمات الآية: كانت تُحسب من الصفر مع كل رسم/كلمة
  private val pageAyahsCache =
    java.util.concurrent.ConcurrentHashMap<Int, List<Pair<Int, Int>>>()
  private val wordsCache =
    java.util.concurrent.ConcurrentHashMap<Int, List<String>>()
  @Volatile var isLoaded: Boolean = false
    private set

  /** عند ضغط الذاكرة نفرغ التحليلات المشتقة بس؛ نص القرآن
   *  والتجويد الأساسيين يفضلوا فالقراءة ما تتكسرش. */
  fun trimDerivedCaches() {
    tajweedCache.clear()
    pageAyahsCache.clear()
    wordsCache.clear()
  }

  fun load(context: Context) {
    if (surahs.isNotEmpty()) return
    val text = context.assets.open("quran.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
    val arr = JSONArray(text)
    surahs = List(arr.length()) { i ->
      val o = arr.getJSONObject(i)
      val ayahsArr = o.getJSONArray("ayahs")
      Surah(i + 1, o.optString("name"), List(ayahsArr.length()) { ayahsArr.optString(it) })
    }
    isLoaded = true
    // بيانات تجويد ملوّنة (AlQuran Cloud quran-tajweed) بوسوم قواعد داخل النص
  }

  /** التجويد وبيانات الصفحات: تتحمل في الخلفية عشان الفتح يبقى لحظي */
  fun loadExtras(context: Context) {
    if (tajweed.isNotEmpty()) return
    runCatching {
      val pText = context.assets.open("pageinfo.json").bufferedReader(Charsets.UTF_8)
        .use { it.readText() }
      val pArr = JSONArray(pText)
      pageInfo = List(pArr.length()) { i ->
        val a = pArr.getJSONArray(i)
        List(a.length()) { j ->
          val v = a.getJSONArray(j)
          List(v.length()) { v.optInt(it) }
        }
      }
    }
    runCatching {
      val dText = context.assets.open("quran-display.json")
        .bufferedReader(Charsets.UTF_8).use { it.readText() }
      val dArr = JSONArray(dText)
      displayWordsData = List(dArr.length()) { i ->
        val surahArr = dArr.getJSONArray(i)
        List(surahArr.length()) { j ->
          val ayahArr = surahArr.getJSONArray(j)
          List(ayahArr.length()) { ayahArr.optString(it) }
        }
      }
      val dtText = context.assets.open("tajweed-display.json")
        .bufferedReader(Charsets.UTF_8).use { it.readText() }
      val dtArr = JSONArray(dtText)
      displayTajweedData = List(dtArr.length()) { i ->
        val surahArr = dtArr.getJSONArray(i)
        List(surahArr.length()) { j ->
          val ayahArr = surahArr.getJSONArray(j)
          List(ayahArr.length()) { w ->
            val wordArr = ayahArr.getJSONArray(w)
            List(wordArr.length()) { seg ->
              val pair = wordArr.getJSONArray(seg)
              // optString على null في JSON ترجع النص "null"، فأول
              // حرفها 'n' كان يلوّن كل مقطع عادي بلون مد حركتين
              // الأصفر؛ المقطع بلا حكم لازم يفضل بلا كود فياخد
              // لون الحبر الأساسي (أسود فاتح / أبيض داكن).
              val code = if (pair.isNull(1)) null
              else pair.optString(1).firstOrNull()
              pair.optString(0) to code
            }
          }
        }
      }
    }
    runCatching {
      val tText = context.assets.open("tajweed.json").bufferedReader(Charsets.UTF_8)
        .use { it.readText() }
      val tArr = JSONArray(tText)
      tajweed = List(tArr.length()) { i ->
        val a = tArr.getJSONArray(i)
        List(a.length()) { a.optString(it) }
      }
    }
  }

  /**
   * كلمات الآية بمقاطع تجويد: كل كلمة قائمة (نص، كود قاعدة أو null).
   * ترجع فاضية لو البيانات مش متاحة أو عدد الكلمات مش مطابق.
   */
  fun tajweedWords(surah: Int, ayah: Int): List<List<Pair<String, Char?>>> {
    if (tajweed.isEmpty()) return emptyList()
    return tajweedCache.getOrPut(surah * 1000 + ayah) {
      val raw = tajweed.getOrNull(surah - 1)?.getOrNull(ayah - 1)
        ?: return@getOrPut emptyList()
      val expected = words(surah, ayah)
        .count { w -> w.any { it in '\u0621'..'\u064A' || it == '\u0671' } } -
        basmalaOffset(surah, ayah)
      val parsed = parseTajweed(raw)
      // أي اختلاف في عدد الكلمات: نص عادي نظيف بدل أي احتمال تسرب وسوم
      if (parsed.size == expected) parsed else emptyList()
    }
  }

  /**
   * محلل وسوم التجويد بمكدّس: الوسم [x[..] وقد يحتوي مسافة تفصل كلمتين
   * ([f[ن ق]) أو وسمًا متداخلًا ([o[..[s[..])، فلا يصح تقطيع الكلمات قبل
   * التحليل. الأقواس لا تصل للعرض أبدًا. مختبر آليًا على 6,236 آية: صفر تسرب
   * (tools/test_tajweed_parser.py).
   */
  fun parseTajweed(raw: String): List<List<Pair<String, Char?>>> {
    val segments = mutableListOf<Pair<String, Char?>>()
    val stack = ArrayDeque<Char>()
    val buf = StringBuilder()
    fun flush() {
      if (buf.isNotEmpty()) {
        segments.add(buf.toString() to stack.lastOrNull()); buf.clear()
      }
    }
    var i = 0
    while (i < raw.length) {
      val c = raw[i]
      // وسم [x[ أو [x:123[ (رقم قاعدة اختياري) — لا يتسرب أي منهما للعرض
      if (c == '[' && i + 2 < raw.length && raw[i + 1] in 'a'..'z') {
        var j = i + 2
        if (j < raw.length && raw[j] == ':') {
          j++
          while (j < raw.length && raw[j].isDigit()) j++
        }
        if (j < raw.length && raw[j] == '[') {
          flush(); stack.addLast(raw[i + 1]); i = j + 1; continue
        }
      }
      if (c == ']') {
        flush(); if (stack.isNotEmpty()) stack.removeLast(); i++; continue
      }
      if (c != '[') buf.append(c)
      i++
    }
    flush()
    val words = mutableListOf<MutableList<Pair<String, Char?>>>()
    var cur = mutableListOf<Pair<String, Char?>>()
    for ((text, code) in segments) {
      for (part in text.split(Regex("(\\s+)"))) {
        if (part.isEmpty()) continue
        if (part.isBlank()) {
          if (cur.isNotEmpty()) { words.add(cur); cur = mutableListOf() }
        } else cur.add(part to code)
      }
    }
    if (cur.isNotEmpty()) words.add(cur)
    // رموز الوقف/السجدة المنفصلة تلتحم بالكلمة قبلها
    val merged = mutableListOf<MutableList<Pair<String, Char?>>>()
    for (w in words) {
      val plain = w.joinToString("") { it.first }
      if (merged.isNotEmpty() && plain.none { it in '\u0621'..'\u064A' || it == '\u0671' }) {
        merged.last().addAll(w)
      } else merged.add(w)
    }
    return merged
  }

  /** كل آيات صفحة المصحف اللي فيها الآية (من بيانات مصحف المدينة) */
  fun pageAyahs(surah: Int, ayah: Int): List<Pair<Int, Int>> {
    val page = pageInfoOf(surah, ayah)?.first ?: return listOf(surah to ayah)
    return pageAyahsCache.getOrPut(page) {
      val out = mutableListOf<Pair<Int, Int>>()
      for (s in 1..114) {
        val count = ayahCount(s)
        for (a in 1..count) {
          if (pageInfoOf(s, a)?.first == page) out.add(s to a)
        }
      }
      out.ifEmpty { listOf(surah to ayah) }
    }
  }

  private fun gateWordCount(surah: Int, ayah: Int): Int =
    words(surah, ayah).drop(basmalaOffset(surah, ayah))
      .count { w -> w.any { it in '\u0621'..'\u064A' || it == '\u0671' } }

  /**
   * نسبة الآية المكتملة من صفحتها المدينية بكلمات البوابة.
   * صفحة كاملة لا تتحسب إلا بمجموع نسب آياتها كلها، فنص
   * صفحة يفضل نص صفحة ولا يقرب لصفحة كاملة.
   */
  fun ayahPageFraction(surah: Int, ayah: Int): Double {
    // بلا بيانات صفحات المدينة لا نخمن صفحة كاملة من آية واحدة.
    if (pageInfo.isEmpty() || pageInfoOf(surah, ayah) == null) return 0.0
    val pageAyahs = pageAyahs(surah, ayah)
    val pageWords = pageAyahs.sumOf { (s, a) -> gateWordCount(s, a) }
    if (pageWords <= 0) return 0.0
    return gateWordCount(surah, ayah).toDouble() / pageWords.toDouble()
  }

  /** (صفحة، جزء، ربع حزب) للآية في مصحف المدينة */
  fun pageInfoOf(surah: Int, ayah: Int): Triple<Int, Int, Int>? =
    pageInfo.getOrNull(surah - 1)?.getOrNull(ayah - 1)
      ?.takeIf { it.size >= 3 }?.let { Triple(it[0], it[1], it[2]) }

  fun surah(number: Int): Surah =
    if (surahs.isEmpty()) Surah(number, "", emptyList())
    else surahs[(number - 1).coerceIn(0, 113)]
  fun ayahText(surah: Int, ayah: Int): String =
    surah(surah).ayahs.getOrElse(ayah - 1) { "" }
  fun ayahCount(surah: Int): Int = surah(surah).ayahs.size

  /** كلمات الآية كما تظهر على الشاشة (البسملة ملحقة بأول آية إلا الفاتحة والتوبة) */
  /** كلمات عرض مصحف المدينة بنفس عدد ومواضع خانات البوابة. */
  fun displayWords(surah: Int, ayah: Int): List<String> {
    val shown = displayWordsData.getOrNull(surah - 1)?.getOrNull(ayah - 1)
    val gate = words(surah, ayah)
    val words = if (shown != null && shown.size == gate.size) shown else gate
    // علامة الوقف الجائز الصغيرة ۚ موجودة في المصحف المطبوع،
    // فتظهر في كل مواضعها زي ما هي.
    return words
  }

  /** ألوان التجويد متحاذية على حروف عرض المصحف نفسه. */
  fun displayTajweedWords(
    surah: Int,
    ayah: Int,
  ): List<List<Pair<String, Char?>>> {
    val shown = displayTajweedData.getOrNull(surah - 1)?.getOrNull(ayah - 1)
    return if (!shown.isNullOrEmpty()) shown else emptyList()
  }

  fun words(surah: Int, ayah: Int): List<String> =
    wordsCache.getOrPut(surah * 1000 + ayah) {
      ayahText(surah, ayah).split(Regex("\\s+")).filter { it.isNotBlank() }
    }

  /**
   * عدد كلمات البسملة في بداية الآية المعروضة.
   * مرجع Tilawa لا يحسب البسملة ضمن كلمات الآية، فبنزود الإزاحة دي عند التظليل.
   */
  fun basmalaOffset(surah: Int, ayah: Int): Int =
    if (ayah == 1 && surah != 1 && surah != 9) 4 else 0

  /** عدد حروف الآية: حروف عربية فقط، من غير تشكيل ولا مسافات ولا علامات وقف */
  fun lettersOf(text: String): Int = text.count { c ->
    (c in '\u0621'..'\u064A' && c != '\u0640') || c == '\u0671'
  }

  fun ayahLetters(surah: Int, ayah: Int): Int = lettersOf(ayahText(surah, ayah))

  fun nextPosition(surah: Int, ayah: Int, khatma: Int): Triple<Int, Int, Int> = when {
    ayah < ayahCount(surah) -> Triple(surah, ayah + 1, khatma)
    surah < 114 -> Triple(surah + 1, 1, khatma)
    else -> Triple(1, 1, khatma + 1)
  }
}

/**
 * قارئ صوت آية-بآية. folder هي النسخة الخفيفة الأسرع (64/40kbps حيث
 * وُجدت وتُحقّق منها فعليًا بأول وآخر آية، دراسة 04)، وhq نسخة أعلى
 * على EveryAyah، وmirror مسار مرآة verses.quran.com، وislamic معرّف
 * Islamic Network 64kbps، وquranProject رقم مرآة The-Quran-Project
 * لخمسة قراء فقط (نفس تسجيلات EveryAyah أصلًا) — كلها بدائل لنفس
 * الآية عند فشل المصدر الأول، وبلا أي طلب API قبل السماع.
 */
data class Reciter(
  val folder: String,
  val name: String,
  val id: String,
  val hq: String? = null,
  val mirror: String? = null,
  val islamic: String? = null,
  val quranProject: Int? = null,
  val surahIslamic: String? = null,
)

val RECITERS = listOf(
  Reciter("Alafasy_64kbps", "مشاري راشد العفاسي", "alafasy",
    hq = "Alafasy_128kbps", mirror = "Alafasy", islamic = "ar.alafasy",
    quranProject = 1),
  Reciter("Husary_64kbps", "محمود خليل الحصري", "husary",
    hq = "Husary_128kbps", islamic = "ar.husary"),
  Reciter("Minshawy_Murattal_128kbps", "محمد صديق المنشاوي", "minshawy"),
  Reciter("Abdurrahmaan_As-Sudais_64kbps", "عبد الرحمن السديس", "sudais",
    hq = "Abdurrahmaan_As-Sudais_192kbps", mirror = "Sudais"),
  Reciter("Abu_Bakr_Ash-Shaatree_64kbps", "أبو بكر الشاطري", "shatri",
    hq = "Abu_Bakr_Ash-Shaatree_128kbps", mirror = "Shatri",
    islamic = "ar.shaatree", quranProject = 2),
  Reciter("Ghamadi_40kbps", "سعد الغامدي", "ghamdi"),
  Reciter("Maher_AlMuaiqly_64kbps", "ماهر المعيقلي", "maher",
    islamic = "ar.mahermuaiqly"),
  Reciter("Yasser_Ad-Dussary_128kbps", "ياسر الدوسري", "dossary",
    quranProject = 4),
  Reciter("Nasser_Alqatami_128kbps", "ناصر القطامي", "qatami",
    quranProject = 3),
  Reciter("Hani_Rifai_192kbps", "هاني الرفاعي", "rifai",
    quranProject = 5),
  Reciter("Abdul_Basit_Murattal_192kbps", "عبد الباسط عبد الصمد", "abdulbasit",
    islamic = "ar.abdulbasitmurattal"),
  Reciter("Saood_ash-Shuraym_128kbps", "سعود الشريم", "shuraym",
    mirror = "Shuraym", islamic = "ar.saoodshuraym"),
  Reciter("Muhammad_Ayyoub_128kbps", "محمد أيوب", "ayyoub"),
  Reciter("Fares_Abbad_64kbps", "فارس عباد", "fares"),
  Reciter("ahmed_ibn_ali_al_ajamy_128kbps", "أحمد العجمي", "ajamy",
    islamic = "ar.ahmedajamy"),
  // خالد الجليل متاح سورة-بسورة فقط في Islamic Network، لا آية-بآية؛
  // المشغل يبث السورة ويقفز تناسبيًا لموضع الآية ويوقف عند آخرها.
  Reciter("ar.khalidaljalil", "خالد الجليل", "khalidaljalil",
    surahIslamic = "ar.khalidaljalil"),
)

fun reciterName(folder: String): String =
  RECITERS.firstOrNull { it.folder == folder }?.name ?: folder
