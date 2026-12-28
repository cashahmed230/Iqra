package com.iqra.app.ui

import android.Manifest
import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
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
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntSize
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
import com.iqra.app.audio.GateAyah
import com.iqra.app.audio.GateCandidate
import com.iqra.app.audio.GateChecker
import com.iqra.app.audio.GateDecision
import com.iqra.app.audio.GatePosition
import com.iqra.app.audio.GateWord
import com.iqra.app.audio.StrictReadingGate
import com.iqra.app.audio.ExpectedWord
import com.iqra.app.audio.TajweedCollector
import dev.tilawa.TilawaEvent
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.UUID

internal enum class ReadPhase { IDLE, PREPARING, LISTENING }

private const val REVIEW_DELAY_MS = 0L // جواهر وقتي فورًا لحظيًا (أحمد 1.0.30)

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

internal val Gold = Color(0xFFB8860B)
private val MushafPaper = Color(0xFFFFF8E7)
private val MushafPaperDeep = Color(0xFFFFF0CC)
private val MushafInk = Color(0xFF211A12)
private val Burgundy = Color(0xFF7B2231)


private val MaddRed = Color(0xFFC0392B)

/** لفظ الجلالة بالأحمر كما في المصحف الملوّن */
private fun isAllahWord(word: String): Boolean = isDivineWord(word)

