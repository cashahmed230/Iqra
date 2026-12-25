package com.iqra.app.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.iqra.app.data.IqraDb
import com.iqra.app.data.Quran
import com.iqra.app.data.SafeBoot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ws.quran.qvp.HighlightMode
import ws.quran.qvp.QvpHighlightStyle
import ws.quran.qvp.QvpPage
import ws.quran.qvp.QvpLetterPart
import ws.quran.qvp.QvpColor
import ws.quran.qvp.QvpPageView
import ws.quran.qvp.Selector
import ws.quran.qvp.Target
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * صفحة مصحف مدنية حقيقية 15 سطرًا بمحرك Quran Engine (quran.ws, MIT):
 * فيكتور مطابق للمطبوع، تشكيل في مكانه، إبهات كلمات وتظليل وتلوين
 * تجويد على الحرف. بيانات الصفحات من CDN quran.ws بشروط مصدرها
 * (مجمع الملك فهد) وتُكاش على الجهاز صفحة صفحة مع تجهيز التالية.
 * أي فشل (أول مرة بلا نت مثلًا) يرجع للنص الاحتياطي دون كسر القراءة.
 */
private const val QVP_VERSION = "v0.8.0"
// 1.0.22: مجلد كاش جديد عشان أي صفحة قديمة ما ترجعش بالشرطة
private const val QVP_CACHE_DIR = "qvp-v0.8.0-noalif-1.0.22"
private const val CDN_QVP = "https://cdn.quran.ws/qvp/$QVP_VERSION/"

private fun pageFile(context: Context, pageNo: Int, ext: String): File {
    // كاش بإصدار ثابت لا يُكتب فوقه (دراسة 06: quran-svg/quran-ios):
    // تحديث المحرك يفتح مجلدًا جديدًا ولا يخلط صفحات إصدارين
    val dir = File(context.filesDir, QVP_CACHE_DIR).apply { mkdirs() }
    return File(dir, "%03d.%s".format(pageNo, ext))
}

private fun fetchPageFile(context: Context, pageNo: Int, ext: String): ByteArray? {
    val file = pageFile(context, pageNo, ext)
    if (file.exists() && file.length() >= 1000) {
        // كاش تالف/ناقص من إغلاق مفاجئ: يُحذف ويُجلب من جديد بدل
        // انهيار أو صفحة مكسورة عند الدخول الثاني
        val cached = runCatching { file.readBytes() }.getOrNull()
        if (cached != null && cached.size >= 1000) return cached
        runCatching { file.delete() }
    } else if (file.exists()) {
        runCatching { file.delete() }
    }
    repeat(2) {
        val bytes = runCatching {
            val conn = URL(CDN_QVP + "%03d.%s".format(pageNo, ext))
                .openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 15000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Iqra-Android/1.0")
            if (conn.responseCode !in 200..299) { conn.disconnect(); return@runCatching null }
            val data = conn.inputStream.use { it.readBytes() }
            if (data.size < 1000) null else data
        }.getOrNull()
        if (bytes != null) {
            // كتابة ذرية: لا صفحة نصف محملة في الكاش أبدًا
            runCatching {
                val tmp = File(file.parentFile, file.name + ".part")
                tmp.writeBytes(bytes)
                if (file.exists()) file.delete()
                if (!tmp.renameTo(file)) { tmp.delete() } // rename فقط: نسخ مقطوع بقتل التطبيق كان يسيب كاش تالف
            }
            runCatching { IqraDb(context).markPageCached(pageNo, bytes.size) }
            return bytes
        }
    }
    return null
}

/**
 * صفحات محلّلة وجاهزة في الذاكرة (الحالية والسابقة والتالية) تُحضَّر
 * خارج خيط الواجهة، فقلب الصفحة لا ينتظر شبكة ولا تحليل (دراسة 01/06:
 * beyondViewportPageCount عند AlfaazPlus وفك ترميز quran-ios بالخلفية).
 * LRU صغير من 3 صفحات؛ المُزاحة تُغلق.
 */
