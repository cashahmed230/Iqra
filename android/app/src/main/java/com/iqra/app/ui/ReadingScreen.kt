package com.iqra.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.iqra.app.AppState
import com.iqra.app.data.Api
import com.iqra.app.data.ApiException
import com.iqra.app.data.Quran
import com.iqra.app.data.RECITERS
import com.iqra.app.data.fmt
import com.iqra.app.data.reciterName
import com.iqra.app.data.strOf
import com.iqra.app.audio.FallbackRecognizer
import com.iqra.app.audio.GateAyah
import com.iqra.app.audio.GateCandidate
import com.iqra.app.audio.GateChecker
import com.iqra.app.audio.GateDecision
import com.iqra.app.audio.GatePosition
import com.iqra.app.audio.GateWord
import com.iqra.app.audio.StrictReadingGate
import dev.tilawa.TilawaEvent
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.UUID

private enum class ReadPhase { IDLE, PREPARING, LISTENING }

private const val REVIEW_DELAY_MS = 3_500L

private data class AyahRef(val surah: Int, val ayah: Int) {
    val key: String get() = "$surah:$ayah"
}

private data class CompletedAyah(
    val ref: AyahRef,
    val attemptId: Long,
    val startedAt: Long,
    val finishedAt: Long,
    val body: JSONObject,
    val correctLetters: Int,
)

private val Gold = Color(0xFFB8860B)
private val MushafPaper = Color(0xFFFFF8E7)
private val MushafPaperDeep = Color(0xFFFFF0CC)
private val MushafInk = Color(0xFF211A12)
private val Burgundy = Color(0xFF7B2231)


private val MaddRed = Color(0xFFC0392B)

/** لفظ الجلالة بالأحمر كما في المصحف الملوّن */
private fun isAllahWord(word: String): Boolean {
    val bare = word.filter { it in '\u0621'..'\u064A' || it == '\u0671' }
        .replace('\u0671', '\u0627')
    return bare in setOf(
        "الله", "لله", "بالله", "والله", "فالله", "تالله", "اللهم", "فلله", "ولله",
    )
}

private val AllahRed = Color(0xFFC62828)

/** ألوان قواعد التجويد بمفتاح صورة المصحف المرجعية اللي بعتها أحمد */
private fun tajweedColor(code: Char?, ink: Color): Color = when (code) {
    'm' -> Color(0xFF7B1FA2) // مد 6 حركات لزومًا: بنفسجي
    'o' -> Color(0xFFD6336C) // مد واجب 4 أو 5: وردي
    'p' -> Color(0xFFE67E22) // مد 2 أو 4 أو 6: برتقالي
    'n' -> Color(0xFFD99A06) // مد حركتين: أصفر
    'g', 'f', 'c', 'i', 'a' -> Color(0xFF1E8449) // إخفاء ومواقع الغنة: أخضر
    'u', 'w', 'd', 'b', 'h', 's', 'l' -> Color(0xFF8A8A8A) // إدغام بلا غنة وما لا يُلفظ: رمادي
    'q' -> Color(0xFF1E88E5) // قلقلة: أزرق
    else -> ink
}

private val GhunnahGreen = Color(0xFF1E8449)
private val QalqalahBlue = Color(0xFF2456A6)

/**
 * تلوين تجويد تقريبي زي المصحف الملوّن:
 * أحمر للمدود، عنابي لعلامات الوقف، أخضر للغنة، أزرق للقلقلة.
 * alpha بيتحكم في بهتان الكلمة بعد ما تتقال.
 */
private fun androidx.compose.ui.text.AnnotatedString.Builder.appendTajweedWord(
    word: String, ink: Color, alpha: Float, mistake: Boolean,
) {
    var prevBase = ' '
    for (c in word) {
        if (c in setOf('\u0670','\u06E5','\u06E6','\u06E8')) continue // شرطة زيادة مخفية بعرض أحمد 1.0.22
        // اللون على الحرف الأساسي فقط؛ علامات التشكيل الصغيرة تفضل
        // بلون الحبر حتى لا تظهر علامات برتقالية شاذة فوق الحروف
        val isBase = c in '\u0621'..'\u064A' || c == '\u0671'
        val color = when {
            mistake -> Burgundy
            !isBase -> ink
            c == '\u0622' -> Color(0xFFE67E22) // ألف مد
            else -> ink
        }
        withStyle(
            SpanStyle(
                color = color.copy(alpha = alpha),
                textDecoration = if (mistake) TextDecoration.Underline else null,
            )
        ) { append(c.toString()) }
        if (c in '\u0621'..'\u064A' || c == '\u0671') prevBase = c
    }
}