internal val AllahRed = Color(0xFFC62828)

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
        if (c in setOf('\u0670','\u06E5','\u06E6','\u06E8','\u06DF','\u06E0')) continue // شرطة زيادة مخفية بعرض أحمد 1.0.22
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
    var childLockDialog by remember { mutableStateOf<ChildLockMode?>(null) }
    var childLockConfirm by remember { mutableStateOf(false) }
    var childLockOptions by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        ChildLock.load(context)
        ChildLock.syncPending(context)
        if (ChildLock.locked) ChildLock.lock(context)
    }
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
    var sessionJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var listenGen by remember { mutableIntStateOf(0) }
    // كلمة التظليل أثناء سماع الشيخ فقط (-1 = لا سماع). لا علاقة لها
    // بمؤشر القراءة curWord ولا بالبوابة ولا بالجواهر.
    var listenHighlightWord by remember { mutableIntStateOf(-1) }
    var reciterMenu by remember { mutableStateOf(false) }
    var sessionBroken by remember { mutableStateOf(false) }
    var lowAudio by remember { mutableStateOf(false) }
    // حارس تعليق المحرك: آخر حدث موضع وآخر تقدم وآخر إعادة فتح
    var lastPositionAtMs by remember { mutableLongStateOf(0L) }
    var lastProgressKey by remember { mutableStateOf("") }
    var lastProgressAtMs by remember { mutableLongStateOf(0L) }
    var lastEngineRestartAtMs by remember { mutableLongStateOf(0L) }
    var dbSessionId by remember { mutableStateOf(-1L) }
    var segmentEnd by remember { mutableStateOf(AyahRef(1, 1)) }

    val ayahStart = remember { mutableMapOf<String, Long>() }
    val tajweedCollector = remember { TajweedCollector() }
    val nonceCache = remember { mutableMapOf<String, Pair<String?, Int>>() }
    val submitQueue = remember { Channel<CompletedAyah>(Channel.UNLIMITED) }
    val attemptByRef = remember { mutableMapOf<String, Long>() }
    val completedByRef = remember { mutableMapOf<String, CompletedAyah>() }
    val cancelledAttempts = remember { mutableSetOf<Long>() }
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val screenWidthDp = configuration.screenWidthDp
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
        val startWord = state.store.loadWordProgress(
            state.me?.username ?: "", from.surah, from.ayah, state.me?.khatma ?: 1,
        ).coerceIn(0, refWordCount(from))
        return StrictReadingGate(
            specs, GateAyah(from.surah, from.ayah, refWordCount(from)), startWord,
        )
    }

    fun syncFromGate() {
        val g = gate ?: return
        val cur = g.currentAyah
        val changedAyah = cur.surah != curSurah || cur.ayah != curAyah
        curSurah = cur.surah
        curAyah = cur.ayah
                curWord = g.acceptedWords
        // تحديث فوري لحظي على القرص: نفس الكلمة بعد خروج ودخول
        state.store.saveWordProgress(
            state.me?.username ?: "", curSurah, curAyah, state.me?.khatma ?: 1, curWord,
        )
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
            curSurah = m.surah; curAyah = m.ayah
            curWord = state.store.loadWordProgress(m.username, m.surah, m.ayah, m.khatma)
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

    fun expectedWordsForAsr(): List<ExpectedWord> {
        val out = mutableListOf<ExpectedWord>()
        // من حالة الموضع الحية مش curRef المتجمد وقت بدء المقطع،
        // عشان البديل يكمل بعد عبور آية للي بعدها.
        var ref = AyahRef(curSurah, curAyah)
        var start = curWord.coerceAtLeast(0)
        while (out.size < 80) {
            val words = Quran.words(ref.surah, ref.ayah)
                .drop(Quran.basmalaOffset(ref.surah, ref.ayah))
                .filter { w -> w.any { it in '\u0621'..'\u064A' || it == '\u0671' } }
            for (i in start until words.size) {
                out.add(ExpectedWord(ref.surah, ref.ayah, i + 1, words[i]))
                if (out.size >= 80) break
            }
            val (ns, na, _) = Quran.nextPosition(ref.surah, ref.ayah, 1)
            ref = AyahRef(ns, na)
            start = 0
        }
        return out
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
        val correct = totalLetters.coerceAtLeast(1)
        val duration = (finished - started).coerceAtLeast(1)
        val engine = state.tilawa.engineName
        val tajweed = tajweedCollector.buildAyahReport(ref.surah, ref.ayah, engine)
        if (engine == "asr") {
            // البديل الاحتياطي ما عندوش Word Microscope، فمفيش
            // نسبة تجويد مخترعة؛ الآية تتسجل بلا قياس تجويد.
            tajweed.put("score", JSONObject.NULL)
            tajweed.optJSONObject("categories")?.let { cats ->
                val keys = cats.keys()
                while (keys.hasNext()) {
                    cats.optJSONObject(keys.next())?.put("score", JSONObject.NULL)
                }
            }
        }
        val body = JSONObject()
            .put("nonce", nonce ?: JSONObject.NULL)
            .put("surah", ref.surah)
            .put("ayah", ref.ayah)
            .put("engine", engine)
            .put("tajweed", tajweed)
            .put("accuracy", if (engine == "asr") 0.95 else 1.0)
            .put("duration_ms", maxOf(duration, totalLetters * 55L, 450L))
            .put("correct_letters", correct)
            .put("idempotency_key", UUID.randomUUID().toString())
            .put("device_id", state.store.deviceId)
            .put("username", state.me?.username ?: "")
            .put("khatma", state.me?.khatma ?: 1)
        // كتابة مسبقة على القرص + تقدم محلي فوري: الخروج أو قتل التطبيق
        // في أي لحظة لا يضيع الآية ولا يرجع بالموضع للبداية.
        state.store.addPending(body)
        state.pendingCount = state.store.pendingCompletions().size
        state.recordLocalTajweed(tajweed)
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
        state.revertDailyTaskReading(sorted.map { it.surah to it.ayah })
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
        gate?.let { applyGateDecision(it.finish()) }
        state.store.flushWordProgress()
        scope.launch { state.flushPending() }
        state.tilawa.stopSession()
        phase = ReadPhase.IDLE
        state.readingActive = false
        // التقدم ما يرجعش لورا أبدًا (أحمد 1.0.24): curWord يفضل كما هو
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
            if (sessionBroken) {
                // الإتمام محفوظ على القرص؛ مزامنة فورية بدل تخطي صامت
                scope.launch { state.flushPending() }
                continue
            }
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
                // nonce اللي بعدها جاي في رد الإتمام نفسه: إرسال فوري
                // بلا رحلة reading/next ولا سباق تبديل nonce
                val nn = res.optString("next_nonce")
                if (nn.isNotBlank()) {
                    nonceCache[AyahRef(ns, na).key] = nn to res.optInt("next_letters", 0)
                } else {
                    prefetchNonce(AyahRef(ns, na))
                }
            } catch (e: ApiException) {
                // قطع لحظي: الإتمام محفوظ على القرص بمفتاحه، يتعاد
                // بعد ثواني ويتحسب مرة واحدة بس بـidempotency.
                state.pendingCount = state.store.pendingCompletions().size
                scope.launch { delay(4_000); state.flushPending() }
            }
        }
    }

    // حسم بالمهلة أثناء الجلسة: تقدم متجمع/شبهات Checker لا تحبس إتمامات
    LaunchedEffect(phase) {
        while (phase == ReadPhase.LISTENING) {
            delay(100)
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
        // كل المرشحين يروحوا للبوابة (1.0.68): اختيار مرشح واحد
        // هنا كان يفضّل القديم القريب ويرمي الصح المتقدم.
        val cand = event.observed.maxByOrNull { it.confidence }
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
                candidates = event.observed.map {
                    GateCandidate(
                        word = it.word.toGateWord(),
                        spanStart = it.spanStart.toGateWord(),
                        spanEnd = it.spanEnd.toGateWord(),
                        confidence = it.confidence,
                        per = it.per,
                    )
                },
                hypotheses = event.hypotheses.map {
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
        lastPositionAtMs = System.currentTimeMillis()
        cand?.let { lowAudio = it.confidence in 0.0..0.45 || it.per > 0.45 }
        // القفز المرفوض لا يغير شيئًا بصريًا ولا يكتب كلامًا: المؤشر واقف
        // عند الكلمة اللي عليها الدور لحد ما تتقال صح بالترتيب.
        applyGateDecision(decision)
    }

    fun onChecker(event: TilawaEvent.Checker) {
        if (playingReciter) return
        // تسجيل تشخيصي بره مسار البوابة التسلسلي (1.0.67):
        // كتابة SQLite ما تأخرش حدث الكلمة اللي بعدها.
        val errUser = state.me?.username ?: ""
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            state.db.recordError(
                errUser, event.location.surah,
                event.location.ayah, event.location.word,
                event.errorClass, event.state,
            )
        }
        // التجويد تقرير بس: يتجمع هنا وما يدخلش قرار البوابة
        // إلا بأصناف الحروف/الكلمات اللي البوابة أصلًا بتمنعها.
        tajweedCollector.onChecker(event)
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

    suspend fun startSegmentNow(from: AyahRef): Boolean {
        val endAyah = minOf(Quran.ayahCount(from.surah), from.ayah + 39)
        segmentEnd = AyahRef(from.surah, endAyah)
        return runCatching {
            state.tilawa.startPassage(
                scope = scope, surah = from.surah, fromAyah = from.ayah, toAyah = endAyah,
                onPosition = { event -> scope.launch(eventDispatcher) { onPosition(event) } },
                onChecker = { event -> scope.launch(eventDispatcher) { onChecker(event) } },
                onError = { msg -> scope.launch {
                    // أحمد 1.0.63: مفيش أي كلام محرك في تجربة المايك؛
                    // رسائل إذن الميكروفون بس هي اللي تظهر
                    breakSession(if ("محرك التلاوة" in msg) "" else msg)
                } },
                expectedWords = { expectedWordsForAsr() },
            )
        }.getOrDefault(false)
    }
    fun startSegment(from: AyahRef) {
        if (phase == ReadPhase.IDLE) return
        scope.launch {
            if (!startSegmentNow(from)) breakSession("")
        }
    }

    // حارس تعليق المحرك (النقطة البرتقالية): إعادة فتح تلقائية
    // من نفس الكلمة بدل خروج ودخول. البوابة ما تتلمسش.
    LaunchedEffect(phase) {
        while (phase == ReadPhase.LISTENING) {
            delay(500)
                // المحرك ما يقفش أبدًا: لو النقطة البرتقالية شغالة
                // (ثقة واطية) ومفيش تقدم 8 ثواني، أو مفيش أي حدث
                // موضع 20 ثانية، نعيد فتح مقطع Tilawa والمسجل من
                // نفس الكلمة تلقائيًا بدل ما القارئ يخرج ويدخل.
                // البوابة وموضعها وجواهرها ما يتلمسوش.
                val nowMs = System.currentTimeMillis()
                val progressKey = "$curSurah:$curAyah:$curWord"
                if (progressKey != lastProgressKey) {
                    lastProgressKey = progressKey
                    lastProgressAtMs = nowMs
                }
                val stuckLow = lowAudio && lastProgressAtMs > 0 &&
                    nowMs - lastProgressAtMs >= 8_000L
                val silentEngine = lowAudio && lastPositionAtMs > 0 &&
                    nowMs - lastPositionAtMs >= 20_000L
                if (!playingReciter && (stuckLow || silentEngine) &&
                    nowMs - lastEngineRestartAtMs >= 15_000L
                ) {
                    lastEngineRestartAtMs = nowMs
                    lastPositionAtMs = nowMs
                    lastProgressAtMs = nowMs
                    lowAudio = false
                    startSegment(curRef)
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


    fun startSession() {
        if (!state.isOnline) return // لازم نت (أحمد 1.0.25)
        listenGen++
        listenJob?.cancel(); listenJob = null
        if (playingReciter) {
            state.reciterPlayer.stop(); playingReciter = false
        }
        sessionBroken = false
        lowAudio = false
        lastPositionAtMs = System.currentTimeMillis()
        lastProgressAtMs = System.currentTimeMillis()
        lastProgressKey = ""
        // أول ضغطة تتحرك فورًا (1.0.34): PREPARING تزامنيًا قبل أي
        // تعليق، فالزرار ينبض والضغطة التانية ما تلغيش البدء الأول.
        phase = ReadPhase.PREPARING
        state.readingActive = true
        val gen = listenGen
        sessionJob?.cancel()
        sessionJob = scope.launch {
            // الميكروفون طلقة (أحمد 1.0.26): التجهيز كله في صفحة
            // التحميل والخلفية، والضغطة تبدأ فورًا بلا أي رسالة.
            // إصلاح 1.0.28: لو المحرك لسه ما جهزش نستنى تجهيزه هنا
            // بصمت بدل رمي الجلسة لاحتياطي صامت على أجهزة كتير،
            // فكان الميكروفون بيبان ميت خالص. الخفيف محمل أصلًا
            // فيجهز في لحظات، والاحتياطي بس لو فشل فعلًا أو طوّل.
            statusText = ""
            try {
                while (!state.quranReady) delay(50)
                if (gen != listenGen) return@launch
                if (!state.tilawa.isReady) {
                    // انضم لنفس تجهيز الإقلاع المشترك واستنى اكتماله
                    // الحقيقي بلا مهلة تقطع في النص فتبان معلّقة
                    // (أحمد 1.0.57)؛ إيقاف الجلسة يلغي الانتظار بس
                    // وما يلغيّش التجهيز نفسه
                    // أحمد 1.0.63: مفيش أي كلام تجهيز يتكتب في
                    // تجربة المايك أصلًا؛ الانتظار صامت والزرار
                    // بينبض، وأول ما المحرك يجهز الجلسة تبدأ.
                    state.tilawa.ensureReadyPercent { }
                    if (gen == listenGen) statusText = ""
                    if (gen != listenGen) return@launch
                    if (!state.tilawa.isReady) {
                        throw IllegalStateException("tilawa unavailable")
                    }
                }
                // النونس في الخلفية (أحمد 1.0.56): طلب شبكة بطيء ما
                // يحبسش بدء المايك؛ الإتمام بيجيبه وقت الحاجة أصلًا
                scope.launch { prefetchNonce(curRef) }
                gate = kotlinx.coroutines.withContext(
                    kotlinx.coroutines.Dispatchers.Default
                ) { newGate(curRef) }
                doneAyahs = emptySet()
                attemptByRef.clear()
                curWord = gate?.acceptedWords ?: curWord
                ayahStart[curRef.key] = System.currentTimeMillis()
                dbSessionId = state.db.startSession(
                    state.me?.username ?: "", curSurah, curAyah,
                )
                // ما نقولش LISTENING إلا والمسجل شغال فعليًا
                if (!startSegmentNow(curRef)) throw IllegalStateException("recorder unavailable")
                if (gen != listenGen) {
                    runCatching { state.tilawa.stopSession() }
                    return@launch
                }
                phase = ReadPhase.LISTENING
                state.readingActive = true
                statusText = ""
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                // النموذج الكبير وحده (أحمد 1.0.33): مفيش احتياطي،
                // والميكروفون ما يفتحش على محرك ميت.
                if (gen == listenGen) {
                    phase = ReadPhase.IDLE
                    state.readingActive = false
                    statusText = "" // أحمد 1.0.63: بلا أي كلام محرك مش جاهز
                }
            }
        }
    }

    // النت قطع أثناء الجلسة: نقف فورًا من غير رجوع بالتقدم،
    // وشاشة لازم نت هتظهر مكان البرنامج كله.
    LaunchedEffect(state.isOnline) {
        if (!state.isOnline && phase != ReadPhase.IDLE) {
            listenGen++; listenJob?.cancel(); listenJob = null
            if (playingReciter) { state.reciterPlayer.stop(); playingReciter = false }
                        gate?.let { applyGateDecision(it.finish()) }
            scope.launch { state.flushPending() }
            runCatching { state.tilawa.stopSession() }
            phase = ReadPhase.IDLE
            state.readingActive = false
        }
    }

    fun stopSession() {
        // إيقاف نهائي فوري (أحمد 1.0.28): الميكروفون والجلسة يتقفلون
        // تزامنيًا في نفس الضغطة، فلا يفضل شغال لوحده بعد الإيقاف أو
        // الخروج والدخول لأي حتة تانية. لا انتظار finish ولا مرحلة
        // LISTENING معلقة تعيد تشغيل مقطع من ورا المستخدم.
        listenGen++
        sessionJob?.cancel(); sessionJob = null
        listenJob?.cancel(); listenJob = null
        if (playingReciter) { state.reciterPlayer.stop(); playingReciter = false }
        listenHighlightWord = -1
                runCatching { state.tilawa.stopSession() }
        phase = ReadPhase.IDLE
        state.readingActive = false
        lowAudio = false
        val g = gate
        if (g != null) applyGateDecision(g.finish())
        state.store.flushWordProgress()
        gate = null
        state.db.endSession(dbSessionId, curSurah, curAyah, doneAyahs.size)
        dbSessionId = -1L
        // curWord يفضل عند نفس الكلمة للاستئناف (أحمد 1.0.30)
        windowStart = AyahRef(curSurah, curAyah)
        statusText = ""
        scope.launch { state.flushPending() }
    }

    // رجوع من الخلفية بعد onStop: الجلسة اتقفلت فعليًا،
    // فالواجهة تتصفّر وما تفضلش LISTENING على جلسة ميتة
    LaunchedEffect(state.readingStopSignal) {
        if (state.readingStopSignal > 0) {
            if (phase != ReadPhase.IDLE) stopSession()
            else if (playingReciter) {
                listenGen++
                listenJob?.cancel(); listenJob = null
                state.reciterPlayer.stop(); playingReciter = false
                listenHighlightWord = -1
            }
        }
    }

    fun resumeAfterReciter() {
        if (phase != ReadPhase.LISTENING) return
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
                listenHighlightWord = (idx - 2).coerceAtLeast(0)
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

    // قلب تلقائي بالعرض (أحمد 1.0.60): شاشة القراءة بس تتبع
    // حسّاس التليفون، فلو لفّه بالعرض تقلب لوحدها ولو رجّعه
    // بالطول ترجع لوحدها، من غير زرار ومن غير ما الجلسة تقف:
    // configChanges في المانيفست بيمنع إعادة إنشاء الـActivity
    // فالمايك والمحرك والكاش ما يتلمسوش. بره القراءة بالطول
    // دائمًا زي ما الشاشات المعتمدة متصممة
    DisposableEffect(Unit) {
        val activity = context as? Activity
        activity?.requestedOrientation =
            ActivityInfo.SCREEN_ORIENTATION_USER
        onDispose {
            activity?.requestedOrientation =
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            // الخروج من الشاشة يقفل الميكروفون والجلسة تمامًا (1.0.28):
            // الاحتياطي كمان، فلا يفضل شغال لوحده أبدًا.
            listenGen++
            sessionJob?.cancel(); sessionJob = null
            listenJob?.cancel(); listenJob = null
                        gate?.let { applyGateDecision(it.finish()) }
            gate = null
            runCatching { state.tilawa.stopSession() }
            state.reciterPlayer.stop()
            phase = ReadPhase.IDLE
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
    // زوم المصحف (أحمد 1.0.53): مركز الكلمة الحالية كنسبة من الصفحة،
    // والزوم يتمركز عليها ويمشي معاها. عرض بس، البوابة والإبهات
    // والتجويد والجواهر زي ما هم بالظبط
    // هندسة الكلمة بالبكسل من تخطيط الصفحة الحالي وحجم الإطار،
    // عشان الزوم يتمركز على الكلمة الحالية بدقة
    var wordCenterXPx by remember { mutableFloatStateOf(0f) }
    var wordCenterYPx by remember { mutableFloatStateOf(0f) }
    var wordLineTopPx by remember { mutableFloatStateOf(0f) }
    var ayahTopPx by remember { mutableFloatStateOf(0f) }
    var wordLineBottomPx by remember { mutableFloatStateOf(0f) }
    var geometryPageSize by remember { mutableStateOf(IntSize.Zero) }
    var quranOffsetXPx by remember { mutableFloatStateOf(0f) }
    var quranOffsetYPx by remember { mutableFloatStateOf(0f) }
    var pageSizePx by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(Unit) {
        while (true) {
            state.refreshDailyTaskPeriod()
            delay(30_000)
        }
    }
    val dailyTaskReadyCount =
        state.dailyTaskReadyCount()
    // أيقونة خضرا بعدد بنود الورد اللي اتعملت صح النهاردة
    val wirdiDoneCount = run {
        val username = state.me?.username?.takeIf { it.isNotBlank() }
            ?: state.store.username?.takeIf { it.isNotBlank() } ?: ""
        if (username.isBlank() || !state.wirdiConfig.enabled) 0 else {
            val loc = state.store.cachedJson("wirdi_location")
            val period = com.iqra.app.data.PrayerTimes.periodKey(
                loc?.optDouble("lat", 30.0444) ?: 30.0444,
                loc?.optDouble("lng", 31.2357) ?: 31.2357,
                System.currentTimeMillis(),
                state.wirdiConfig.renewAfterIsha,
            )
            val saved = state.store.cachedJson("wirdi_state_$username")
            if (saved?.optString("period") != period) 0 else {
                val arr = saved.optJSONArray("checked")
                val checked = if (arr == null) emptySet() else
                    List(arr.length()) { arr.optString(it) }.toSet()
                state.wirdiConfig.items.count { it.enabled && it.id in checked }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenMaxHeight = maxHeight
        // وضع العرض للموبايل بس: تابلت/شاشة مقسومة بارتفاع
        // كبير يفضل بالسلوك العادي من غير بان مالوش لازمة
        val landscapeMode = isLandscape && maxHeight < 560.dp
        // مقاسات واسعة بروح الكتاب (دراسة 02/06): على التابلت
        // الصفحة تتمركز بعرض كتاب محدود بدل التمدد؛ الموبايل كما هو
        val bookWidth = if (maxWidth >= 840.dp) 720.dp else maxWidth
        // تحويل الزوم: عند 100% صفر إزاحة والصفحة زي ما هي بالظبط،
        // وفوق كده الكلمة الحالية تتمركز على قد ما حدود الصفحة تسمح.
        // (أحمد 1.0.54): بره جلسة القراءة الصفحة عادية زي ما هي،
        // والمسافة المحفوظة ترجع لوحدها أول ما يشغّل المايك ويبدأ
        val zoomScale = if (phase == ReadPhase.IDLE) 1f else state.mushafZoom / 100f
        val density = LocalDensity.current
        val geometryValid = pageSizePx.width > 0 && pageSizePx.height > 0 &&
            geometryPageSize == pageSizePx
        // إزاحة مكوّن النص جوه محتوى الصفحة: padding الإطار
        // 17dp أفقي و13dp رأسي + موضع المكوّن المقاس فعليًا
        val quranLeftPx = with(density) { 17.dp.toPx() } + quranOffsetXPx
        val quranTopPx = with(density) { 12.dp.toPx() } + quranOffsetYPx
        // بالعرض المحتوى أطول من الإطار فالخط يكبر ويبان حوالي
        // خمسة لسبعة سطور، والبان يتوجه لأول سطر في الآية اللي
        // واقف عليها (أحمد 1.0.60)؛ لو الآية طويلة وواقف بعيد
        // عن أولها سطر الكلمة الحالية هو الأول الظاهر فما تختفيش
        val contentFactor = if (landscapeMode) 1.6f else 1f
        val contentHeightPx = pageSizePx.height * contentFactor
        val minTy = (pageSizePx.height - contentHeightPx * zoomScale)
            .coerceAtMost(0f)
        val rawTx = if (zoomScale <= 1f) 0f else
            (pageSizePx.width / 2f -
                (quranLeftPx + wordCenterXPx) * zoomScale)
                .coerceIn(pageSizePx.width * (1f - zoomScale), 0f)
        val rawTy = when {
            landscapeMode -> {
                // أهم حاجة (أحمد 1.0.60): الكلمة/الآية اللي هيقراها
                // تيجي تلقائيًا. معادلة متصلة بلا عتبة: أول سطر في
                // الآية ثابت فوق طول ما سطر الكلمة باين كله فوق
                // منطقة الأيقونات، وبعدها البان يزحف ورا الكلمة
                // سطر بسطر من غير قفزة في نص الآية الطويلة
                val ayahTopAbs = quranTopPx + ayahTopPx
                val lineBottomAbs = quranTopPx + wordLineBottomPx
                val desiredAyahTy = pageSizePx.height * 0.04f -
                    ayahTopAbs * zoomScale
                val bottomMarginPx = with(density) { 84.dp.toPx() }
                minOf(
                    desiredAyahTy,
                    pageSizePx.height - bottomMarginPx -
                        lineBottomAbs * zoomScale,
                ).coerceIn(minTy, 0f)
            }
            zoomScale <= 1f -> 0f
            else -> (pageSizePx.height * 0.42f -
                (quranTopPx + wordCenterYPx) * zoomScale)
                .coerceIn(minTy, 0f)
        }
        // هندسة لسه ما وصلتش بعد القلب: نفضل على آخر بان صحيح
        // بدل القفز لأعلى الصفحة ورجوعه، فالحركة ناعمة
        var lastTx by remember { mutableFloatStateOf(0f) }
        var lastTy by remember { mutableFloatStateOf(0f) }
        val targetTx = if (geometryValid) rawTx else
            lastTx.coerceIn(pageSizePx.width * (1f - zoomScale), 0f)
        val targetTy = if (geometryValid) rawTy else
            lastTy.coerceIn(minTy, 0f)
        LaunchedEffect(geometryValid, rawTx, rawTy) {
            if (geometryValid) { lastTx = rawTx; lastTy = rawTy }
        }
        // أول هندسة صحيحة تتوجه فورًا بلا مطاردة أنيميشن لهدف قديم؛
        // التقدم بعد كده ناعم
        var hadValidGeometry by remember { mutableStateOf(false) }
        val snapPan = geometryValid && !hadValidGeometry
        LaunchedEffect(geometryValid) {
            hadValidGeometry = geometryValid
        }
        // 1.0.70: الزوم والبان فوريين ثابتين بلا مطاردة أنيميشن؛
        // الكلمة الحالية تفضل ظاهرة في مكانها الصحيح على طول.
        val animZoom = zoomScale
        val animTx = targetTx
        val animTy = targetTy
        val hasPendingDonation =
            state.me?.pendingDonations?.isNotEmpty() == true
        Column(
            Modifier.fillMaxHeight().width(bookWidth)
                .align(Alignment.Center)
                .padding(
                    start = 8.dp, end = 8.dp, top = 4.dp,
                    // منطقة أزرار محجوزة تحت دايمًا عشان المايك
                    // والسماع والزوم ما يغطوش آخر سطر ولا التذييل.
                    // وشريط التبرع المعلق تحت المايك والسماع له
                    // مكانه المحجوز فما يغطيش المصحف ولا الأزرار.
                    bottom = when {
                        hasPendingDonation && landscapeMode -> 142.dp
                        hasPendingDonation -> 156.dp
                        landscapeMode -> 62.dp
                        else -> 76.dp
                    },
                )
        ) {
            // إطار الصفحة جوه قصّ الزوم: اللي يطلع بره الإطار ما يبانش
            Box(
                Modifier.weight(1f).fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .onSizeChanged { pageSizePx = it }
            ) {
            val contentHeight = if (pageSizePx.height > 0) {
                with(density) { (pageSizePx.height * contentFactor).toDp() }
            } else screenMaxHeight
            Box(
                Modifier.fillMaxWidth().requiredHeight(contentHeight)
                    .graphicsLayer {
                        scaleX = animZoom
                        scaleY = animZoom
                        translationX = animTx
                        translationY = animTy
                        transformOrigin = TransformOrigin(0f, 0f)
                    }
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            if (state.mushafDark)
                                listOf(Color(0xFF111111), Color.Black, Color(0xFF0A0A0A))
                            else listOf(Color(0xFFFFFCF2), MushafPaper, MushafPaperDeep)
                        )
                    )
                    .border(3.dp, Color(0xFF064E2B), RoundedCornerShape(18.dp))
                    .padding(4.dp)
                    .border(1.dp, Gold.copy(alpha = 0.9f), RoundedCornerShape(15.dp))
                    .padding(3.dp)
                    .border(1.dp, Color(0xFF0A7A44).copy(alpha = 0.7f), RoundedCornerShape(13.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Column(Modifier.fillMaxSize()) {
                    // رأس الصفحة بإطار أخضر مزخرف: ترتيبها يمين،
                    // اسم السورة في النص، عدد الآيات شمال.
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                androidx.compose.ui.graphics.Brush.horizontalGradient(
                                    listOf(Color(0xFF064E2B), Color(0xFF0A7A44), Color(0xFF064E2B))
                                )
                            )
                            .border(1.dp, Gold.copy(alpha = 0.9f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "ترتيبها ${fmt(window.first().surah)}",
                            Modifier.weight(1f),
                            fontFamily = quranFontById(state.font), fontSize = 11.5.sp,
                            color = Color(0xFFFFF6DC), fontWeight = FontWeight.Bold,
                            maxLines = 1, softWrap = false,
                        )
                        Box(
                            Modifier.weight(1.35f)
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFFFFFCF2))
                                .border(1.dp, Gold, RoundedCornerShape(50))
                                .padding(horizontal = 8.dp, vertical = 1.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "سورة ${Quran.surah(window.first().surah).name}",
                                fontFamily = quranFontById(state.font), fontSize = 14.sp,
                                color = Color(0xFF064E2B), fontWeight = FontWeight.ExtraBold,
                                maxLines = 1, softWrap = false,
                            )
                        }
                        Text(
                            "عدد الآيات ${fmt(Quran.ayahCount(window.first().surah))}",
                            Modifier.weight(1f),
                            fontFamily = quranFontById(state.font), fontSize = 11.5.sp,
                            color = Color(0xFFFFF6DC), fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.End,
                            maxLines = 1, softWrap = false,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    // صفحة المصحف بمكون QuranPageView المنفصل (1.0.23):
                    // خط Uthmanic Hafs وارتفاع سطر 2.2 وتلوين spans دقيقة،
                    // ولو فشل تحميل الخط على الجهاز نرجع لمحرك QVP الفيكتور
                    var fontFailed by remember { mutableStateOf(false) }
                    if (!fontFailed) {
                        QuranPageView(
                            window = window.map { it.surah to it.ayah },
                            curSurah = curSurah,
                            curAyah = curAyah,
                            curWord = curWord,
                            doneKeys = doneAyahs,
                            listening = phase == ReadPhase.LISTENING,
                            highlightWord = if (playingReciter) listenHighlightWord else -1,
                            playingReciter = playingReciter,
                            mushafDark = state.mushafDark,
                            shape = state.shape,
                            font = state.font,
                            extrasReady = state.extrasReady,
                            modifier = Modifier.weight(1f).fillMaxWidth()
                                .onPlaced {
                                    quranOffsetXPx = it.positionInParent().x
                                    quranOffsetYPx = it.positionInParent().y
                                },
                            onFontFailed = { fontFailed = true },
                            onCurrentWordGeometry = { cx, cy, lineTop, ayahTop, lineBottom ->
                                if (geometryPageSize != pageSizePx ||
                                    kotlin.math.abs(cx - wordCenterXPx) > 1f ||
                                    kotlin.math.abs(cy - wordCenterYPx) > 1f ||
                                    kotlin.math.abs(lineTop - wordLineTopPx) > 1f ||
                                    kotlin.math.abs(ayahTop - ayahTopPx) > 1f ||
                                    kotlin.math.abs(lineBottom - wordLineBottomPx) > 1f
                                ) {
                                    wordCenterXPx = cx
                                    wordCenterYPx = cy
                                    wordLineTopPx = lineTop
                                    ayahTopPx = ayahTop
                                    wordLineBottomPx = lineBottom
                                    geometryPageSize = pageSizePx
                                }
                            },
                        )
                    } else {
                        // محرك احتياطي: مركز تقريبي من موضع الآية في الصفحة
                        LaunchedEffect(curSurah, curAyah, window, pageSizePx, contentFactor) {
                            val idx = window.indexOfFirst {
                                it.surah == curSurah && it.ayah == curAyah
                            }
                            val frac = if (idx >= 0 && window.size > 1)
                                (idx + 0.5f) / window.size else 0.5f
                            wordCenterXPx = pageSizePx.width / 2f
                            wordCenterYPx =
                                (frac * pageSizePx.height * contentFactor - quranTopPx)
                                    .coerceAtLeast(0f)
                            wordLineTopPx = wordCenterYPx
                            ayahTopPx = wordCenterYPx
                            wordLineBottomPx = wordCenterYPx
                            geometryPageSize = pageSizePx
                        }
                        var engineReady by remember { mutableStateOf(false) }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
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
                    }
                    // تذييل بإطار أخضر: الجزء يمين، الصفحة في
                    // النص، الحزب شمال، بلا تكرار فوق وتحت.
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                androidx.compose.ui.graphics.Brush.horizontalGradient(
                                    listOf(Color(0xFF064E2B), Color(0xFF0A7A44), Color(0xFF064E2B))
                                )
                            )
                            .border(1.dp, Gold.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            pageInfo?.let { "الجزء ${fmt(it.second)}" } ?: "",
                            Modifier.weight(1f),
                            fontSize = 11.5.sp, color = Color(0xFFFFF6DC),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1, softWrap = false,
                        )
                        Text(
                            pageInfo?.let { "صفحة ${fmt(it.first)}" } ?: "",
                            Modifier.weight(1f),
                            fontSize = 12.sp, color = Color(0xFFFFF6DC),
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center,
                            maxLines = 1, softWrap = false,
                        )
                        Text(
                            pageInfo?.let { "الحزب ${fmt((it.third + 3) / 4)}" } ?: "",
                            Modifier.weight(1f),
                            fontSize = 11.5.sp, color = Color(0xFFFFF6DC),
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.End,
                            maxLines = 1, softWrap = false,
                        )
                    }
                }
            }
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
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }

        // زرار سماع 48dp ثلاثي الأبعاد جنب الميكروفون دائمًا، حتى أثناء الجلسة
        if (phase == ReadPhase.IDLE || phase == ReadPhase.LISTENING) {
            Circle3DButton(
                modifier = Modifier.align(Alignment.BottomEnd)
                    .padding(
                        end = 78.dp,
                        bottom = if (hasPendingDonation) 96.dp else 16.dp,
                    ),
                size = 48.dp,
                // زرار السماع أخضر دائمًا شغال أو واقف (أحمد 1.0.24)
                topColor = Color(0xFF1E9E4B),
                bottomColor = Color(0xFF0B5C2A),
                borderColor = Gold.copy(alpha = 0.85f),
                onLongClick = { toggleListen(fullAyah = true) },
                onClick = { toggleListen() },
            ) {
                Icon(
                    if (playingReciter) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = "اسمع من الكلمة اللي قبل اللي واقف عندها لآخر الآية، ودوس تاني للإيقاف",
                    tint = Color.White,
                )
            }
        }

        if (phase == ReadPhase.LISTENING && lowAudio) {
            Box(
                Modifier.align(Alignment.BottomEnd)
                    .padding(
                        end = 64.dp,
                        bottom = if (hasPendingDonation) 138.dp else 58.dp,
                    )
                    .size(6.dp).clip(CircleShape)
                    .background(Color(0xFFF59E0B).copy(alpha = 0.55f))
            )
        }

        // زرار الميكروفون ثلاثي الأبعاد: نبضه معزول في مكوّنه فلا يعيد
        // تركيب شاشة القراءة كلها مع كل نبضة
        MicFab(
            phase = phase,
            modifier = Modifier.align(Alignment.BottomEnd)
                .padding(
                    end = 16.dp,
                    // الميكروفون رجع زي ما كان جنب الصوت في نفس
                    // الصف تحت (أحمد 2026-12-28)، مش فوق القفل.
                    bottom = if (hasPendingDonation) 94.dp else 14.dp,
                ),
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

        // وضع القفل في نفس صف الميكروفون والصوت جنب الصوت على
        // طول (أحمد 2026-12-28)، مش تحت الميكروفون: أخضر مفعّل
        // وأحمر مش مفعّل. الصوت عند end=78 وحجمه 48، فالقفل
        // يبدأ بعديه بمسافة 8 ومركزه على مركز الصف نفسه.
        if (ChildLock.iconEnabled && !ChildLock.remoteDisabled) {
            Circle3DButton(
                modifier = Modifier.align(Alignment.BottomEnd)
                    .padding(end = 134.dp, bottom = if (hasPendingDonation) 100.dp else 20.dp),
                size = 40.dp,
                topColor = if (ChildLock.locked) Color(0xFF16A34A) else Color(0xFFD32F2F),
                bottomColor = if (ChildLock.locked) Color(0xFF065F46) else Color(0xFF7F1010),
                borderColor = Gold.copy(alpha = 0.9f),
                onClick = {
                    when {
                        ChildLock.locked -> childLockDialog = ChildLockMode.UNLOCK
                        // اختيارات القفل براحته: تعيين كلمة سر أو تفعيل
                        else -> childLockOptions = true
                    }
                },
            ) {
                Icon(
                    if (ChildLock.locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                    contentDescription = if (ChildLock.locked) "القفل مفعّل" else "فعّل القفل",
                    tint = Color.White, modifier = Modifier.size(22.dp),
                )
            }
        }
        childLockDialog?.let { mode ->
            ChildLockDialog(mode = mode, context = context,
                email = me?.email ?: "", userId = me?.userId ?: 0,
                onDismiss = { childLockDialog = null },
                onDone = { childLockDialog = null })
        }
        if (childLockOptions) {
            ChildLockOptionsDialog(
                email = me?.email ?: "", userId = me?.userId ?: 0,
                onDismiss = { childLockOptions = false },
                onActivate = {
                    childLockOptions = false
                    // تأكيد نعم/لا قبل التفعيل عشان ما يتفعلش بالغلط
                    childLockConfirm = true
                },
                onSetPassword = {
                    childLockOptions = false
                    childLockDialog = if (ChildLock.hasPin)
                        ChildLockMode.CHANGE else ChildLockMode.SET_ONLY
                },
            )
        }
        if (childLockConfirm) {
            ChildLockConfirmDialog(
                onDismiss = { childLockConfirm = false },
                onConfirm = {
                    childLockConfirm = false
                    if (ChildLock.hasPin) ChildLock.lock(context)
                    else childLockDialog = ChildLockMode.SET_AND_LOCK
                },
            )
        }

        // خانة «مهام» على اليمين في نفس صف المايك والسماع،
        // بشارة حمرا بعدد المكافآت الجاهزة غير المستلمة.
        if (phase == ReadPhase.IDLE) {
            Row(
                Modifier.align(Alignment.BottomStart)
                    .padding(
                        start = 16.dp,
                        bottom = if (hasPendingDonation) 94.dp else 8.dp,
                    ),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box {
                    Circle3DButton(
                        size = 54.dp,
                        topColor = Color(0xFF12A58C),
                        bottomColor = Color(0xFF065F56),
                        borderColor = Gold.copy(alpha = 0.95f),
                        onClick = { state.screen = com.iqra.app.Screen.TASKS },
                    ) {
                        DailyTasksIcon(Modifier.size(34.dp))
                    }
                    DailyTasksBadge(
                        dailyTaskReadyCount,
                        Modifier.align(Alignment.TopEnd)
                            .offset(x = 5.dp, y = (-4).dp),
                    )
                }
                Spacer(Modifier.height(3.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp))
                        .background(
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                        )
                        .border(
                            1.dp,
                            Gold.copy(alpha = 0.65f),
                            RoundedCornerShape(999.dp),
                        )
                        .padding(horizontal = 9.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "مهام",
                        fontFamily = PlexArabic,
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                }
            }
            if (state.wirdiConfig.enabled) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box {
                Circle3DButton(
                    size = 54.dp,
                    topColor = Color(0xFF7C5CFF),
                    bottomColor = Color(0xFF3B2A8F),
                    borderColor = Gold.copy(alpha = 0.95f),
                    onClick = { state.screen = com.iqra.app.Screen.WIRDI },
                ) {
                    Icon(
                        Icons.Rounded.NightsStay,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(30.dp),
                    )
                }
                if (wirdiDoneCount > 0) {
                    Box(
                        Modifier.align(Alignment.TopEnd)
                            .offset(x = 5.dp, y = (-4).dp)
                            .size(24.dp).clip(CircleShape)
                            .background(Color(0xFF16A34A))
                            .border(2.dp, Color.White, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            com.iqra.app.data.fmt(wirdiDoneCount),
                            color = Color.White, fontSize = 12.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
                }
                Spacer(Modifier.height(3.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp))
                        .background(
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                        )
                        .border(
                            1.dp,
                            Gold.copy(alpha = 0.65f),
                            RoundedCornerShape(999.dp),
                        )
                        .padding(horizontal = 9.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "وردي اليومي",
                        fontFamily = PlexArabic,
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                }
            }
            }
            }
        }

        // شريط التبرع المعلق تحت المايك والسماع مباشرة، واضح
        // باسم المتبرع والجواهر والتقدم والمتبقي صفحات. أول ما
        // الصفحات تخلص والخادم يصرف، الشريط يتشال فورًا.
        if (hasPendingDonation) {
            PendingDonationReadingBar(
                state = state,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
            )
        }

        // زرارين الزوم جنب بعض يمين وشمال تحت خالص على اليمين
        // (أحمد 1.0.54): التبعيد أحمر على اليمين خالص والتقريب أخضر
        // جنبه على طول، وبينهم مسافة عشان ما يدوسش غلط، وشارة النسبة
        // فوقهم في النص. بيظهروا فقط لما يشغّل المايك ويبدأ يقرأ، مش
        // من بره في خانة إقرأ عشان ما يغطوش على القرآن نفسه. المحاذاة
        // نسبية زي المايك والسماع: في العربي تحت على اليمين عكسهم،
        // وفي الإنجليزي تنعكس معاهم فما تغطيش زرار الإيقاف
        if (phase != ReadPhase.IDLE) {
            Column(
                Modifier.align(Alignment.BottomStart)
                    .padding(
                        start = 14.dp,
                        bottom = if (hasPendingDonation) 94.dp else 14.dp,
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                        .border(1.dp, Gold.copy(alpha = 0.7f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        "${state.mushafZoom}٪",
                        fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Circle3DButton(
                        modifier = Modifier.alpha(if (state.mushafZoom <= 100) 0.45f else 1f),
                        size = 44.dp,
                        topColor = Color(0xFFE53935),
                        bottomColor = Color(0xFF8E1414),
                        borderColor = Gold.copy(alpha = 0.85f),
                        onClick = { state.updateMushafZoom(state.mushafZoom - 25) },
                    ) {
                        Icon(
                            Icons.Rounded.ZoomOut,
                            contentDescription = "بعّد المصحف",
                            tint = Color.White,
                        )
                    }
                    Circle3DButton(
                        modifier = Modifier.alpha(if (state.mushafZoom >= 250) 0.45f else 1f),
                        size = 44.dp,
                        topColor = Color(0xFF1E9E4B),
                        bottomColor = Color(0xFF0B5C2A),
                        borderColor = Gold.copy(alpha = 0.85f),
                        onClick = { state.updateMushafZoom(state.mushafZoom + 25) },
                    ) {
                        Icon(
                            Icons.Rounded.ZoomIn,
                            contentDescription = "قرّب المصحف",
                            tint = Color.White,
                        )
                    }
                }
            }
        }
    }
}
