package com.iqra.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import com.iqra.app.R
import com.iqra.app.data.Quran
import com.iqra.app.data.fmt

/**
 * مكون عرض صفحة المصحف منفصل عن باقي التطبيق (حل أحمد 1.0.23
 * لتداخل التشكيل Diacritics Collision):
 *
 * - خط مصحف مخصص KFGQPC Uthmanic Hafs Ver18 (Quran Foundation) (مجمع الملك فهد،
 *   ترخيصه المدمج يسمح بالاستخدام والنسخ والتوزيع مجانًا دون
 *   بيع أو تعديل) يدعم OpenType GPOS/GSUB، فعلامات الضبط
 *   والألف الخنجرية تترسم في مكانها الصحيح فوق حروفها بدل
 *   تداخلها كشرطة عشوائية. لا حذف تشكيل ولا regex ولا
 *   letter-spacing: النص كما هو من مصدر البيانات.
 * - line-height = 2.2 وبلا أي قص عمودي على السطر.
 * - الحبر أسود في الفاتح وأبيض في الداكن، ولفظ الجلالة
 *   وحده أحمر، بلا ألوان تجويد ولا مفتاح ألوان.
 * - لو فشل تحميل الخط على جهاز المستخدم يُستدعى onFontFailed
 *   والشاشة ترجع لمحرك الصفحة الفيكتور QVP (مصدر quran.ws
 *   الموثوق) كـfallback، فالقراءة لا تقف أبدًا.
 *
 * عكس الإبهات كما هو معتمد: اللي اتقال يبهت، واللي لسه
 * هيتقال ظاهر واضح بالحبر الأساسي ولفظ الجلالة الأحمر،
 * والكلمة الحالية بشريط ذهبي هادئ.
 */
private val PageGold = Color(0xFFB8860B)
private val fontSizeCache = java.util.concurrent.ConcurrentHashMap<String, FloatArray>()
private val PageInk = Color.Black
private val PageAllahRed = Color(0xFFC62828)

/**
 * مطابقة مصحف المدينة حفص المجود في الحروف والهمزات والتشكيل،
 * والاستثناء الوحيد للوضوح بأمر أحمد: «إبراهيم» كاملة واضحة
 * في كل مواضعها بدل رسمها العثماني بالألف الخنجرية والياء الصغيرة.
 */



/** مقطع ثابت من بناء الصفحة (1.0.72): النص واللون والموضع
 *  يتحسبوا مرة لكل صفحة وثيم، وكل كلمة منطوقة تغيّر الألفا
 *  وتمييز الكلمة الجاية بس، فلا إعادة حساب تجويد ولا لفظ جلالة
 *  ولا تحويل نص مع كل كلمة. */
internal data class PageRun(
    val text: String,
    val color: Color?,
    val fontSizeEm: Float = 1f,
    val surah: Int = -1,
    val ayah: Int = -1,
    val refIdx: Int = -1,
    val ayahMarker: Boolean = false,
)

private data class PageSegment(
    val annotated: androidx.compose.ui.text.AnnotatedString,
    // النص الأصلي للقياس بس: نقاط الإخفاء ما تغيّرش خط الصفحة
    // ولا تخلي الكلمات المكشوفة تفيض بره الإطار بعدين.
    val measureAnnotated: androidx.compose.ui.text.AnnotatedString,
    val headerSurah: Int?,
    val curWordRange: Pair<Int, Int>,
    val curAyahStart: Int,
)

internal data class PageBuild(val runs: List<PageRun>) {
    val plainLength: Int = runs.sumOf { it.text.length }
}

private val pageBuildCache =
    java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, PageBuild>(8, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, PageBuild>?,
            ): Boolean = size > 4
        },
    )

internal fun cachedPageBuild(
    key: String,
    build: () -> PageBuild,
): PageBuild = synchronized(pageBuildCache) {
    pageBuildCache[key] ?: build().also { pageBuildCache[key] = it }
}