/**
 * قراءة بضغطة واحدة: جلسة Tilawa مستمرة على مقطع كامل ظاهر كصفحة مصحف،
 * اللي لسه هيتقال ظاهر بألوانه واللي اتقال يبهت، انتقال تلقائي بين الآيات،
 * وكل آية مكتملة بتتبعت للخادم في الخلفية والجواهر تتضاف لوحدها.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ReadingScreen(state: AppState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // معالجة أحداث التلاوة وبوابة الكلمات على خيط خلفي واحد بالترتيب
    val eventDispatcher = remember {
        kotlinx.coroutines.Dispatchers.Default.limitedParallelism(1)
    }
    val me = state.me

    var phase by remember { mutableStateOf(ReadPhase.IDLE) }
    var statusText by remember { mutableStateOf("") }
    var curSurah by remember { mutableIntStateOf(me?.surah ?: 1) }
    var curAyah by remember { mutableIntStateOf(me?.ayah ?: 1) }
    var curWord by remember { mutableIntStateOf(0) }
    var windowStart by remember { mutableStateOf(AyahRef(me?.surah ?: 1, me?.ayah ?: 1)) }
    var doneAyahs by remember { mutableStateOf<Set<String>>(emptySet()) }
    var gate by remember { mutableStateOf<StrictReadingGate?>(null) }
    var nextAttemptId by remember { mutableLongStateOf(1L) }
    var curLetters by remember { mutableIntStateOf(0) }
    var playingReciter by remember { mutableStateOf(false) }
    var listenJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var listenGen by remember { mutableIntStateOf(0) }
    // كلمة التظليل أثناء سماع الشيخ فقط (-1 = لا سماع). لا علاقة لها
    // بمؤشر القراءة curWord ولا بالبوابة ولا بالجواهر.
    var listenHighlightWord by remember { mutableIntStateOf(-1) }
    var reciterMenu by remember { mutableStateOf(false) }
    var sessionBroken by remember { mutableStateOf(false) }
    var lowAudio by remember { mutableStateOf(false) }
    var dbSessionId by remember { mutableStateOf(-1L) }
    var fallback by remember { mutableStateOf<FallbackRecognizer?>(null) }
    var segmentEnd by remember { mutableStateOf(AyahRef(1, 1)) }

    val ayahStart = remember { mutableMapOf<String, Long>() }
    val nonceCache = remember { mutableMapOf<String, Pair<String?, Int>>() }
    val submitQueue = remember { Channel<CompletedAyah>(Channel.UNLIMITED) }
    val attemptByRef = remember { mutableMapOf<String, Long>() }
    val completedByRef = remember { mutableMapOf<String, CompletedAyah>() }
    val cancelledAttempts = remember { mutableSetOf<Long>() }
    val screenWidthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val mushafFontSize = when {
        screenWidthDp < 340 -> 23.sp
        screenWidthDp > 600 -> 30.sp
        else -> 27.sp
    }

    fun linearIndex(surah: Int, ayah: Int): Int {
        var idx = ayah
        for (s in 1 until surah) idx += Quran.ayahCount(s)
        return idx
    }

    fun refWordCount(ref: AyahRef): Int =
        (Quran.words(ref.surah, ref.ayah).size - Quran.basmalaOffset(ref.surah, ref.ayah))
            .coerceAtLeast(1)

    val curRef = AyahRef(curSurah, curAyah)

    fun newGate(from: AyahRef): StrictReadingGate {
        val specs = mutableListOf<GateAyah>()
        var ref = from
        repeat(600) {
            specs.add(GateAyah(ref.surah, ref.ayah, refWordCount(ref)))
            val (ns, na, _) = Quran.nextPosition(ref.surah, ref.ayah, 1)
            ref = AyahRef(ns, na)
        }
        return StrictReadingGate(specs, GateAyah(from.surah, from.ayah, refWordCount(from)))
    }

    fun syncFromGate() {
        val g = gate ?: return
        val cur = g.currentAyah
        val changedAyah = cur.surah != curSurah || cur.ayah != curAyah
        curSurah = cur.surah
        curAyah = cur.ayah
                curWord = g.acceptedWords
        if (changedAyah && curWord == 0) {
            ayahStart[AyahRef(cur.surah, cur.ayah).key] = System.currentTimeMillis()
        }
    }

    // مزامنة الموضع من الخادم وإحنا واقفين (مش أثناء القراءة)
    LaunchedEffect(me?.surah, me?.ayah, me?.khatma, state.quranReady) {
        val m = state.me ?: return@LaunchedEffect
        if (!state.quranReady) return@LaunchedEffect
        if (phase == ReadPhase.IDLE &&
            linearIndex(m.surah, m.ayah) >= linearIndex(curSurah, curAyah)
        ) {
            curSurah = m.surah; curAyah = m.ayah; curWord = 0
            windowStart = AyahRef(m.surah, m.ayah)
            // بناء البوابة (600 آية) عن الخيط الرئيسي
            gate = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                newGate(windowStart)
            }
        }
    }

    // صفحة المصحف كاملة زي المطبوع: كل آيات الصفحة اللي فيها الموضع
    val window: List<AyahRef> = remember(windowStart, state.extrasReady) {
        val page = Quran.pageAyahs(windowStart.surah, windowStart.ayah)
            .map { AyahRef(it.first, it.second) }
        if (page.size > 1) page else {
            val list = mutableListOf<AyahRef>()
            var ref = windowStart
            var words = 0
            while (list.size < 12 && words < 150) {
                list.add(ref)
                words += Quran.words(ref.surah, ref.ayah).size
                val (ns, na, _) = Quran.nextPosition(ref.surah, ref.ayah, 1)
                ref = AyahRef(ns, na)
            }
            list
        }
    }

    // لو الموضع الحالي خرج من النافذة، حرّك النافذة وراه
    LaunchedEffect(curSurah, curAyah) {
        if (curRef !in window) windowStart = curRef
    }


    suspend fun prefetchNonce(ref: AyahRef) {
        if (nonceCache.containsKey(ref.key)) return
        runCatching {
            val next = Api.readingNext()
            if (next.optInt("surah", ref.surah) == ref.surah &&
                next.optInt("ayah", ref.ayah) == ref.ayah
            ) {
                nonceCache[ref.key] = next.strOf("nonce").ifBlank { null } to
                    next.optInt("letters", 0)
                if (ref == curRef) curLetters = next.optInt("letters", 0)
            }
        }
    }

    LaunchedEffect(curSurah, curAyah) {
        curLetters = nonceCache[curRef.key]?.second ?: 0
        if (state.loggedIn) prefetchNonce(curRef)
    }

    // تجهيز صوت الآية الحالية والتالية في الخلفية (نسخة خفيفة + كاش)
    // عشان «اسمع الآية» يبدأ لحظيًا وبلا انتظار تحميل (دراسة 04)
    LaunchedEffect(curSurah, curAyah, state.reciter) {
        state.reciterPlayer.prefetch(state.reciter, curSurah, curAyah)
        val (ns, na, _) = Quran.nextPosition(curSurah, curAyah, 1)
        state.reciterPlayer.prefetch(state.reciter, ns, na)
    }

    fun enqueueCompleted(ref: AyahRef) {
        if (ref.key in doneAyahs) return
        doneAyahs = doneAyahs + ref.key
        val attemptId = nextAttemptId++
        attemptByRef[ref.key] = attemptId
        val started = ayahStart[ref.key] ?: System.currentTimeMillis()
        val finished = System.currentTimeMillis()
        val (nonce, serverLetters) = nonceCache[ref.key] ?: (null to 0)
        val totalLetters = if (serverLetters > 0) serverLetters
        else Quran.ayahLetters(ref.surah, ref.ayah) -
            if (Quran.basmalaOffset(ref.surah, ref.ayah) > 0)
                Quran.lettersOf("بسم الله الرحمن الرحيم") else 0
        val correct = totalLetters.coerceAtLeast(0)
        val duration = (finished - started).coerceAtLeast(1)
        val body = JSONObject()
            .put("nonce", nonce ?: JSONObject.NULL)
            .put("surah", ref.surah)
            .put("ayah", ref.ayah)
            .put("accuracy", 1.0)
            .put("duration_ms", maxOf(duration, totalLetters * 55L))
            .put("correct_letters", correct)
            .put("idempotency_key", UUID.randomUUID().toString())
            .put("device_id", state.store.deviceId)
        // كتابة مسبقة على القرص + تقدم محلي فوري: الخروج أو قتل التطبيق
        // في أي لحظة لا يضيع الآية ولا يرجع بالموضع للبداية.
        state.store.addPending(body)
        state.pendingCount = state.store.pendingCompletions().size
        state.localAdvance(ref.surah, ref.ayah, state.me?.khatma ?: 1, correct.toLong())
        // الجواهر تطير لحظة الإتمام المحلي لليمين نحو العدّاد،
        // لا بعد مراجعة/رد الشبكة
        state.gemBurst++
        val completed = CompletedAyah(ref, attemptId, started, finished, body, correct)
        completedByRef[ref.key] = completed
        submitQueue.trySend(completed)
    }

    /**
     * إبطال آيات متعددة دفعة واحدة: تراجع مجمّع واحد لأول آية مبطلة
     * بمجموع جواهرها وختمتها الصحيحة وكل المخازن، بدل تراجع لكل آية
     * كان يترك الموضع عند آخر آية مبطلة لا أولها.
     */
    fun invalidateCompletedBatch(refs: List<AyahRef>) {
        if (refs.isEmpty()) return
        val sorted = refs.sortedBy { linearIndex(it.surah, it.ayah) }
        var gems = 0L
        for (ref in sorted) {
            attemptByRef.remove(ref.key)?.let { cancelledAttempts.add(it) }
            completedByRef.remove(ref.key)?.let { c ->
                state.store.removePending(c.body.optString("idempotency_key"))
                gems += c.correctLetters.toLong()
            }
        }
        doneAyahs = doneAyahs - sorted.map { it.key }.toSet()
        state.pendingCount = state.store.pendingCompletions().size
        val first = sorted.first()
        // عبور حد ختمة داخل الدفعة (الناس -> الفاتحة) ينقص الختمة واحدًا
        val crossedKhatma = sorted.zipWithNext().any { (a, b) ->
            linearIndex(b.surah, b.ayah) < linearIndex(a.surah, a.ayah)
        } || (first.surah == 114 && sorted.any { it.surah == 1 })
        val khatma = ((state.me?.khatma ?: 1) - if (crossedKhatma) 1 else 0)
            .coerceAtLeast(1)
        state.localRevertBatch(first.surah, first.ayah, khatma, gems)
        ayahStart[first.key] = System.currentTimeMillis()
    }

    /**
     * قرار البوابة يتحول لحركة بصرية فقط عند الغلط: كلمات الآية ترجع ظاهرة واضحة (لم تُقرأ)
     * من أولها، بلا نص جديد وبلا اهتزاز وبلا منبثق. الإتمام النظيف
     * يروح لطابور الخلفية والقارئ مكمل والميكروفون شغال.
     */
    fun applyGateDecision(decision: GateDecision) {
        invalidateCompletedBatch(decision.invalidated.map { AyahRef(it.surah, it.ayah) })
        decision.completed.forEach { enqueueCompleted(AyahRef(it.surah, it.ayah)) }
        syncFromGate()
        decision.resetAyah?.let { reset ->
            val ref = AyahRef(reset.surah, reset.ayah)
            windowStart = ref
            ayahStart[ref.key] = System.currentTimeMillis()
        }
    }

    fun breakSession(message: String) {
        listenGen++
        listenJob?.cancel(); listenJob = null
        if (playingReciter) { state.reciterPlayer.stop(); playingReciter = false }
        listenHighlightWord = -1
        sessionBroken = true
        state.tilawa.stopSession()
        phase = ReadPhase.IDLE
        state.readingActive = false
        curWord = 0
        gate = null
        statusText = message
        scope.launch {
            state.refreshMe()
            val m = state.me
            if (m != null) {
                curSurah = m.surah; curAyah = m.ayah
                windowStart = AyahRef(m.surah, m.ayah)
                gate = kotlinx.coroutines.withContext(
                    kotlinx.coroutines.Dispatchers.Default
                ) { newGate(windowStart) }
            }
        }
    }

    // عامل إرسال في الخلفية: مراجعة قصيرة الأول عشان Checker المؤكد
    // يقدر يلغي الإتمام قبل الجواهر، وبعدين آية آية بالترتيب من غير تعطيل.
    LaunchedEffect(Unit) {
        for (c in submitQueue) {
            val reviewDelay = (c.finishedAt + REVIEW_DELAY_MS - System.currentTimeMillis())
                .coerceAtLeast(0L)
            if (reviewDelay > 0) delay(reviewDelay)
            if (c.attemptId in cancelledAttempts) {
                cancelledAttempts.remove(c.attemptId)
                continue
            }
            if (sessionBroken) continue
            gate?.markFinalized(GateAyah(c.ref.surah, c.ref.ayah, refWordCount(c.ref)))
            // الجسم مكتوب على القرص من لحظة الإتمام؛ نكمل nonce لو ناقص
            val body = c.body
            if (body.isNull("nonce")) {
                prefetchNonce(c.ref)
                nonceCache[c.ref.key]?.first?.let { body.put("nonce", it) }
            }
            try {
                val res = Api.readingComplete(body)
                state.store.removePending(body.optString("idempotency_key"))
                state.pendingCount = state.store.pendingCompletions().size
                state.applyCompleteResponse(res)
                val (ns, na, _) = Quran.nextPosition(c.ref.surah, c.ref.ayah, 1)
                prefetchNonce(AyahRef(ns, na))
            } catch (e: ApiException) {
                // الشبكة لا تعطل القراءة: الإتمام محفوظ أصلًا للمزامنة،
                // والموضع والجواهر تقدموا محليًا من لحظة الإتمام.
                state.pendingCount = state.store.pendingCompletions().size
            }
        }
    }

    // حسم بالمهلة أثناء الجلسة: تقدم متجمع/شبهات Checker لا تحبس إتمامات
    LaunchedEffect(phase) {
        while (phase == ReadPhase.LISTENING) {
            delay(1_000)
            val g = gate ?: continue
            scope.launch(eventDispatcher) {
                applyGateDecision(g.tick(System.currentTimeMillis()))
            }
        }
    }

    fun dev.tilawa.WordRef.toGateWord() = GateWord(surah, ayah, word)

    fun onPosition(event: TilawaEvent.Position) {
        // صوت القارئ لا يُحسب قراءة أبدًا
        if (playingReciter || phase != ReadPhase.LISTENING || sessionBroken) return
        val g = gate ?: return
        // اختر المرشح اللي مداه يغطي موضعنا الحالي، مش أول مرشح وخلاص:
        // مرشح قافز في القائمة لا يلغي مرشحًا صحيحًا متسلسلًا.
        val cand = event.observed.minByOrNull { c ->
            val end = linearIndex(c.word.surah, c.word.ayah) * 1000 + c.word.word
            val cur = linearIndex(curSurah, curAyah) * 1000 + curWord + 1
            kotlin.math.abs(end - cur)
        } ?: event.observed.firstOrNull()
        val decision = g.onPosition(
            GatePosition(
                timeMs = event.timeMs,
                state = event.state,
                expected = event.expected?.toGateWord(),
                candidate = cand?.let {
                    GateCandidate(
                        word = it.word.toGateWord(),
                        spanStart = it.spanStart.toGateWord(),
                        spanEnd = it.spanEnd.toGateWord(),
                        confidence = it.confidence,
                        per = it.per,
                    )
                },
                hold = event.hold,
                spanHold = event.spanHold,
                relocatedTo = event.relocated?.second?.toGateWord(),
                withdrawn = event.withdrawn.map { it.toGateWord() },
            )
        )
        // جودة صوت واطية: نقطة كهرمانية هادئة جنب الميكروفون، بلا كلام
        cand?.let { lowAudio = it.confidence in 0.0..0.45 || it.per > 0.45 }
        // القفز المرفوض لا يغير شيئًا بصريًا ولا يكتب كلامًا: المؤشر واقف
        // عند الكلمة اللي عليها الدور لحد ما تتقال صح بالترتيب.
        applyGateDecision(decision)
    }

    fun onChecker(event: TilawaEvent.Checker) {
        if (playingReciter) return
        // تصنيف خطأ متوقع/منطوق يُسجل محليًا: زيادة/نقص/تغيير/حروف
        state.db.recordError(
            state.me?.username ?: "", event.location.surah,
            event.location.ayah, event.location.word,
            event.errorClass, event.state,
        )
        if (phase != ReadPhase.LISTENING || sessionBroken) return
        val g = gate ?: return
        applyGateDecision(
            g.onChecker(
                GateChecker(
                    id = event.id,
                    state = event.state,
                    errorClass = event.errorClass,
                    location = event.location.toGateWord(),
                    due = event.due,
                    timeMs = System.currentTimeMillis(),
                    confidence = event.confidence,
                )
            )
        )
    }

    fun startSegment(from: AyahRef) {
        // مقطع أطول يقلل قلب الجلسة؛ البوابة نفسها لا تعتمد على طول المقطع.
        val endAyah = minOf(Quran.ayahCount(from.surah), from.ayah + 39)
        segmentEnd = AyahRef(from.surah, endAyah)
        scope.launch {
            runCatching {
                state.tilawa.startPassage(
                    scope = scope,
                    surah = from.surah,
                    fromAyah = from.ayah,
                    toAyah = endAyah,
                    onPosition = { event -> scope.launch(eventDispatcher) { onPosition(event) } },
                    onChecker = { event -> scope.launch(eventDispatcher) { onChecker(event) } },
                    onError = { msg -> scope.launch { breakSession(msg) } },
                )
            }.onFailure {
                breakSession("معرفناش نشغّل محرك التلاوة. اتأكد من النت أول مرة ومن إذن الميكروفون، وحاول تاني")
            }
        }
    }

    // قلب النافذة/المقطع تلقائيًا والجلسة شغالة: أول ما الموضع يخرج من
    // النافذة الظاهرة تتقلب، وأول ما يخرج من مقطع Tilawa يبدأ مقطع جديد
    // من نفس الموضع من غير ما القارئ يدوس حاجة.
    LaunchedEffect(curSurah, curAyah, phase) {
        if (phase != ReadPhase.LISTENING) return@LaunchedEffect
        if (curRef !in window) windowStart = curRef
        if (curSurah != segmentEnd.surah || curAyah > segmentEnd.ayah) {
            startSegment(curRef)
        }
    }


    // محرك احتياطي: مطابقة متوقع مقابل منطوق كلمة كلمة بالترتيب داخل
    // نفس البوابة الصارمة؛ كلمة لم تُقل لا تُتجاوز أبدًا.
    fun normalizeWord(w: String): String = w
        .filter { it in '\u0621'..'\u064A' || it == '\u0671' }
        .replace('\u0671', '\u0627').replace('\u0622', '\u0627')
        .replace('\u0623', '\u0627').replace('\u0625', '\u0627')
        .replace('\u0629', '\u0647').replace('\u0649', '\u064A')
        .replace('\u0624', '\u0648').replace('\u0626', '\u064A')

    fun wordMatches(spoken: String, expected: String): Boolean {
        val a = normalizeWord(spoken)
        val b = normalizeWord(expected)
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        // مسافة تحرير 1 لكلمات أطول من 3 حروف (تسامح صوتي بلا تجويد)
        if (b.length <= 3) return false
        var diff = 0
        val n = minOf(a.length, b.length)
        for (i in 0 until n) if (a[i] != b[i]) diff++
        return diff + kotlin.math.abs(a.length - b.length) <= 1
    }

    fun onFallbackWords(words: List<String>) {
        if (playingReciter || phase != ReadPhase.LISTENING) return
        val g = gate ?: return
        for (spoken in words) {
            val ref = AyahRef(curSurah, curAyah)
            val offset = Quran.basmalaOffset(ref.surah, ref.ayah)
            val expected = Quran.words(ref.surah, ref.ayah)
                .getOrNull(offset + curWord) ?: break
            if (!wordMatches(spoken, expected)) continue
            val wordRef = GateWord(ref.surah, ref.ayah, curWord + 1)
            applyGateDecision(
                g.onPosition(
                    GatePosition(
                        timeMs = System.currentTimeMillis(),
                        state = "locked",
                        expected = wordRef,
                        candidate = GateCandidate(wordRef, wordRef, wordRef),
                    )
                )
            )
        }
    }

    fun startFallbackSession() {
        gate = gate ?: newGate(curRef)
        doneAyahs = emptySet()
        attemptByRef.clear()
        curWord = 0
        ayahStart[curRef.key] = System.currentTimeMillis()
        dbSessionId = state.db.startSession(state.me?.username ?: "", curSurah, curAyah)
        val fb = FallbackRecognizer(
            context,
            onWords = { words -> scope.launch(eventDispatcher) { onFallbackWords(words) } },
            onUnavailable = {
                phase = ReadPhase.IDLE
                state.readingActive = false
                statusText = "معرفناش نشغّل محرك التلاوة. اتأكد من النت أول مرة ومن إذن الميكروفون، وحاول تاني"
            },
        )
        fallback = fb
        if (fb.start()) {
            phase = ReadPhase.LISTENING
            state.readingActive = true
            statusText = ""
        }
    }

    fun startSession() {
        listenGen++
        listenJob?.cancel(); listenJob = null
        if (playingReciter) {
            state.reciterPlayer.stop(); playingReciter = false
        }
        sessionBroken = false
        scope.launch {
            phase = ReadPhase.PREPARING
            statusText = "بنجهز محرك التلاوة…"
            try {
                while (!state.quranReady) delay(50)
                // مهلة قصوى: لو التجهيز علّق لأي سبب نشتغل بالاحتياطي
                // تلقائيًا بدل تعليق صامت، والتجهيز يكمل في الخلفية
                // للجلسة اللي بعدها. التقدم ظاهر في مكانه طول الوقت.
                val ready = withTimeoutOrNull(45_000L) {
                    state.tilawa.ensureReady { msg -> statusText = msg }
                    true
                }
                if (ready == null) throw IllegalStateException("tilawa timeout")
                prefetchNonce(curRef)
                gate = kotlinx.coroutines.withContext(
                    kotlinx.coroutines.Dispatchers.Default
                ) { newGate(curRef) }
                doneAyahs = emptySet()
                attemptByRef.clear()
                curWord = 0
                ayahStart[curRef.key] = System.currentTimeMillis()
                dbSessionId = state.db.startSession(
                    state.me?.username ?: "", curSurah, curAyah,
                )
                startSegment(curRef)
                phase = ReadPhase.LISTENING
                state.readingActive = true
                statusText = ""
            } catch (e: Exception) {
                // Tilawa تعذر: محرك احتياطي بنفس البوابة الصارمة
                startFallbackSession()
            }
        }
    }

    fun stopSession() {
        listenGen++
        listenJob?.cancel(); listenJob = null
        if (playingReciter) { state.reciterPlayer.stop(); playingReciter = false }
        fallback?.stop()
        fallback = null
        scope.launch {
            val sessionMistakes = runCatching { state.tilawa.finish() }.getOrDefault(emptyList())
            phase = ReadPhase.IDLE
            val g = gate
            if (g != null) {
                // أخطاء مؤكدة نهائية تمنع الإتمام وتعيد الآية بصريًا،
                // وبعدها الشبهات غير المؤكدة لا تحبس آية كاملة بالترتيب.
                sessionMistakes.forEach { event ->
                    applyGateDecision(
                        g.onChecker(
                            GateChecker(
                                id = event.id,
                                state = event.state,
                                errorClass = event.errorClass,
                                location = event.location.toGateWord(),
                                due = event.due,
                                timeMs = System.currentTimeMillis(),
                                confidence = event.confidence,
                            )
                        )
                    )
                }
                applyGateDecision(g.finish())
            }
            state.db.endSession(dbSessionId, curSurah, curAyah, doneAyahs.size)
            dbSessionId = -1L
            curWord = 0
            windowStart = AyahRef(curSurah, curAyah)
            state.readingActive = false
            statusText = ""
        }
    }

    fun resumeAfterReciter() {
        if (phase != ReadPhase.LISTENING) return
        fallback?.resume()
        // استئناف فوري على نفس جلسة Tilawa الحية (ذيل كتم 400ms داخلها)
        runCatching { state.tilawa.resumeListening() }
    }

    /**
     * سماع جنب الميكروفون: أثناء الجلسة يقرأ الشيخ من أول الكلمة اللي
     * المستخدم واقف عندها ويكمل لحد آخر الآية بالظبط، مش كلمة ويقف.
     * المستخدم يقدر يوقف بإيده وقت ما يحب عشان يقرأ هو. التعرف
     * مكتوم تمامًا طول صوت الشيخ ويستأنف فورًا عند انتهائه أو إيقافه
     * يدويًا، وصوته لا يُحسب قراءة ولا جواهر ولا يحرّك المؤشر.
     * التظليل يمشي مع كلمات الشيخ تقريبيًا. خارج الجلسة أو بضغطة
     * مطولة: الآية كاملة من أولها.
     */
    fun toggleListen(fullAyah: Boolean = false) {
        if (playingReciter) {
            // إيقاف يدوي: إلغاء مهمة السماع المعلّقة وتصفير العلم تزامنيًا
            // واستئناف التعرف فورًا على نفس الجلسة
            listenGen++
            listenJob?.cancel(); listenJob = null
            state.reciterPlayer.stop(); playingReciter = false
            listenHighlightWord = -1
            resumeAfterReciter()
            return
        }
        val gen = ++listenGen
        playingReciter = true // حراسة تزامنية فورية قبل أي صوت أو تعليق
        if (phase == ReadPhase.LISTENING) {
            runCatching { state.tilawa.pauseListening() }
            fallback?.pause()
        }
        listenJob = scope.launch {
            val fromCursor = phase == ReadPhase.LISTENING && !fullAyah
            val finishListen = {
                if (gen == listenGen) {
                    playingReciter = false
                    listenJob = null
                    listenHighlightWord = -1
                    resumeAfterReciter()
                }
            }
            val ok = if (fromCursor) {
                val offset = Quran.basmalaOffset(curSurah, curAyah)
                val words = Quran.words(curSurah, curAyah).drop(offset)
                val idx = curWord.coerceIn(0, (words.size - 1).coerceAtLeast(0))
                listenHighlightWord = (idx - 1).coerceAtLeast(0)
                state.reciterPlayer.playFromWord(
                    state.reciter, curSurah, curAyah, idx,
                    words.map { w -> w.count { it in '\u0621'..'\u064A' } },
                    onWord = { word ->
                        if (gen == listenGen) {
                            scope.launch { listenHighlightWord = word }
                        }
                    },
                    onDone = { scope.launch { finishListen() } },
                )
            } else state.reciterPlayer.play(state.reciter, curSurah, curAyah) {
                scope.launch { finishListen() }
            }
            if (!ok && gen == listenGen) {
                playingReciter = false
                listenJob = null
                listenHighlightWord = -1
                statusText = "معرفناش نشغّل الصوت، اتأكد من النت أول مرة"
                resumeAfterReciter()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            listenJob?.cancel()
            state.tilawa.stopSession()
            state.reciterPlayer.stop()
            state.readingActive = false
        }
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startSession()
        else statusText = "لازم تسمح بالميكروفون عشان نسمع قراءتك"
    }

    // ===== صفحة مصحف كاملة تملأ الشاشة، كروم minimal، زرار ميكروفون صغير عائم =====
    val pageInfo = remember(curSurah, curAyah, state.extrasReady) {
        Quran.pageInfoOf(curSurah, curAyah)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // مقاسات واسعة بروح الكتاب (دراسة 02/06): على التابلت/العرضي
        // الصفحة تتمركز بعرض كتاب محدود بدل التمدد؛ الموبايل كما هو
        val bookWidth = when {
            maxWidth >= 840.dp -> 720.dp
            maxWidth >= 600.dp -> 640.dp
            else -> maxWidth
        }
        Column(
            Modifier.fillMaxSize().width(bookWidth)
                .align(Alignment.Center)
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            // إطار الصفحة
            Box(
                Modifier.weight(1f).fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            if (state.mushafDark)
                                listOf(Color(0xFF111111), Color.Black, Color(0xFF0A0A0A))
                            else listOf(Color(0xFFFFFCF2), MushafPaper, MushafPaperDeep)
                        )
                    )
                    .border(2.dp, Color(0xFF0E7C74), RoundedCornerShape(18.dp))
                    .padding(5.dp)
                    .border(1.dp, Gold.copy(alpha = 0.85f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Column(Modifier.fillMaxSize()) {
                    // رأس الصفحة: سورة | ۞ | جزء
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            Quran.surah(window.first().surah).name,
                            fontFamily = quranFontFor(state.shape), fontSize = 15.sp, color = if (state.mushafDark) Color(0xFFF3D27A) else Burgundy,
                        )
                        Text("۞", color = Gold, fontSize = 14.sp)
                        Text(
                            pageInfo?.let { "الجزء ${fmt(it.second)}" } ?: "",
                            fontFamily = quranFontFor(state.shape), fontSize = 15.sp, color = if (state.mushafDark) Color(0xFFF3D27A) else Burgundy,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Box(
                        Modifier.fillMaxWidth().height(1.dp)
                            .background(Gold.copy(alpha = 0.55f))
                    )
                    // صفحة المحرك الحقيقية 15 سطرًا؛ النص تحتها احتياطي فوري
                    // لا تصفير مع كل صفحة: الصفحة السابقة تفضل ظاهرة حتى
                    // تجهز التالية، فلا وميض نص احتياطي عند القلب
                    var engineReady by remember { mutableStateOf(false) }
                    Box(Modifier.then(if (engineReady) Modifier.weight(1f) else Modifier.height(0.dp)).fillMaxWidth()) {
                        pageInfo?.first?.let { pageNo ->
                            MushafEnginePage(
                                pageNo = pageNo,
                                curSurah = curSurah,
                                curAyah = curAyah,
                                curWord = curWord,
                                listening = phase == ReadPhase.LISTENING || playingReciter,
                                highlightWord = if (playingReciter) listenHighlightWord else -1,
                                mushafDark = state.mushafDark,
                                modifier = Modifier.fillMaxSize(),
                                onReady = { engineReady = it },
                            )
                        }
                    }
                    if (!engineReady) BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val maxW = maxWidth
                        val maxH = maxHeight
                        // خرطوشات السور التي تبدأ داخل الصفحة
                        val surahStarts = window.filter { it.ayah == 1 }
                        val annotated = remember(
                            window, curSurah, curAyah, curWord, listenHighlightWord, playingReciter, doneAyahs, phase,
                            state.extrasReady, state.mushafDark,
                        ) {
                            buildAnnotatedString {
                                window.forEach { ref ->
                                    if (ref.ayah == 1 && ref != window.first()) append("\n")
                                    val words = Quran.words(ref.surah, ref.ayah)
                                    val offset = Quran.basmalaOffset(ref.surah, ref.ayah)
                                    val isCurrent = ref == curRef
                                    val isDone = ref.key in doneAyahs ||
                                        linearIndex(ref.surah, ref.ayah) <
                                        linearIndex(curSurah, curAyah)
                                    val tajWords = Quran.tajweedWords(ref.surah, ref.ayah)
                                    if (offset > 0) {
                                        // البسملة فوق لوحدها في سطر مستقل،
                                        // ولا تُحسب من الحروف ولا الجواهر
                                        withStyle(
                                            SpanStyle(
                                                color = (if (state.mushafDark) Color(0xFFF3D27A) else Burgundy).copy(alpha = 0.92f),
                                                fontSize = 0.92.em,
                                            )
                                        ) { append("بِسْمِ ٱللَّهِ ٱلرَّحْمَنِ ٱلرَّحِيمِ\n") }
                                    }
                                    words.forEachIndexed { i, word ->
                                        if (i < offset) return@forEachIndexed
                                        val refIdx = i - offset + 1
                                        val isBasmala = i < offset
                                        val read = isDone ||
                                            (isCurrent && !isBasmala && refIdx in 1..curWord) ||
                                            (isCurrent && isBasmala && curWord > 0)
                                        val isNext = isCurrent && !isBasmala &&
                                            ((playingReciter && listenHighlightWord >= 0 &&
                                                refIdx == listenHighlightWord + 1) ||
                                                (!playingReciter && refIdx == curWord + 1 &&
                                                    phase == ReadPhase.LISTENING))
                                        // عكس الإبهات: اللي اتقال يبهت، واللي
                                        // لسه هيتقال ظاهر واضح بألوان تجويده
                                        val alpha = if (read) 0.35f else 1f
                                        val segments =
                                            if (!isBasmala) tajWords.getOrNull(refIdx - 1)
                                            else null
                                        val allah = isAllahWord(word)
                                        val render: androidx.compose.ui.text.AnnotatedString.Builder.() -> Unit = {
                                            if (allah) {
                                                withStyle(SpanStyle(color = (if (state.mushafDark) Color(0xFFFF5252) else AllahRed).copy(alpha = alpha))) {
                                                    append(word.filterNot { it in setOf('\u0670','\u06E5','\u06E6','\u06E8') })
                                                }
                                            } else if (segments != null) {
                                                segments.forEach { (text, code) ->
                                                    // الحرف الأساسي يتلون، وعلامات
                                                    // التشكيل تفضل بلون الحبر
                                                    text.forEach { c ->
                                                        if (c in setOf('\u0670','\u06E5','\u06E6','\u06E8')) return@forEach // شرطة زيادة مخفية 1.0.22
                                                        val isBase = c in '\u0621'..'\u064A' || c == '\u0671'
                                                        val ink = if (state.mushafDark) Color.White else MushafInk
                                                        val col = if (state.mushafDark) ink else if (isBase) tajweedColor(code, ink) else ink
                                                        withStyle(SpanStyle(color = col.copy(alpha = alpha))) {
                                                            append(c.toString())
                                                        }
                                                    }
                                                }
                                            } else {
                                                appendTajweedWord(word, if (state.mushafDark) Color.White else MushafInk, alpha, false)
                                            }
                                        }
                                        if (isNext) {
                                            withStyle(
                                                SpanStyle(background = Gold.copy(alpha = 0.20f))
                                            ) { render() }
                                        } else render()
                                        append(" ")
                                    }
                                    withStyle(
                                        SpanStyle(color = (if (state.mushafDark) Color(0xFFF3D27A) else Burgundy).copy(alpha = if (isDone) 0.35f else 1f), fontSize = 0.72.em)
                                    ) { append("﴿${fmt(ref.ayah)}﴾ ") }
                                }
                            }
                        }
                        val density = androidx.compose.ui.platform.LocalDensity.current
                        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
                        val headerReserve = if (surahStarts.isNotEmpty()) 92.dp else 0.dp
                        val fontSize = remember(annotated.text, maxW, maxH) {
                            var lo = 13f
                            var hi = 34f
                            val widthPx = with(density) { maxW.toPx() }.toInt()
                            val heightPx = with(density) { (maxH - headerReserve).toPx() }
                            repeat(9) {
                                val mid = (lo + hi) / 2f
                                val layout = measurer.measure(
                                    annotated,
                                    style = androidx.compose.ui.text.TextStyle(
                                        fontFamily = quranFontFor(state.shape),
                                        fontSize = mid.sp,
                                        lineHeight = (mid * 1.95f).sp,
                                        textAlign = TextAlign.Justify,
                                    ),
                                    constraints = androidx.compose.ui.unit.Constraints(
                                        maxWidth = widthPx,
                                    ),
                                )
                                if (layout.size.height <= heightPx) lo = mid else hi = mid
                            }
                            lo.sp
                        }
                        Column(Modifier.fillMaxSize()) {
                            surahStarts.forEach { ref ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            androidx.compose.ui.graphics.Brush.horizontalGradient(
                                                listOf(
                                                    Color(0xFF0A6B64),
                                                    Color(0xFF12A594),
                                                    Color(0xFF0A6B64),
                                                )
                                            )
                                        )
                                        .border(
                                            1.dp, Gold.copy(alpha = 0.8f),
                                            RoundedCornerShape(10.dp),
                                        )
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("۞", color = Color(0xFFF3D27A), fontSize = 15.sp)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "سورة ${Quran.surah(ref.surah).name}",
                                        fontFamily = quranFontFor(state.shape), fontSize = 19.sp,
                                        color = Color(0xFFFFF6DC),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("۞", color = Color(0xFFF3D27A), fontSize = 15.sp)
                                }
                            }
                            // نص القرآن نفسه لا يمر بنظام كلمات الأدمن أبدًا
                            androidx.compose.material3.Text(
                                annotated,
                                fontFamily = quranFontFor(state.shape),
                                fontSize = fontSize,
                                lineHeight = fontSize * 1.95f,
                                textAlign = TextAlign.Justify,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    // تذييل الصفحة
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "سورة ${Quran.surah(curSurah).name}",
                            fontSize = 12.sp, color = if (state.mushafDark) Color(0xFFF3D27A) else Burgundy,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            pageInfo?.let { fmt(it.first) } ?: "",
                            fontSize = 13.sp, color = if (state.mushafDark) Color(0xFFF3D27A) else Burgundy,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            pageInfo?.let {
                                "جزء ${fmt(it.second)} • الحزب ${fmt((it.third + 3) / 4)}"
                            } ?: "",
                            fontSize = 12.sp, color = if (state.mushafDark) Color(0xFFF3D27A) else Burgundy,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            // مفتاح ألوان التجويد تحت الصفحة مباشرة
            TajweedLegend()
            // مكان إعلانات رفيع تحت الصفحة (خارج الجلسة فقط حتى لا يزحم)
            if (phase == ReadPhase.IDLE &&
                state.featureEnabled("ads_enabled") &&
                state.featureEnabled("banner_enabled")
            ) {
                AdBanner(state.bannerText(), state.bannerUrl())
            }
        }

        // خطأ مانع فقط، داخل مكانه بهدوء
        if (statusText.isNotBlank()) {
            Text(
                statusText,
                fontSize = 13.sp, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.align(Alignment.TopCenter)
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }

        // زرار سماع 48dp ثلاثي الأبعاد جنب الميكروفون دائمًا، حتى أثناء الجلسة
        if (phase == ReadPhase.IDLE || phase == ReadPhase.LISTENING) {
            Circle3DButton(
                modifier = Modifier.align(Alignment.BottomEnd)
                    .padding(end = 78.dp, bottom = 16.dp),
                size = 48.dp,
                topColor = MaterialTheme.colorScheme.surface,
                bottomColor = Gold.copy(alpha = 0.75f),
                borderColor = Gold.copy(alpha = 0.85f),
                onLongClick = { toggleListen(fullAyah = true) },
                onClick = { toggleListen() },
            ) {
                Icon(
                    if (playingReciter) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = "اسمع من الكلمة اللي قبل اللي واقف عندها لآخر الآية، ودوس تاني للإيقاف",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }

        if (phase == ReadPhase.LISTENING && lowAudio) {
            Box(
                Modifier.align(Alignment.BottomEnd)
                    .padding(end = 64.dp, bottom = 58.dp)
                    .size(10.dp).clip(CircleShape)
                    .background(Color(0xFFF59E0B))
            )
        }

        // زرار الميكروفون ثلاثي الأبعاد: نبضه معزول في مكوّنه فلا يعيد
        // تركيب شاشة القراءة كلها مع كل نبضة
        MicFab(
            phase = phase,
            modifier = Modifier.align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 14.dp),
            onStop = { stopSession() },
            onStart = {
                listenGen++
                listenJob?.cancel(); listenJob = null
                if (playingReciter) {
                    state.reciterPlayer.stop(); playingReciter = false
                    listenHighlightWord = -1
                }
                val granted = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) startSession()
                else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
            },
        )
    }
}


/** مفتاح ألوان التجويد تحت صفحة المصحف، بألوان المحرك نفسها */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TajweedLegend() {
    val items = listOf(
        Color(0xFFC2189B) to "مد ٦ لزومًا",
        Color(0xFFEC1C7C) to "مد واجب ٤/٥",
        Color(0xFFF57C00) to "مد ٢/٤/٦",
        Color(0xFFDD9A00) to "مد حركتين",
        Color(0xFF1A9E4B) to "إخفاء وغنة",
        Color(0xFFA8A8A8) to "إدغام/لا يُلفظ",
        Color(0xFF1E9BE0) to "قلقلة",
        AllahRed to "لفظ الجلالة",
    )
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.Center,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        items.forEach { (color, label) ->
            Row(
                Modifier.padding(horizontal = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(4.dp))
                Text(label, fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** زرار دائري ثلاثي الأبعاد فعليًا: قاعدة سفلية ووش يتحرك عند الضغط */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Circle3DButton(
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp,
    topColor: Color,
    bottomColor: Color,
    borderColor: Color,
    scale: Float = 1f,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val interaction = remember {
        androidx.compose.foundation.interaction.MutableInteractionSource()
    }
    val pressed by interaction.collectIsPressedAsState()
    val offsetY by androidx.compose.animation.core.animateDpAsState(
        if (pressed) 4.dp else 0.dp,
        androidx.compose.animation.core.tween(70), label = "circle3d",
    )
    Box(modifier.size(size + 5.dp).scale(scale)) {
        Box(
            Modifier.size(size).align(Alignment.BottomCenter)
                .clip(CircleShape).background(bottomColor)
        )
        Box(
            Modifier.size(size).align(Alignment.TopCenter)
                .offset(y = offsetY)
                .clip(CircleShape)
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(
                            androidx.compose.ui.graphics.lerp(topColor, Color.White, 0.25f),
                            topColor,
                        )
                    )
                )
                .border(1.5.dp, borderColor, CircleShape)
                .then(
                    if (onLongClick != null)
                        Modifier.combinedClickable(
                            interactionSource = interaction, indication = null,
                            onLongClick = onLongClick,
                        ) { onClick() }
                    else Modifier.clickable(
                        interactionSource = interaction, indication = null,
                    ) { onClick() }
                ),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

/** زرار الميكروفون معزول: نبض الاستماع يعيد تركيبه وحده فقط */
@Composable
private fun MicFab(
    phase: ReadPhase,
    modifier: Modifier = Modifier,
    onStop: () -> Unit,
    onStart: () -> Unit,
) {
    var micPulse by remember { mutableStateOf(1f) }
    LaunchedEffect(phase) {
        if (phase == ReadPhase.LISTENING || phase == ReadPhase.PREPARING) {
            while (true) {
                micPulse = 1.10f
                kotlinx.coroutines.delay(650)
                micPulse = 1f
                kotlinx.coroutines.delay(650)
            }
        } else micPulse = 1f
    }
    Circle3DButton(
        modifier = modifier,
        size = 54.dp,
        topColor = if (phase == ReadPhase.LISTENING) Burgundy
            else MaterialTheme.colorScheme.primary,
        bottomColor = Color(0xFF3D0F18),
        borderColor = Gold.copy(alpha = 0.9f),
        scale = if (phase == ReadPhase.IDLE) 1f else micPulse,
        onClick = {
            when (phase) {
                ReadPhase.LISTENING -> onStop()
                ReadPhase.IDLE -> onStart()
                ReadPhase.PREPARING -> {}
            }
        },
    ) {
        when (phase) {
            ReadPhase.PREPARING -> Icon(
                Icons.Rounded.Mic, contentDescription = "بيجهز",
                tint = Color.White,
            )
            ReadPhase.LISTENING -> Icon(
                Icons.Rounded.Stop, contentDescription = "إيقاف", tint = Color.White,
            )
            ReadPhase.IDLE -> Icon(
                Icons.Rounded.Mic, contentDescription = "ابدأ القراءة", tint = Color.White,
            )
        }
    }
}
