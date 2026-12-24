package com.iqra.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
 * - تلوين التجويد بـspans على مقاطع البيانات الدقيقة
 *   (tajweedWords) كاملة، لا ألوان على حروف مركبة منفردة
 *   حتى لا ينكسر تشكيل الخط (shaping).
 * - لو فشل تحميل الخط على جهاز المستخدم يُستدعى onFontFailed
 *   والشاشة ترجع لمحرك الصفحة الفيكتور QVP (مصدر quran.ws
 *   الموثوق) كـfallback، فالقراءة لا تقف أبدًا.
 *
 * عكس الإبهات كما هو معتمد: اللي اتقال يبهت، واللي لسه
 * هيتقال ظاهر واضح بألوان تجويده ولفظ الجلالة الأحمر،
 * والكلمة الحالية بشريط ذهبي هادئ.
 */
private val PageGold = Color(0xFFB8860B)
private val PageInk = Color(0xFF211A12)
private val PageBurgundy = Color(0xFF7B2231)
private val PageAllahRed = Color(0xFFC62828)

/**
 * طلب أحمد 1.0.24: النقطة السودا بين الكلمات هي الصفر الصغير
 * المستدير (U+06DF) والمستطيل (U+06E0) فوق الحرف الذي لا يُلفظ
 * (زي ألف قالوا۟ الفارقة) في الرسم العثماني، مش سجدة تلاوة.
 * تُخفى من العرض فقط عند الرسم؛ نص الآيات والبيانات وعدّ
 * الحروف والجواهر والبوابة والتجويد كما هي بلا أي تغيير.
 */
private fun hideSilentZero(text: String): String =
    text.filter { it != '\u06DF' && it != '\u06E0' }

private fun pageIsAllahWord(word: String): Boolean {
    val bare = word.filter { it in '\u0621'..'\u064A' || it == '\u0671' }
        .replace('\u0671', '\u0627')
    return bare in setOf(
        "الله", "لله", "بالله", "والله", "فالله", "تالله", "اللهم", "فلله", "ولله",
    )
}

