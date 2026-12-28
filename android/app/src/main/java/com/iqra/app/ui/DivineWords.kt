package com.iqra.app.ui

/**
 * الكلمات الحمرا بأمر أحمد: النص كله أسود فاتح/أبيض داكن،
 * والأحمر لأي كلمة فيها الله أو تخص ربنا: لفظ الجلالة بكل
 * صيغه، وصيغ رب كلها، و«هو» لما ترجع لله بس — مش كل هو.
 * القواعد مراجعة موضع موضع على المصحف كله (464 هو: 281 لله).
 * استثناءات رب البشرية: ربه/ربك في يوسف (الملك) وأنا ربكم
 * الأعلى لفرعون ما تتلونش. أرباب/الربا/ربوة ما تتلونش.
 * اللي مش محسوم يفضل بالحبر الأساسي.
 */
internal fun bareWord(word: String): String =
    word.filter { it in '\u0621'..'\u064A' || it == '\u0671' }
        .replace('\u0671', '\u0627')
        .replace('\u0623', '\u0627')
        .replace('\u0625', '\u0627')
        .replace('\u0649', '\u064A')
        .replace('\u0629', '\u0647')

private val ALLAH_FORMS = setOf(
    "الله", "لله", "بالله", "والله", "فالله", "تالله", "اللهم",
    "فلله", "ولله", "ءالله", "ابالله", "وتالله",
)

private val RABB_REGEX =
    Regex("^[وف]?[بل]?رب(ي|نا|ك|كما|كم|كن|ه|ها|هما|هم|هن)?$")

// مواضع رب البشرية/الملتبسة: (سورة، آية، فهرس الكلمة في الآية)
private val RABB_EXCEPTIONS = setOf(
    Triple(12, 41, 5), Triple(12, 42, 8), Triple(12, 50, 10),
    Triple(79, 24, 2), Triple(12, 23, 16), Triple(12, 42, 12),
)

private val DIVINE_NEXT = setOf(
    "الله", "الذي", "رب", "ربي", "ربنا", "ربكم", "اله",
    "العزيز", "السميع", "الغفور", "العلي", "الحكيم", "الغني",
    "التواب", "العليم", "الرحمن", "الحي", "القاهر", "اللطيف",
    "القوي", "الولي", "الرحيم", "الفتاح", "الرزاق", "البر",
    "الاول", "الملك", "القادر", "الخلق", "الخلاق", "الوحد",
    "الواحد", "اعلم", "بكل", "معهم", "معكم",
    "يحي", "يطعم", "يدرك", "يتولي", "يجير", "يهدي", "يخلفه",
    "يهدين", "يشفين", "يطعمني", "يقبل", "يحشرهم", "يفصل",
    "خلقكم", "فضلكم", "اجتبيكم", "اجتباكم", "انشاكم",
    "خدعهم", "خادعهم", "مولينا", "مولانا", "موليكم",
    "مولاكم", "موليه", "مولاه", "حسبه",
)

private val DIVINE_PAIRS = setOf(
    "ارحم" to "الرحمين", "ارحم" to "الراحمين",
    "اسرع" to "الحسبين", "اسرع" to "الحاسبين",
    "اهون" to "عليه", "شديد" to "المحال",
    "سريع" to "الحساب", "اهل" to "التقوي",
    "في" to "شان", "قايم" to "علي", "عليم" to "بذات",
    "خير" to "الحكمين", "خير" to "الحاكمين",
    "خير" to "الرزقين", "خير" to "الرازقين",
    "خير" to "النصرين", "خير" to "الناصرين",
    "خير" to "الفصلين", "خير" to "الفاصلين",
    "علي" to "كل", "علي" to "جمعهم",
)

internal fun isDivineWord(
    word: String,
    prevWord: String? = null,
    nextWord: String? = null,
    nextNextWord: String? = null,
    surah: Int = -1,
    ayah: Int = -1,
    wordIndex: Int = -1,
): Boolean {
    val bare = bareWord(word)
    if (bare in ALLAH_FORMS) return true
    if (RABB_REGEX.matches(bare)) {
        return Triple(surah, ayah, wordIndex) !in RABB_EXCEPTIONS
    }
    if (bare == "ربا" && word.contains("ب\u0651")) return true // ربًّا 6:164
    if (bare == "هو" || bare == "وهو" || bare == "فهو") {
        val prev = prevWord?.let { bareWord(it) }
        val next = nextWord?.let { bareWord(it) }
        val next2 = nextNextWord?.let { bareWord(it) }
        if (prev in setOf("الا", "انه", "وانه")) return true
        if (next == null) return false
        if (next in DIVINE_NEXT) return true
        if ((next to next2) in DIVINE_PAIRS) return true
        if (next == "وليهم" && bare == "وهو") return true
        if (next == "الحق" && prev == "الله") return true
        if (next == "اشد" && prev == "خلقهم") return true
    }
    return false
}