private object PreparedPages {
    private val cache = object : LinkedHashMap<Int, QvpPage>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, QvpPage>): Boolean {
            if (size > 3) { runCatching { eldest.value.close() }; return true }
            return false
        }
    }

    @Synchronized fun get(pageNo: Int): QvpPage? = cache[pageNo]

    @Synchronized fun put(pageNo: Int, page: QvpPage) {
        val old = cache.put(pageNo, page)
        if (old != null && old !== page) runCatching { old.close() }
    }
}

private val PreparePageLock = Any()

/** تحميل + تحليل صفحة وربط حروفها — يُستدعى من خيط خلفي فقط.
 *  قفل واحد (1.0.62): تحضير الحالية والجيران ما يحلّلوش نفس
 *  الصفحة بالتوازي ولا يقفلوا نسخة معروضة فعلًا. */
private fun preparePage(context: Context, pageNo: Int): QvpPage? =
  synchronized(PreparePageLock) { preparePageLocked(context, pageNo) }

private fun preparePageLocked(context: Context, pageNo: Int): QvpPage? {
    // لو الإقلاع اللي فات مات جوه تحليل QVP، المرة دي نص احتياطي
    // والكاش اتمسح في SafeBoot؛ لا حلقة قفل على طول.
    if (SafeBoot.qvpDisabled) return null
    PreparedPages.get(pageNo)?.let { return it }
    repeat(2) { attempt ->
        val qvp = runCatching { fetchPageFile(context, pageNo, "qvp") }.getOrNull()
            ?: return null
        val qvl = runCatching { fetchPageFile(context, pageNo, "qvl") }.getOrNull()
        SafeBoot.beginNative(context, "qvp")
        val page = runCatching {
            val p = QvpPage(qvp)
            if (qvl != null) runCatching { p.attachLetters(qvl) }
            hideExtraStrokes(p)
            p
        }.getOrNull()
        SafeBoot.endNative(context, "qvp")
        if (page != null) {
            PreparedPages.put(pageNo, page)
            return page
        }
        // ملف كاش تالف كسر التحليل: امسحه واجلب نسخة نضيفة مرة واحدة
        if (attempt == 0) {
            runCatching { pageFile(context, pageNo, "qvp").delete() }
            runCatching { pageFile(context, pageNo, "qvl").delete() }
        }
    }
    return null
}

/**
 * ألوان محرك QVP بصيغة RGBA لا ARGB: تمرير toArgb() مباشرة كان
 * يبدّل القنوات فيطلع الحبر شبه شفاف/أسود على ورقة المصحف السوداء.
 */
private fun qvpColor(color: Color): Int = QvpColor.rgba(color.toArgb())

/**
 * طلب أحمد النهائي 1.0.22: الشرطة الزيادة (الألف الخنجرية omitted_alif)
 * وأشباهها الصغيرة اللي بتظهر كشرطة (واو/ياء/نون صغيرة) تتشال من
 * العرض خالص في كل حتة. إخفاء بصري فقط: نص الآيات وعدّ الحروف
 * والجواهر والبوابة والتجويد كما هي. بنخفي وبنلوّن شفاف بطبقة عالية
 * معًا، وبنعيد التثبيت بعد أي clearStyles/reveal/تلوين، لأن مسح
 * الأنماط كان بيرجعها (اتحقق بمحرك الويب: clearStyles يعيد alpha).
 */
private val HIDDEN_MARKS = listOf(
    "omitted_alif", "small_waw", "small_yaa", "small_noon",
    // 1.0.24: الصفر الصغير فوق الحرف الذي لا يُلفظ (النقطة السودا)
    "small_high_rounded_zero", "small_high_upright_rectangular_zero",
    "rounded_zero", "upright_rectangular_zero", "silent_zero",
)

private fun hideExtraStrokes(p: QvpPage) {
    for (mark in HIDDEN_MARKS) {
        runCatching { p.hide(Selector.mark(mark)) }
        runCatching { p.style(Selector.mark(mark), 0, 0, 99) }
    }
}