@Composable
fun QuranPageView(
    window: List<Pair<Int, Int>>,
    curSurah: Int,
    curAyah: Int,
    curWord: Int,
    doneKeys: Set<String>,
    listening: Boolean,
    highlightWord: Int,
    playingReciter: Boolean,
    mushafDark: Boolean,
    shape: String = "emerald",
    font: String = "naskh_medium",
    extrasReady: Int,
    // حفظ ومراجعة: الآيات مخفية وتظهر كلمة كلمة بالبوابة بس.
    hiddenMode: Boolean = false,
    selectedRefs: Set<String>? = null,
    modifier: Modifier = Modifier,
    onFontFailed: () -> Unit,
    // هندسة الكلمة الحالية بالبكسل جوه مكوّن الصفحة (أحمد
    // 1.0.57): مركز الكلمة وأعلى سطرها وأعلى أول سطر في الآية،
    // عشان الزوم يتوجه للآية نفسها بدقة بعد
    // إعادة التخطيط. عرض بس بلا مساس بالنص أو البوابة
    onCurrentWordGeometry: (Float, Float, Float, Float, Float) -> Unit =
        { _, _, _, _, _ -> },
) {
    val context = LocalContext.current
    // تحقق فعلي من تحميل الخط على الجهاز قبل الاعتماد عليه
    // نص الصفحة دائمًا بخط عثماني المدينة المصمم للرسم
    // العثماني وعلاماته، حتى لو اختيار خط قديم محفوظ؛ اختيار
    // الخط في الإعدادات لا يغيّر حروف المصحف أو علاماته.
    val pageFont = UthmanicHafs
    val fontOk = remember(font) {
        runCatching {
            ResourcesCompat.getFont(context, R.font.uthmanic_hafs) != null
        }.getOrDefault(false)
    }
    if (!fontOk) {
        androidx.compose.runtime.LaunchedEffect(Unit) { onFontFailed() }
        return
    }
    val ink = if (mushafDark) Color.White else PageInk
    val surahStarts = window.drop(1).filter { it.second == 1 }

    // كاش بناء الصفحة (1.0.72): مرة لكل نافذة صفحة وثيم مصحف
    // وبيانات إضافية، بحد 4 صفحات في الذاكرة. المقاطع الثابتة
    // فيها النص واللون وحجم الخط النسبي وموضع كل كلمة، فتركيب
    // كل كلمة منطوقة يبقى ألفا وتمييز بس.
    val pageBuild = remember(window, extrasReady, mushafDark) {
        val key = buildString {
            window.forEach { append(it.first); append(':'); append(it.second); append(',') }
            append("|marker-06dd-amiri-v4|"); append(extrasReady); append('|'); append(mushafDark)
            append('|'); append(java.util.Locale.getDefault().toLanguageTag())
        }
        cachedPageBuild(key) {
            val runs = mutableListOf<PageRun>()
            // الكلمات اللي تخص ربنا بس حمرا (الله/رب/هو الراجعة لله)، والكلمة كلها مقطع واحد بلا
            // حذف أو ZWJ أو فصل علامة الوقف، حتى لا ينكسر
            // اتصال الحروف ولا تتغير علامات المصحف.
            fun addShownWord(
                word: String,
                fontSizeEm: Float,
                s: Int,
                a: Int,
                refIdx: Int = -1,
                prevWord: String? = null,
                nextWord: String? = null,
                nextNextWord: String? = null,
                wordIndex: Int = -1,
            ) {
                val color = if (isDivineWord(word, prevWord, nextWord, nextNextWord, s, a, wordIndex)) {
                    if (mushafDark) Color(0xFFFF5252) else PageAllahRed
                } else ink
                runs += PageRun(word, color, fontSizeEm, s, a, refIdx)
            }
            window.forEachIndexed { wi, (s, a) ->
                if (a == 1 && (s to a) != window.first()) {
                    // علامة تقسيم: رأس السورة يترسم في مكانه
                    // الحقيقي وسط الصفحة، لا فوق النص كله.
                    runs += PageRun("", null, 1f, s, a, -99)
                }
                val words = Quran.displayWords(s, a)
                val offset = Quran.basmalaOffset(s, a)
                if (offset > 0) {
                    // البسملة بالحبر الأساسي ولفظ الجلالة فيها أحمر بس
                    words.take(offset).forEachIndexed { bi, bw ->
                        addShownWord(bw, 0.92f, s, a, -1, words.getOrNull(bi - 1), words.getOrNull(bi + 1), words.getOrNull(bi + 2), bi)
                        runs += PageRun(
                            if (bi == offset - 1) "\n" else " ", null,
                        )
                    }
                }
                words.forEachIndexed { i, word ->
                    if (i < offset) return@forEachIndexed
                    val refIdx = i - offset + 1
                    // الكلمة كاملة بحبر واحد أسود فاتح/أبيض داكن،
                    // والاستثناء الوحيد لفظ الجلالة نفسه بالأحمر
                    addShownWord(word, 1f, s, a, refIdx, words.getOrNull(i - 1), words.getOrNull(i + 1), words.getOrNull(i + 2), i)
                    runs += PageRun(" ", null)
                }
                // علامة نهاية الآية الدائرية ۝ والرقم جواها
                // بخط أميري قرآن، بحجم قريب من خط الصفحة
                // عشان الرقم يفضل واضح صغير وكبير.
                runs += PageRun(
                    "\u06DD${fmt(a)} ",
                    if (mushafDark) Color(0xFFF3D27A) else Color(0xFF0A6B3A),
                    0.95f, s, a, -1, true,
                )
            }
            PageBuild(runs)
        }
    }
    val segments = remember(
        pageBuild, curSurah, curAyah, curWord, highlightWord,
        playingReciter, doneKeys, listening, hiddenMode, selectedRefs,
    ) {
        val curWordCount = pageBuild.runs
            .filter { it.surah == curSurah && it.ayah == curAyah }
            .maxOfOrNull { it.refIdx } ?: 1
        val zoomRef = if (playingReciter && highlightWord >= 0) {
            highlightWord + 1
        } else {
            (curWord + 1).coerceAtMost(curWordCount.coerceAtLeast(1))
        }
        val out = mutableListOf<PageSegment>()
        var headerSurah: Int? = null
        var builder = androidx.compose.ui.text.AnnotatedString.Builder()
        var measureBuilder = androidx.compose.ui.text.AnnotatedString.Builder()
        var rangeStart = -1
        var rangeEnd = -1
        var ayahStart = -1
        fun finishSegment() {
            if (builder.length > 0 || headerSurah != null) {
                out += PageSegment(
                    builder.toAnnotatedString(),
                    measureBuilder.toAnnotatedString(),
                    headerSurah,
                    rangeStart to rangeEnd, ayahStart,
                )
            }
            builder = androidx.compose.ui.text.AnnotatedString.Builder()
            measureBuilder = androidx.compose.ui.text.AnnotatedString.Builder()
            headerSurah = null
            rangeStart = -1; rangeEnd = -1; ayahStart = -1
        }
        pageBuild.runs.forEach { run ->
            if (run.refIdx == -99) {
                finishSegment()
                headerSurah = run.surah
                return@forEach
            }
            val isCurrent = run.surah == curSurah && run.ayah == curAyah
            if (isCurrent && ayahStart < 0) ayahStart = builder.length
            val isDone = run.surah > 0 && (
                "${run.surah}:${run.ayah}" in doneKeys ||
                    run.surah < curSurah ||
                    (run.surah == curSurah && run.ayah < curAyah)
                )
            val read = isDone || (isCurrent && run.refIdx in 1..curWord)
            val selected = selectedRefs == null ||
                "${run.surah}:${run.ayah}" in selectedRefs
            val revealed = !hiddenMode || (selected && read)
            val alpha = when {
                hiddenMode && !selected -> 0.10f
                hiddenMode && run.ayahMarker -> if (selected) 1f else 0.10f
                hiddenMode && !revealed -> 0.30f
                hiddenMode && isDone -> 0.62f
                run.ayahMarker -> if (isDone) 0.35f else 1f
                read -> 0.35f
                else -> 1f
            }
            val isNext = isCurrent && run.refIdx > 0 && (
                (playingReciter && highlightWord >= 0 &&
                    run.refIdx == highlightWord + 1) ||
                    (!playingReciter && listening &&
                        run.refIdx == curWord + 1)
                )
            val isZoomTarget = isCurrent && run.refIdx == zoomRef
            if (isZoomTarget && rangeStart < 0) rangeStart = builder.length
            val color = run.color
            // الكلمة المخفية لا تترسم بحروفها أصلًا؛ نقاط مكانها
            // تحافظ على شكل الصفحة ولا تفتح غش من قارئ شاشة.
            val hiddenWord = hiddenMode && !run.ayahMarker &&
                run.surah > 0 && run.refIdx >= -1 && !revealed
            // نقاط ثابتة وبلون محايد: لا طول الكلمة ولا كونها من
            // كلمات الله/رب/هو يتسرب قبل ما القارئ يقولها صح.
            val shownText = if (hiddenWord) "••••" else run.text
            if (color == null) {
                builder.append(shownText)
                measureBuilder.append(run.text)
            } else {
                builder.withStyle(
                    SpanStyle(
                        color = if (hiddenWord) {
                            ink.copy(alpha = alpha)
                        } else {
                            color.copy(alpha = color.alpha * alpha)
                        },
                        fontSize = run.fontSizeEm.em,
                        fontFamily = if (run.ayahMarker) AmiriQuran else null,
                        background = if (isNext) {
                            PageGold.copy(alpha = 0.20f)
                        } else {
                            Color.Unspecified
                        },
                    ),
                ) { append(shownText) }
                measureBuilder.withStyle(
                    SpanStyle(
                        fontSize = run.fontSizeEm.em,
                        fontFamily = if (run.ayahMarker) AmiriQuran else null,
                    ),
                ) { append(run.text) }
            }
            if (isZoomTarget) rangeEnd = builder.length
        }
        finishSegment()
        out
    }
    val currentSegmentIndex = segments.indexOfFirst {
        it.curWordRange.first >= 0
    }.coerceAtLeast(0)
    val curWordRange = segments.getOrNull(currentSegmentIndex)?.curWordRange ?: (-1 to -1)
    val curAyahStart = segments.getOrNull(currentSegmentIndex)?.curAyahStart ?: -1

    BoxWithConstraints(modifier.fillMaxSize()) {
        val maxW = maxWidth
        val maxH = maxHeight
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val headerReserve = if (surahStarts.isNotEmpty()) (38 * surahStarts.size).dp else 0.dp
        val pageNo = Quran.pageInfoOf(window.first().first, window.first().second)?.first
        // مصحف المدينة 15 سطرًا: رأس السورة اللي تبدأ في نص
        // الصفحة محسوب من الـ15، والبسملة سطر داخل النص.
        // الفاتحة استثناء مطبوع بطبيعتها (7 آيات في إطارها)،
        // فلا نمدها غصبًا لـ15 سطرًا. آيات الصفحة نفسها من
        // pageinfo المدني بلا نقص أو زيادة.
        val targetLines = if (pageNo == 1) 7 else
            (15 - surahStarts.size).coerceAtLeast(7)
        // أكبر خط يلف النص في عدد الأسطر المستهدف، وارتفاع
        // السطر يملأ المساحة المتاحة. لو شاشة ضيقة جدًا ما
        // قدرتش على الهدف حتى بأصغر خط، كل الآيات تفضل
        // ظاهرة بارتفاع سطر أصغر بدل قص أي آية.
        val (fontSize, lineHeight) = remember(window, maxW, maxH, shape, font) {
            val cacheKey = listOf(
              window.joinToString(",") { "${it.first}:${it.second}" },
              maxW.value.toInt(), maxH.value.toInt(), font,
              headerReserve.value.toInt(), targetLines,
              "marker-06dd-amiri-15lines-v4",
            ).joinToString(":")
            fontSizeCache[cacheKey]?.let {
                return@remember it[0].sp to it[1].sp
            }
            val widthPx = with(density) { maxW.toPx() }.toInt()
            val availableDp = (maxH - headerReserve).value.coerceAtLeast(1f)
            val targetLineHeightSp = availableDp / targetLines / density.fontScale
            fun linesAt(sizeSp: Float) = segments.sumOf { segment ->
                measurer.measure(
                    segment.measureAnnotated,
                    style = TextStyle(
                        fontFamily = pageFont,
                        fontSize = sizeSp.sp,
                        lineHeight = targetLineHeightSp.sp,
                        textAlign = TextAlign.Justify,
                    ),
                    constraints = Constraints(maxWidth = widthPx),
                ).lineCount
            }
            var lo = 10f
            var hi = 38f
            repeat(11) {
                val mid = (lo + hi) / 2f
                if (linesAt(mid) <= targetLines &&
                    mid * 1.78f <= targetLineHeightSp
                ) lo = mid else hi = mid
            }
            val actualLines = linesAt(lo).coerceAtLeast(1)
            val fittedLineHeightSp = minOf(
                availableDp / actualLines / density.fontScale,
                lo * 2.6f,
            ).coerceAtLeast(minOf(lo * 1.78f, targetLineHeightSp))
            if (fontSizeCache.size > 48) fontSizeCache.clear()
            fontSizeCache[cacheKey] = floatArrayOf(lo, fittedLineHeightSp)
            lo.sp to fittedLineHeightSp.sp
        }
        val textLayouts = remember(segments, fontSize, lineHeight, maxW, font) {
            segments.map { segment ->
                measurer.measure(
                    segment.annotated,
                    style = TextStyle(
                        fontFamily = pageFont,
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        textAlign = TextAlign.Justify,
                    ),
                    constraints = Constraints(
                        maxWidth = with(density) { maxW.toPx() }.toInt(),
                    ),
                )
            }
        }
        var textTopPx by remember { mutableFloatStateOf(0f) }
        var lastGeometry by remember { mutableStateOf<FloatArray?>(null) }
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = if (pageNo == 1) Arrangement.Center else Arrangement.Top,
        ) {
            segments.forEachIndexed { segmentIndex, segment ->
                segment.headerSurah?.let { s ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 1.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF064E2B), Color(0xFF0A7A44), Color(0xFF064E2B))
                                )
                            )
                            .border(1.dp, PageGold.copy(alpha = 0.9f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "ترتيبها ${fmt(s)}",
                            Modifier.weight(1f),
                            fontFamily = pageFont, fontSize = 11.5.sp,
                            color = Color(0xFFFFF6DC),
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            maxLines = 1, softWrap = false,
                        )
                        Box(
                            Modifier.weight(1.35f)
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFFFFFCF2))
                                .border(1.dp, PageGold, RoundedCornerShape(50))
                                .padding(horizontal = 8.dp, vertical = 1.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "سورة ${Quran.surah(s).name}",
                                fontFamily = pageFont, fontSize = 14.sp,
                                color = Color(0xFF064E2B),
                                fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                                maxLines = 1, softWrap = false,
                            )
                        }
                        Text(
                            "عدد الآيات ${fmt(Quran.ayahCount(s))}",
                            Modifier.weight(1f),
                            fontFamily = pageFont, fontSize = 11.5.sp,
                            color = Color(0xFFFFF6DC),
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            textAlign = TextAlign.End,
                            maxLines = 1, softWrap = false,
                        )
                    }
                }
                // نص القرآن نفسه لا يمر بنظام كلمات الأدمن أبدًا
                Text(
                    segment.annotated,
                    fontFamily = pageFont,
                    fontSize = fontSize,
                    lineHeight = lineHeight,
                    textAlign = TextAlign.Justify,
                    modifier = Modifier.fillMaxWidth().onPlaced {
                        if (segmentIndex == currentSegmentIndex) {
                            textTopPx = it.positionInParent().y
                        }
                    },
                )
            }
            // الهندسة تتحسب بعد كل تركيبة من آخر تخطيط فعلي وموضع
            // النص الحقيقي تحت رؤوس السور، فالزوم يتوجه للآية
            // نفسها من تخطيط الصفحة الحالي
            SideEffect {
                val layout = textLayouts.getOrNull(currentSegmentIndex) ?: return@SideEffect
                // تخطيط قديم ما يتبعتش بهندسة حجم إطار جديد
                // الجديد: العرض/الارتفاع لازم يطابقوا قيود دلوقتي
                val expectedWidthPx = with(density) { maxW.toPx() }
                val expectedHeightPx =
                    with(density) { (maxH - headerReserve).toPx() }
                if (kotlin.math.abs(layout.size.width - expectedWidthPx) > 2f ||
                    textLayouts.sumOf { it.size.height } > expectedHeightPx + 2f
                ) return@SideEffect
                val (rs, re) = curWordRange
                if (rs < 0 || re <= rs || layout.size.width <= 0) {
                    return@SideEffect
                }
                runCatching {
                    val box = layout.getBoundingBox(rs)
                    val box2 = layout.getBoundingBox(re - 1)
                    val cx = (minOf(box.left, box2.left) +
                        maxOf(box.right, box2.right)) / 2f
                    val cy = textTopPx + (box.top + box.bottom) / 2f
                    val line = layout.getLineForOffset(
                        rs.coerceIn(0, ((segments.getOrNull(currentSegmentIndex)?.annotated?.text?.length ?: 1) - 1).coerceAtLeast(0))
                    )
                    val lineTop = textTopPx + layout.getLineTop(line)
                    val ayahLine = layout.getLineForOffset(
                        curAyahStart.coerceIn(
                            0, ((segments.getOrNull(currentSegmentIndex)?.annotated?.text?.length ?: 1) - 1).coerceAtLeast(0)
                        )
                    )
                    val ayahTop = if (curAyahStart >= 0) {
                        textTopPx + layout.getLineTop(ayahLine)
                    } else lineTop
                    val lineBottom = textTopPx + layout.getLineBottom(line)
                    val last = lastGeometry
                    if (last == null ||
                        kotlin.math.abs(last[0] - cx) > 1f ||
                        kotlin.math.abs(last[1] - cy) > 1f ||
                        kotlin.math.abs(last[2] - lineTop) > 1f ||
                        kotlin.math.abs(last[3] - ayahTop) > 1f ||
                        kotlin.math.abs(last[4] - lineBottom) > 1f
                    ) {
                        lastGeometry = floatArrayOf(
                            cx, cy, lineTop, ayahTop, lineBottom,
                        )
                        onCurrentWordGeometry(
                            cx, cy, lineTop, ayahTop, lineBottom,
                        )
                    }
                }
            }
        }
    }
}