private fun pageTajweedColor(code: Char?, ink: Color): Color = when (code) {
    'm' -> Color(0xFF7B1FA2) // مد 6 لزومًا بنفسجي
    'o' -> Color(0xFFD6336C) // مد واجب وردي
    'p' -> Color(0xFFE67E22) // مد جواز برتقالي
    'n' -> Color(0xFFD99A06) // مد حركتين أصفر
    'g', 'f', 'c', 'i', 'a' -> Color(0xFF1E8449) // إخفاء/غنة أخضر
    'u', 'w', 'd', 'b', 'h', 's', 'l' -> Color(0xFF8A8A8A) // إدغام/لا يُلفظ رمادي
    'q' -> Color(0xFF1E88E5) // قلقلة أزرق
    else -> ink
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
    font: String = "uthmanic",
    extrasReady: Int,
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
    val pageFont = quranFontById(font)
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
    val accent = if (mushafDark) Color(0xFFF3D27A) else PageBurgundy
    val surahStarts = window.filter { it.second == 1 && it != window.first() }

    val (annotated, curWordRange, curAyahStart) = remember(
        window, curSurah, curAyah, curWord, highlightWord, playingReciter,
        doneKeys, listening, extrasReady, mushafDark,
    ) {
        var rangeStart = -1
        var rangeEnd = -1
        var ayahStart = -1
        val text = buildAnnotatedString {
            window.forEach { (s, a) ->
                if (a == 1 && (s to a) != window.first()) append("\n")
                val words = Quran.words(s, a)
                val offset = Quran.basmalaOffset(s, a)
                val isCurrent = s == curSurah && a == curAyah
                val isDone = "$s:$a" in doneKeys ||
                    s < curSurah || (s == curSurah && a < curAyah)
                val tajWords = Quran.tajweedWords(s, a)
                if (isCurrent && ayahStart < 0) ayahStart = length
                if (offset > 0) {
                    withStyle(
                        SpanStyle(color = accent.copy(alpha = 0.92f), fontSize = 0.92.em)
                    ) { append("بِسْمِ ٱللَّهِ ٱلرَّحْمَنِ ٱلرَّحِيمِ\n") }
                }
                words.forEachIndexed { i, word ->
                    if (i < offset) return@forEachIndexed
                    val refIdx = i - offset + 1
                    val read = isDone || (isCurrent && refIdx in 1..curWord)
                    val isNext = isCurrent && (
                        (playingReciter && highlightWord >= 0 && refIdx == highlightWord + 1) ||
                            (!playingReciter && listening && refIdx == curWord + 1)
                        )
                    val alpha = if (read) 0.35f else 1f
                    val segments = tajWords.getOrNull(refIdx - 1)
                    val render: androidx.compose.ui.text.AnnotatedString.Builder.() -> Unit = {
                        when {
                            pageIsAllahWord(word) -> withStyle(
                                SpanStyle(
                                    color = (if (mushafDark) Color(0xFFFF5252) else PageAllahRed)
                                        .copy(alpha = alpha)
                                )
                            ) { append(hideSilentZero(word)) }
                            segments != null -> segments.forEach { (text, code) ->
                                // span على المقطع كاملًا من مصدر البيانات:
                                // الحرف وعلاماته معًا فيتشكل الخط صح
                                val col = if (mushafDark) ink
                                else pageTajweedColor(code, ink)
                                withStyle(SpanStyle(color = col.copy(alpha = alpha))) {
                                    append(hideSilentZero(text))
                                }
                            }
                            else -> withStyle(SpanStyle(color = ink.copy(alpha = alpha))) {
                                append(hideSilentZero(word))
                            }
                        }
                    }
                    val isZoomTarget = isCurrent && refIdx == (
                        if (playingReciter && highlightWord >= 0) highlightWord + 1
                        else (curWord + 1).coerceAtMost(
                            (words.size - offset).coerceAtLeast(1))
                        )
                    if (isZoomTarget) rangeStart = length
                    if (isNext) {
                        withStyle(SpanStyle(background = PageGold.copy(alpha = 0.20f))) {
                            render()
                        }
                    } else render()
                    if (isZoomTarget) rangeEnd = length
                    append(" ")
                }
                withStyle(
                    SpanStyle(
                        color = accent.copy(alpha = if (isDone) 0.35f else 1f),
                        fontSize = 0.72.em,
                    )
                ) { append("﴿${fmt(a)}﴾ ") }
            }
        }
        Triple(text, rangeStart to rangeEnd, ayahStart)
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val maxW = maxWidth
        val maxH = maxHeight
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val headerReserve = if (surahStarts.isNotEmpty()) 92.dp else 0.dp
        // مقاس خط تلقائي يملأ الصفحة بارتفاع سطر 2.2 كامل بلا قص:
        // أكبر مقاس يكفي النص كله داخل الصفحة
        val fontSize = remember(annotated.text, maxW, maxH, shape) {
            var lo = 13f
            var hi = 34f
            val widthPx = with(density) { maxW.toPx() }.toInt()
            val heightPx = with(density) { (maxH - headerReserve).toPx() }
            repeat(9) {
                val mid = (lo + hi) / 2f
                val layout = measurer.measure(
                    annotated,
                    style = TextStyle(
                        fontFamily = pageFont,
                        fontSize = mid.sp,
                        lineHeight = (mid * 2.2f).sp,
                        textAlign = TextAlign.Justify,
                    ),
                    constraints = Constraints(maxWidth = widthPx),
                )
                if (layout.size.height <= heightPx) lo = mid else hi = mid
            }
            lo.sp
        }
        Column(Modifier.fillMaxSize()) {
            surahStarts.forEach { (s, _) ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFF0A6B64), Color(0xFF12A594), Color(0xFF0A6B64))
                            )
                        )
                        .border(1.dp, PageGold.copy(alpha = 0.8f), RoundedCornerShape(10.dp))
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("۞", color = Color(0xFFF3D27A), fontSize = 15.sp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "سورة ${Quran.surah(s).name}",
                        fontFamily = pageFont, fontSize = 19.sp,
                        color = Color(0xFFFFF6DC),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("۞", color = Color(0xFFF3D27A), fontSize = 15.sp)
                }
            }
            // نص القرآن نفسه لا يمر بنظام كلمات الأدمن أبدًا
            var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
            var textTopPx by remember { mutableFloatStateOf(0f) }
            Text(
                annotated,
                fontFamily = pageFont,
                fontSize = fontSize,
                lineHeight = fontSize * 2.2f,
                textAlign = TextAlign.Justify,
                modifier = Modifier.fillMaxWidth()
                    .onPlaced { textTopPx = it.positionInParent().y },
                onTextLayout = { textLayout = it },
            )
            // الهندسة تتحسب بعد كل تركيبة من آخر تخطيط فعلي وموضع
            // النص الحقيقي تحت رؤوس السور، فالزوم يتوجه للآية
            // نفسها من تخطيط الصفحة الحالي
            SideEffect {
                val layout = textLayout ?: return@SideEffect
                // تخطيط قديم ما يتبعتش بهندسة حجم إطار جديد
                // الجديد: العرض/الارتفاع لازم يطابقوا قيود دلوقتي
                val expectedWidthPx = with(density) { maxW.toPx() }
                val expectedHeightPx =
                    with(density) { (maxH - headerReserve).toPx() }
                if (kotlin.math.abs(layout.size.width - expectedWidthPx) > 2f ||
                    layout.size.height > expectedHeightPx + 2f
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
                        rs.coerceIn(0, (annotated.text.length - 1).coerceAtLeast(0))
                    )
                    val lineTop = textTopPx + layout.getLineTop(line)
                    val ayahLine = layout.getLineForOffset(
                        curAyahStart.coerceIn(
                            0, (annotated.text.length - 1).coerceAtLeast(0)
                        )
                    )
                    val ayahTop = if (curAyahStart >= 0) {
                        textTopPx + layout.getLineTop(ayahLine)
                    } else lineTop
                    val lineBottom = textTopPx + layout.getLineBottom(line)
                    onCurrentWordGeometry(cx, cy, lineTop, ayahTop, lineBottom)
                }
            }
        }
    }
}