/** ألوان تجويد بمفتاح صورة المصحف المرجعية */
private fun tjColor(code: Char?): Int? = when (code) {
    'm' -> qvpColor(Color(0xFFC2189B))
    'o' -> qvpColor(Color(0xFFEC1C7C))
    'p' -> qvpColor(Color(0xFFF57C00))
    'n' -> qvpColor(Color(0xFFDD9A00))
    'f', 'c', 'g', 'a', 'i' -> qvpColor(Color(0xFF1A9E4B))
    'u', 'w', 'd', 'b', 'h', 's', 'l' -> qvpColor(Color(0xFFA8A8A8))
    'q' -> qvpColor(Color(0xFF1E9BE0))
    else -> null
}


private val AllahRedArgb = qvpColor(Color(0xFFC62828))

private fun isAllahWord(word: String): Boolean {
    val bare = word.filter { it in '\u0621'..'\u064A' || it == '\u0671' }
        .replace('\u0671', '\u0627')
    return bare in setOf(
        "الله", "لله", "بالله", "والله", "فالله", "تالله", "اللهم", "فلله", "ولله",
    )
}

private fun normBase(c: Char): Char = when (c) {
    '\u0671', '\u0622', '\u0623', '\u0625' -> '\u0627'
    '\u0629' -> '\u0647'
    '\u0649' -> '\u064A'
    '\u0624' -> '\u0648'
    '\u0626' -> '\u064A'
    else -> c
}

private fun isBaseLetter(c: Char): Boolean =
    c in '\u0621'..'\u064A' || c == '\u0671'

@Composable
fun MushafEnginePage(
    pageNo: Int,
    curSurah: Int,
    curAyah: Int,
    curWord: Int,
    listening: Boolean,
    // كلمة سماع الشيخ الجارية للتظليل فقط؛ لا تغيّر الإبهات ولا المؤشر
    highlightWord: Int = -1,
    mushafDark: Boolean = false,
    modifier: Modifier = Modifier,
    onReady: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    var page by remember { mutableStateOf<QvpPage?>(null) }
    var view by remember { mutableStateOf<QvpPageView?>(null) }
    var highlightHandle by remember { mutableStateOf<Int?>(null) }
    // مقابض تلوين التجويد لكل كلمة لسه ما اتقالتش، عشان نشيل لون
    // الكلمة لحظة ما تتقال فتبهت، من غير مسح وإعادة تلوين الصفحة كلها
    val appliedTajweed = remember { mutableMapOf<String, List<Int>>() }
    var strokesHiddenFor by remember { mutableStateOf<QvpPage?>(null) }

    fun engineIndex(p: QvpPage): Int =
        runCatching { p.findWord(curSurah, curAyah, curWord + 1) }.getOrDefault(-1)

    fun highlightIndex(p: QvpPage): Int =
        if (highlightWord >= 0) {
            runCatching { p.findWord(curSurah, curAyah, highlightWord + 1) }.getOrDefault(-1)
        } else engineIndex(p)

    fun paint(p: QvpPage) {
        if (strokesHiddenFor !== p) {
            hideExtraStrokes(p)
            strokesHiddenFor = p
        }
        runCatching {
            p.setDefaultColor(
                qvpColor(if (mushafDark) Color.White else Color(0xFF17150F)))
        }
        val idx = engineIndex(p)
        if (idx < 0) return
        // عكس الإبهات: reveal بيخلي اللي قبل المؤشر بلون ink واللي
        // بعده بلون grey، وبدّلنا اللونين عند revealStart فاللي اتقال
        // يبهت واللي لسه هيتقال ظاهر واضح. عند الغلط الواضح المؤشر
        // بيرجع لأول الآية فكلماتها ترجع ظاهرة (لم تُقرأ) بصريًا.
        runCatching { p.revealGoto(idx.toLong()) }
        // شيل تلوين أي كلمة بقت مقروءة (عدّاها المؤشر)
        val readKeys = appliedTajweed.keys.filter { key ->
            val parts = key.split(":")
            if (parts.size != 4) true else {
                val ks = parts[1].toIntOrNull() ?: 0
                val ka = parts[2].toIntOrNull() ?: 0
                val kw = parts[3].toIntOrNull() ?: 0
                ks < curSurah || (ks == curSurah && ka < curAyah) ||
                    (ks == curSurah && ka == curAyah && kw <= curWord)
            }
        }
        readKeys.forEach { key ->
            appliedTajweed.remove(key)?.forEach { h ->
                runCatching { p.removeStyle(h) }
            }
        }
        // ألوان التجويد ولفظ الجلالة الأحمر على الكلمات اللي لسه ما
        // اتقالتش بس (الحالية واللي بعدها في الصفحة)، بالحروف لا
        // بإزاحات نص التجويد: wordChars يأخذ إزاحات نص qpc، وإزاحات
        // Tanzil كانت توقع الألوان على علامات تشكيل صغيرة برتقالية
        // شاذة. نوائم الحروف الأساسية مع طبقة حروف المحرك، وأي
        // اختلاف عدد/حروف يعني تخطي تلوين الكلمة بدل تخمين مواضع غلط.
        for ((s, a) in Quran.pageAyahs(curSurah, curAyah)) {
            if (s < curSurah || (s == curSurah && a < curAyah)) continue
            val taj = Quran.tajweedWords(s, a)
            val plain = Quran.words(s, a)
            val offset = Quran.basmalaOffset(s, a)
            val firstUnread = if (s == curSurah && a == curAyah) curWord + 1 else 1
            for (w in firstUnread..taj.size) {
                val key = "$pageNo:$s:$a:$w"
                if (key in appliedTajweed) continue
                val wi = runCatching { p.findWord(s, a, w) }.getOrDefault(-1)
                if (wi < 0) continue
                val handles = mutableListOf<Int>()
                appliedTajweed[key] = handles
                val plainWord = plain.getOrNull(offset + w - 1) ?: ""
                if (isAllahWord(plainWord)) {
                    runCatching {
                        handles.add(p.style(Selector.word(wi), if (mushafDark) qvpColor(Color(0xFFFF5252)) else AllahRedArgb, 0, 0))
                    }
                    continue
                }
                val segLetters = mutableListOf<Pair<Char, Char?>>()
                for ((text, code) in taj[w - 1]) {
                    for (c in text) if (isBaseLetter(c)) segLetters.add(c to code)
                }
                val engineLetters = runCatching { p.letters(wi) }.getOrNull()
                    ?: continue
                if (engineLetters.size != segLetters.size) continue
                val aligned = engineLetters.indices.all { i ->
                    val ec = engineLetters[i].text.firstOrNull { isBaseLetter(it) }
                    ec != null && normBase(ec) == normBase(segLetters[i].first)
                }
                if (!aligned) continue
                if (mushafDark) continue
                segLetters.forEachIndexed { i, (_, code) ->
                    tjColor(code)?.let { color ->
                        runCatching {
                            handles.add(
                                p.style(
                                    Selector.letter(wi, i, QvpLetterPart.BODY_AND_DOTS),
                                    color, 0, 0,
                                )
                            )
                        }
                    }
                }
            }
        }
        if (!listening) {
            // إيقاف الجلسة يمسح التظليل فورًا
            runCatching { p.clearHighlights() }
            highlightHandle = null
        }
        if (listening) {
            val hi = highlightIndex(p)
            if (hi < 0) { view?.invalidate(); return }
            // الكلمة الحالية/كلمة الشيخ الجارية مميزة بهدوء: شريط ذهبي خفيف بس، من غير
            // تغيير حبرها فألوان تجويدها ولفظ الجلالة يفضلوا ظاهرين
            val style = QvpHighlightStyle(
                mode = HighlightMode.BAND,
                ink = qvpColor(if (mushafDark) Color.White else Color(0xFF17150F)),
                band = qvpColor(if (mushafDark) Color(0x55DCBD76) else Color(0x33DCBD76)),
            )
            val h = highlightHandle
            if (h == null) {
                highlightHandle = runCatching {
                    p.highlight(Target.word(hi), style)
                }.getOrNull()
            } else {
                runCatching { p.moveHighlight(h, Target.word(hi)) }
            }
        }
        if (strokesHiddenFor !== p) {
            hideExtraStrokes(p)
            strokesHiddenFor = p
        }
        view?.invalidate()
    }

    LaunchedEffect(pageNo, mushafDark) {
        // صفحة مجهّزة من قبل: تركيب فوري بلا أي انتظار. ولو مش جاهزة
        // الصفحة السابقة تفضل معروضة حتى تجهز الجديدة (لا وميض قلب)
        val ready = PreparedPages.get(pageNo)
        val loaded = ready ?: withContext(Dispatchers.IO) {
            preparePage(context, pageNo)
        }
        page = loaded
        highlightHandle = null
        appliedTajweed.clear()
        // صفحة راجعة من الكاش ممكن شايلة تلوين/إبهات قديم من وضع
        // فاتح: نوقف الإبهات ونمسح الأنماط والتظليل ونبدأ نضيف،
        // وإلا يفضل حبر الفاتح الأسود على ورقة الداكن السوداء
        if (loaded != null) runCatching {
            loaded.revealStop()
            loaded.clearStyles()
            strokesHiddenFor = null
            hideExtraStrokes(loaded)
            strokesHiddenFor = loaded
            loaded.clearHighlights()
            loaded.setDefaultColor(
                qvpColor(if (mushafDark) Color.White else Color(0xFF17150F)))
        }
        if (loaded != null) {
            runCatching { view?.page = loaded }
            val idx = engineIndex(loaded)
            runCatching {
                // عكس الإبهات: grey (غير المقروء) = حبر غامق واضح،
                // ink (المقروء) = باهت. نفس اللونين متبدلين بس.
                // داكن المصحف: اللي جاي أبيض واضح واللي اتقال رمادي باهت
                loaded.revealStart(
                    maxOf(1, idx), false,
                    qvpColor(if (mushafDark) Color.White else Color(0xFF17150F)),
                    qvpColor(if (mushafDark) Color(0xFF9CA3AF) else Color(0xFFB3A88F)),
                    true, 0,
                )
            }
            runCatching { paint(loaded) }
            hideExtraStrokes(loaded)
            strokesHiddenFor = loaded
            view?.invalidate()
            onReady(true)
            // تحضير السابقة والتالية محلّلة في الخلفية لقلب لحظي
            launch(Dispatchers.IO) {
                // الجيران بعد استقرار الصفحة الحالية، لا 3 تحليلات
                // Native متزامنة مع إقلاع الرجوع. الضعيف: التالية بس
                // وبعد مهلة أطول فما تنافسش نواتي القراءة؛ قلب
                // الصفحة نفسه يجهزها عند الحاجة زي ما هو.
                val profile = com.iqra.app.data.DeviceProfile
                  .current(context)
                val light = profile.isLow || profile.weakGpuSoc
                kotlinx.coroutines.delay(if (light) 8_000 else 3_000)
                if (!light && pageNo > 1) preparePage(context, pageNo - 1)
                if (pageNo < 604) preparePage(context, pageNo + 1)
            }
        } else {
            onReady(false)
        }
    }

    LaunchedEffect(curSurah, curAyah, curWord, listening, highlightWord, page, mushafDark) {
        page?.let { runCatching { paint(it) } }
    }

    // الصفحة ملك كاش PreparedPages (LRU يغلق المُزاح)، فلا تُغلق هنا
    // حتى تبقى جاهزة للرجوع الفوري إليها

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            QvpPageView(ctx).also { v ->
                v.paperColor = if (mushafDark) Color.Black.toArgb() else Color(0xFFFFF8E7).toArgb()
                v.fillHeight = true
                v.zoomEnabled = false
                v.selectionEnabled = false
                view = v
                page?.let { runCatching { v.page = it } }
            }
        },
        update = { v ->
            view = v
            v.paperColor = if (mushafDark) Color.Black.toArgb() else Color(0xFFFFF8E7).toArgb()
            if (page != null && v.page !== page) runCatching { v.page = page }
            v.invalidate()
        },
    )
}
