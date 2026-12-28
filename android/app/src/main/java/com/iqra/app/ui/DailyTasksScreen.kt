package com.iqra.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqra.app.AppState
import com.iqra.app.Screen
import com.iqra.app.data.Api
import com.iqra.app.data.DailyTasks
import com.iqra.app.data.DailyTaskDefinition
import com.iqra.app.data.DailyTaskKind
import com.iqra.app.data.DailyTasksConfig
import com.iqra.app.data.fmt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private fun pagesText(value: Double): String {
    val capped = value.coerceAtLeast(0.0)
    return if (kotlin.math.abs(capped - capped.toLong()) < 0.000_001) {
        fmt(capped.toLong())
    } else {
        String.format(Locale.US, "%.1f", capped)
    }
}

private fun resetHourText(hour: Int): String = when (hour.coerceIn(0, 23)) {
    0 -> "12 بالليل"
    in 1..11 -> "$hour صباحًا"
    12 -> "12 الضهر"
    else -> "${hour - 12} مساءً"
}


/**
 * أيقونة مهام أصلية: لوحة متابعة فيها علامة إنجاز وجوهرة صغيرة.
 * أوضح من Checklist العامة على المقاس الصغير ومتناسقة مع إقرأ.
 */
@Composable
fun DailyTasksIcon(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        fun x(v: Float) = w * v
        fun y(v: Float) = h * v

        // جسم اللوحة
        drawRoundRect(
            brush = Brush.verticalGradient(
                listOf(Color(0xFFFFFBEB), Color(0xFFFEF3C7)),
            ),
            topLeft = Offset(x(0.16f), y(0.13f)),
            size = Size(x(0.68f), y(0.78f)),
            cornerRadius = CornerRadius(x(0.16f), y(0.16f)),
        )
        drawRoundRect(
            color = Color(0xFF0B7A67),
            topLeft = Offset(x(0.16f), y(0.13f)),
            size = Size(x(0.68f), y(0.78f)),
            cornerRadius = CornerRadius(x(0.16f), y(0.16f)),
            style = Stroke(width = x(0.055f)),
        )
        // مشبك ذهبي فوق اللوحة
        drawRoundRect(
            brush = Brush.horizontalGradient(
                listOf(Color(0xFFF59E0B), Color(0xFFFDE68A), Color(0xFFD97706)),
            ),
            topLeft = Offset(x(0.36f), y(0.04f)),
            size = Size(x(0.28f), y(0.18f)),
            cornerRadius = CornerRadius(x(0.09f), y(0.09f)),
        )
        drawCircle(
            color = Color(0xFF065F56),
            radius = x(0.035f),
            center = Offset(x(0.50f), y(0.13f)),
        )
        // سطور متابعة وعلامة إنجاز
        listOf(0.38f, 0.56f).forEach { yy ->
            drawLine(
                color = Color(0xFF0B7A67).copy(alpha = 0.55f),
                start = Offset(x(0.34f), y(yy)),
                end = Offset(x(0.68f), y(yy)),
                strokeWidth = x(0.055f),
                cap = StrokeCap.Round,
            )
        }
        val check = Path().apply {
            moveTo(x(0.30f), y(0.73f))
            lineTo(x(0.45f), y(0.85f))
            lineTo(x(0.72f), y(0.60f))
        }
        drawPath(
            check,
            color = Color(0xFF16A34A),
            style = Stroke(width = x(0.095f), cap = StrokeCap.Round),
        )
        // جوهرة صغيرة في ركن اللوحة
        val gem = Path().apply {
            moveTo(x(0.72f), y(0.78f))
            lineTo(x(0.88f), y(0.78f))
            lineTo(x(0.96f), y(0.88f))
            lineTo(x(0.80f), y(1.0f))
            lineTo(x(0.64f), y(0.88f))
            close()
        }
        drawPath(gem, Color(0xFF22D3EE))
        drawPath(
            gem,
            Color(0xFF164E63).copy(alpha = 0.65f),
            style = Stroke(width = x(0.025f)),
        )
    }
}

/** شارة عدد جاهز: كبسولة حمرا واضحة بإطار أبيض وظل خفيف. */
@Composable
fun DailyTasksBadge(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    Box(
        modifier
            .shadow(5.dp, RoundedCornerShape(999.dp), clip = false)
            .clip(RoundedCornerShape(999.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0xFFEF4444), Color(0xFFDC2626)),
                )
            )
            .border(2.dp, Color.White, RoundedCornerShape(999.dp))
            .defaultMinSize(minWidth = 24.dp, minHeight = 24.dp)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            fmt(count),
            color = Color.White,
            fontFamily = PlexArabic,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            lineHeight = 12.sp,
            maxLines = 1,
        )
    }
}

/** صفحة المهام اليومية: مكافآت واضحة واستلام مرة واحدة بس. */
@Composable
fun DailyTasksScreen(state: AppState) {
    var message by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            state.refreshDailyTaskPeriod()
            delay(30_000)
        }
    }
    val config = state.dailyTasksConfig.normalized()
    val taskState = state.dailyTaskState
    val readyCount = taskState.readyCount(config)

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth()
                    .shadow(8.dp, RoundedCornerShape(24.dp), clip = false)
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF075E54), Color(0xFF0B7A67)),
                        )
                    )
                    .border(
                        1.5.dp,
                        Color(0xFFC9A227).copy(alpha = 0.9f),
                        RoundedCornerShape(24.dp),
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // زرار رجوع على اليمين يرجع لخانة إقرأ على طول
                Button(
                    onClick = { state.screen = Screen.READING },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White.copy(alpha = 0.16f),
                        contentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    androidx.compose.material3.Icon(
                        Icons.Rounded.ArrowForward,
                        contentDescription = "رجوع",
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("رجوع", fontFamily = PlexArabic, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier.size(58.dp)
                        .shadow(6.dp, RoundedCornerShape(18.dp), clip = false)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFF0E7490), Color(0xFF065F56)),
                            )
                        )
                        .border(
                            1.5.dp,
                            Color(0xFFFDE68A).copy(alpha = 0.95f),
                            RoundedCornerShape(18.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    DailyTasksIcon(Modifier.size(38.dp))
                    DailyTasksBadge(
                        readyCount,
                        Modifier.align(Alignment.TopEnd)
                            .offset(x = 7.dp, y = (-7).dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "مهام",
                        fontFamily = PlexArabic,
                        fontSize = 27.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                    )
                    Text(
                        if (!config.enabled) {
                            "المهام متوقفة دلوقتي"
                        } else if (readyCount > 0) {
                            "عندك ${fmt(readyCount)} مكافأة جاهزة للاستلام"
                        } else {
                            "بتتجدد كل يوم الساعة ${resetHourText(config.resetHourCairo)} بتوقيت مصر"
                        },
                        fontFamily = PlexArabic,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFCCFBF1),
                    )
                }
            }
            if (message.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        message,
                        fontFamily = PlexArabic,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }

        items(config.tasks.filter { it.enabled }, key = { it.id }) { def ->
            val claimed = taskState.isClaimed(def.id)
            val ready = taskState.isReady(def.id, config)
            val claiming = def.id in state.dailyTaskClaiming
            val reward = config.rewardFor(def.id, taskState)
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (claimed) Color(0xFF6B7280).copy(alpha = 0.18f)
                                    else Color(0xFF0B7A67).copy(alpha = 0.14f)
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            androidx.compose.material3.Icon(
                                if (def.requiredPages == 0) {
                                    Icons.Rounded.CheckCircle
                                } else Icons.Rounded.MenuBook,
                                contentDescription = null,
                                tint = if (claimed) Color(0xFF6B7280)
                                else Color(0xFF0B7A67),
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                def.title,
                                fontFamily = PlexArabic,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                            Text(
                                when {
                                    claimed -> "تم الاستلام"
                                    def.sequenceEnabled ->
                                        "اليوم ${fmt(taskState.loginSequenceDay(def))} من ${fmt(def.sequenceDays)} • جاهزة دلوقتي"
                                    def.requiredPages == 0 -> "جاهزة دلوقتي"
                                    else -> "قرأت ${pagesText(taskState.pagesRead)} من " +
                                        "${fmt(def.requiredPages)} صفحة"
                                },
                                fontFamily = PlexArabic,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                fmt(reward),
                                fontFamily = PlexArabic,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                            Spacer(Modifier.width(5.dp))
                            GemIcon(Modifier.size(22.dp))
                        }
                    }
                    if (def.requiredPages > 0 && !claimed) {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { taskState.progressFor(def.id, config) },
                            modifier = Modifier.fillMaxWidth().height(8.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = Color(0xFF0B7A67),
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            if (ready && !claiming) {
                                message = ""
                                state.claimDailyTask(def.id) { ok, text ->
                                    message = text
                                }
                            }
                        },
                        enabled = ready && !claiming,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = when {
                                claimed -> Color(0xFF4B5563)
                                ready -> Color(0xFF15803D)
                                else -> Color(0xFF9CA3AF)
                            },
                            contentColor = Color.White,
                            disabledContainerColor = when {
                                claimed -> Color(0xFF4B5563)
                                else -> Color(0xFF9CA3AF)
                            },
                            disabledContentColor = Color.White,
                        ),
                    ) {
                        Text(
                            when {
                                claimed -> "تم الاستلام"
                                claiming -> "بيستلم…"
                                ready -> "استلام"
                                else -> "لسه ما خلصتش"
                            },
                            fontFamily = PlexArabic,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                        )
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(8.dp))
            Text(
                "مهام الحفظ والمراجعة",
                fontFamily = PlexArabic,
                fontSize = 21.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                "منفصلة عن مهام القراءة، وبتتجدد 12 بالليل بالضبط بتوقيت مصر",
                fontFamily = PlexArabic,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!state.memorizationTasksConfig.enabled) {
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(
                        "مهام الحفظ والمراجعة متوقفة دلوقتي",
                        Modifier.padding(16.dp),
                        fontFamily = PlexArabic,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        } else {
            items(
                state.memorizationTasksConfig.normalized().tasks
                    .filter { it.enabled },
                key = { "mem_" + it.id },
            ) { def ->
                val claimed = def.id in state.memorizationTaskClaimedIds()
                val pages = state.memorizationTaskPagesToday()
                // الشارة والاستلام للي ما استلمش فعلًا بس،
                // وبعد تأكيد حالة الخادم عشان المستلم ما يبانش تاني
                val ready = !claimed &&
                    state.memorizationTaskState.serverConfirmed &&
                    pages + 0.000001 >= def.requiredPages.toDouble()
                val claiming = def.id in state.memorizationTaskClaiming
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    def.title,
                                    fontFamily = PlexArabic,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    if (claimed) "تم الاستلام" else
                                        "عملت ${pagesText(pages)} من " +
                                            "${fmt(def.requiredPages)} صفحة",
                                    fontFamily = PlexArabic,
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    fmt(def.rewardGems),
                                    fontFamily = PlexArabic,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.width(5.dp))
                                GemIcon(Modifier.size(22.dp))
                            }
                        }
                        if (!claimed) {
                            Spacer(Modifier.height(12.dp))
                            LinearProgressIndicator(
                                progress = {
                                    (pages / def.requiredPages)
                                        .toFloat().coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = Color(0xFFEA580C),
                                trackColor = MaterialTheme.colorScheme
                                    .surfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = {
                                if (ready && !claiming) {
                                    state.claimMemorizationTask(def.id) { ok, text ->
                                        message = text
                                    }
                                }
                            },
                            enabled = ready && !claiming,
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = when {
                                    claimed -> Color(0xFF4B5563)
                                    ready -> Color(0xFF15803D)
                                    else -> Color(0xFF9CA3AF)
                                },
                                contentColor = Color.White,
                                disabledContainerColor = when {
                                    claimed -> Color(0xFF4B5563)
                                    else -> Color(0xFF9CA3AF)
                                },
                                disabledContentColor = Color.White,
                            ),
                        ) {
                            Text(
                                when {
                                    claimed -> "تم الاستلام"
                                    claiming -> "بيستلم…"
                                    ready -> "استلام"
                                    else -> "لسه ما خلصتش"
                                },
                                fontFamily = PlexArabic,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** خانة «المهام» في الأدمن: إضافة وحذف وتعديل براحته، بالعربي. */
@Composable
fun AdminDailyTasks(state: AppState) {
    val scope = rememberCoroutineScope()
    val saved = state.dailyTasksConfig.normalized()
    var enabled by remember { mutableStateOf(saved.enabled) }
    var resetHourTextValue by remember { mutableStateOf(saved.resetHourCairo.toString()) }
    val drafts = remember { mutableStateListOf<DailyTaskDefinition>().also { it.addAll(saved.tasks) } }
    var dirty by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var confirmSave by remember { mutableStateOf(false) }
    var confirmResetToday by remember { mutableStateOf(false) }
    var deleteIndex by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) { state.refreshAdminSettings() }
    LaunchedEffect(saved) {
        if (!dirty) {
            enabled = saved.enabled
            resetHourTextValue = saved.resetHourCairo.toString()
            drafts.clear(); drafts.addAll(saved.tasks)
        }
    }
    fun update(index:Int, def:DailyTaskDefinition){ if(index in drafts.indices){drafts[index]=def;dirty=true} }
    val resetHour=resetHourTextValue.toIntOrNull()
    val valid=resetHour!=null&&resetHour in 0..23&&drafts.all{
        it.title.isNotBlank()&&it.defaultRewardGems>=0&&
        (it.kind==DailyTaskKind.LOGIN||it.requiredPages>0)&&
        (!it.sequenceEnabled||(it.sequenceDays in 1..3650&&it.sequenceRewards.size>=it.sequenceDays))
    }&&drafts.map{it.id}.distinct().size==drafts.size
    val draftConfig=saved.copy(enabled=enabled,resetHourCairo=resetHour?:saved.resetHourCairo,
        tasks=drafts.toList(),rewards=drafts.associate{it.id to it.defaultRewardGems}).normalized()

    LazyColumn(verticalArrangement=Arrangement.spacedBy(14.dp),contentPadding=PaddingValues(bottom=24.dp)){
        item{AdminPanel{Column(Modifier.padding(16.dp)){
            AdminSectionHeader(Icons.Rounded.Checklist,"المهام اليومية","ضيف مهمة جديدة، عدّل أي مهمة، أو احذفها. كل حاجة بتتحفظ في قاعدة البيانات عند النشر.")
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if(enabled)MaterialTheme.colorScheme.primary.copy(alpha=.10f)else MaterialTheme.colorScheme.error.copy(alpha=.08f)).padding(14.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){Text("المهام اليومية كلها",fontWeight=FontWeight.Bold,fontSize=16.sp);Text(if(enabled)"شغالة عند الناس"else"متوقفة، ومفيش استلام جديد",fontSize=12.5.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                Switch(enabled,{enabled=it;dirty=true})
            }
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(resetHourTextValue,{resetHourTextValue=it.filter{c->c.isDigit()}.take(2);dirty=true},
                label={Text("ساعة تجديد المهام بتوقيت مصر")},
                supportingText={Text("من 0 ل23؛ 0 يعني 12 بالليل"+(resetHour?.takeIf{it in 0..23}?.let{"، والمختار ${resetHourText(it)}"}?:""))},
                singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(13.dp))
            Spacer(Modifier.height(12.dp))
            Button(onClick={
                val n=drafts.size+1;var id="task_$n";var k=n;while(drafts.any{it.id==id}){k++;id="task_$k"}
                drafts.add(DailyTaskDefinition(id,"مهمة جديدة",1,1000,kind=DailyTaskKind.PAGES,sortOrder=drafts.size));dirty=true
            },modifier=Modifier.fillMaxWidth().height(54.dp),shape=RoundedCornerShape(15.dp)){
                Text("＋ ضيف مهمة جديدة",fontWeight=FontWeight.Bold,fontSize=16.sp)}
            Spacer(Modifier.height(14.dp))
            Text("تصفير مهام النهاردة عند كل الناس كإن اليوم لسه بدأ: التقدم والاستلامات بتاعة النهاردة هيتصفروا، وكل واحد يقدر يعمل المهام ويستلمها من جديد.",
                fontSize=12.5.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Button(onClick={confirmResetToday=true},
                enabled=!state.dailyTaskResetting,
                colors=ButtonDefaults.buttonColors(
                    containerColor=MaterialTheme.colorScheme.error,
                    contentColor=MaterialTheme.colorScheme.onError),
                modifier=Modifier.fillMaxWidth().height(54.dp),shape=RoundedCornerShape(15.dp)){
                Text(if(state.dailyTaskResetting)"بيتصفّر…" else "على الضبط",
                    fontWeight=FontWeight.Bold,fontSize=16.sp)}
        }}}
        items(drafts.size,key={drafts[it].id}){index->
            val def=drafts[index]
            AdminPanel{Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){Text("مهمة ${fmt(index+1)}",fontWeight=FontWeight.Bold,fontSize=17.sp)
                    Text(if(def.enabled)"ظاهرة عند الناس"else"مخفية وموقوفة",fontSize=12.5.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                    Switch(def.enabled,{update(index,def.copy(enabled=it))})
                }
                OutlinedTextField(def.title,{update(index,def.copy(title=it.take(120)))},label={Text("اسم المهمة اللي هيشوفه المستخدم")},singleLine=true,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(13.dp))
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    FilterChip(def.kind==DailyTaskKind.LOGIN,{update(index,def.copy(kind=DailyTaskKind.LOGIN,requiredPages=0))},label={Text("تسجيل يومي")})
                    FilterChip(def.kind==DailyTaskKind.PAGES,{update(index,def.copy(kind=DailyTaskKind.PAGES,requiredPages=def.requiredPages.coerceAtLeast(1),sequenceEnabled=false))},label={Text("قراءة صفحات")})
                }
                if(def.kind==DailyTaskKind.PAGES){
                    OutlinedTextField(def.requiredPages.toString(),{update(index,def.copy(requiredPages=it.filter{c->c.isDigit()}.take(6).toIntOrNull()?:0))},
                        label={Text("لازم يقرأ كام صفحة كاملة؟")},supportingText={Text("التقدم من آيات البوابة بس، مش فتح الصفحة ولا سماع الشيخ")},
                        singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(13.dp))
                }
                OutlinedTextField(def.defaultRewardGems.toString(),{update(index,def.copy(defaultRewardGems=it.filter{c->c.isDigit()}.take(13).toLongOrNull()?:0))},
                    label={Text(if(def.sequenceEnabled)"قيمة اليوم الأول بالجواهر"else"المكافأة بالجواهر")},
                    supportingText={Text("رصيد بس؛ ما تزودش خبرة ولا ليفل ولا ترتيب")},
                    singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(13.dp))
                if(def.kind==DailyTaskKind.LOGIN){
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha=.08f)).padding(12.dp),verticalAlignment=Alignment.CenterVertically){
                        Column(Modifier.weight(1f)){Text("مكافأة متسلسلة كل يوم",fontWeight=FontWeight.Bold)
                        Text(if(def.sequenceEnabled)"اليوم الأول ثم اللي بعده لحد آخر يوم"else"قيمة ثابتة كل يوم",fontSize=12.5.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                        Switch(def.sequenceEnabled,{on->
                            val days=def.sequenceDays.coerceAtLeast(1)
                            val rewards=(0 until days).map{i->def.sequenceRewards.getOrNull(i)?:def.defaultRewardGems*(i+1L)}
                            update(index,def.copy(sequenceEnabled=on,sequenceRewards=rewards))})
                    }
                    if(def.sequenceEnabled){
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            listOf(7,30).forEach{days->FilterChip(def.sequenceDays==days,{
                                val rewards=(0 until days).map{i->def.sequenceRewards.getOrNull(i)?:def.defaultRewardGems*(i+1L)}
                                update(index,def.copy(sequenceDays=days,sequenceRewards=rewards))},label={Text(if(days==7)"7 أيام"else"شهر 30 يوم")})}
                        }
                        OutlinedTextField(def.sequenceDays.toString(),{
                            val days=it.filter{c->c.isDigit()}.take(4).toIntOrNull()?.coerceIn(1,3650)?:1
                            val rewards=(0 until days).map{i->def.sequenceRewards.getOrNull(i)?:def.defaultRewardGems*(i+1L)}
                            update(index,def.copy(sequenceDays=days,sequenceRewards=rewards))},
                            label={Text("مدة التسلسل بالأيام براحتك")},supportingText={Text("اكتب 7 أو 30 أو أي مدة تانية")},
                            singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(13.dp))
                        Text("قيمة كل يوم بالجواهر — عدّل أي يوم براحتك",fontWeight=FontWeight.Bold)
                        val shownDays=minOf(def.sequenceDays,62)
                        for(day in 1..shownDays){
                            OutlinedTextField((def.sequenceRewards.getOrNull(day-1)?:def.defaultRewardGems*day).toString(),{text->
                                val rewards=def.sequenceRewards.toMutableList();while(rewards.size<def.sequenceDays)rewards.add(def.defaultRewardGems*(rewards.size+1L))
                                rewards[day-1]=text.filter{c->c.isDigit()}.take(13).toLongOrNull()?:0
                                update(index,def.copy(sequenceRewards=rewards))},
                                label={Text("اليوم ${fmt(day)}")},singleLine=true,
                                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp))
                        }
                        if(def.sequenceDays>shownDays)Text("باقي الأيام لحد ${fmt(def.sequenceDays)} قيمتها بتزيد بنفس قيمة اليوم الأول مضروبة في رقم اليوم، وتقدر تقصر المدة لو عايز تعدل كل يوم بنفسك.",fontSize=12.5.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("لو فات يوم من غير استلام",fontWeight=FontWeight.Bold);Text(if(def.sequenceResetOnMiss)"يرجع لليوم الأول"else"يكمل من مكانه",fontSize=12.5.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)};Switch(def.sequenceResetOnMiss,{update(index,def.copy(sequenceResetOnMiss=it))})}
                        Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("بعد آخر يوم",fontWeight=FontWeight.Bold);Text(if(def.sequenceRepeat)"يبدأ التسلسل من الأول"else"يقف وما ياخدش تاني",fontSize=12.5.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)};Switch(def.sequenceRepeat,{update(index,def.copy(sequenceRepeat=it))})}
                    }
                }
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    OutlinedButton(onClick={if(index>0){val x=drafts.removeAt(index);drafts.add(index-1,x);dirty=true}},enabled=index>0){Text("ارفعها فوق")}
                    OutlinedButton(onClick={if(index<drafts.lastIndex){val x=drafts.removeAt(index);drafts.add(index+1,x);dirty=true}},enabled=index<drafts.lastIndex){Text("نزلها تحت")}
                    TextButton(onClick={deleteIndex=index}){Text("احذف المهمة",color=MaterialTheme.colorScheme.error,fontWeight=FontWeight.Bold)}
                }
            }}
        }
        item{AdminMemorizationTasks(state)}
        item{Column{
            Button(onClick={if(!valid)state.showToast("راجع أسماء المهام والصفحات والقيم وساعة التجديد")else confirmSave=true},enabled=!saving,modifier=Modifier.fillMaxWidth().height(56.dp),shape=RoundedCornerShape(15.dp)){
                Text(if(saving)"بيتحفظ…"else"احفظ كل المهام",fontWeight=FontWeight.Bold,fontSize=16.sp)}
            if(dirty){Spacer(Modifier.height(6.dp));Text("فيه تعديلات لسه ما اتحفظتش.",fontSize=12.5.sp,color=MaterialTheme.colorScheme.error,fontWeight=FontWeight.Bold)}
        }}
    }
    if(confirmResetToday)AdminConfirm(
        text="متأكد إنك عايز تصفّر مهام النهاردة عند كل الناس على الضبط؟ تقدم النهاردة واستلاماتها هيتصفروا عند الكل كإن اليوم لسه بدأ، وكل واحد هيقدر يعمل المهام ويستلم مكافآتها من جديد.",
        confirmLabel="نعم، صفّر على الضبط",destructive=true,
        onDismiss={confirmResetToday=false},
        onConfirm={confirmResetToday=false
            state.resetDailyTasksToday{_,message->
                state.showToast(message)}})
    deleteIndex?.let{index->if(index in drafts.indices)AdminConfirm(
        text="متأكد إنك عايز تحذف مهمة «${drafts[index].title}»؟ هتختفي من عند الناس بعد الحفظ، واللي استلم قبل كده جواهره ما تتمسش.",
        confirmLabel="نعم، احذف",destructive=true,onDismiss={deleteIndex=null},
        onConfirm={drafts.removeAt(index);dirty=true;deleteIndex=null})}
    if(confirmSave)AdminConfirm(
        text="متأكد إنك عايز تحفظ ${fmt(draftConfig.tasks.size)} مهمة؟ التجديد الساعة ${resetHourText(draftConfig.resetHourCairo)} بتوقيت مصر. التعديل يسري على الاستلام الجديد، واللي استلم خلاص ما يتغيرش ولا يستلم مرتين.",
        confirmLabel="نعم، احفظ",destructive=!draftConfig.enabled,onDismiss={confirmSave=false},
        onConfirm={confirmSave=false;saving=true;scope.launch{try{
            state.applyAdminSettings(Api.adminSaveSettings(draftConfig.toJson()))
            state.saveDailyTasksConfig(draftConfig);dirty=false
            state.refreshAdminSettings(force=true);state.refreshConfig();state.showToast("اتحفظت المهام ✓")
        }catch(e:Exception){
            // خادم الناس الحالي لا يعرف التعريفات الجديدة؛ التجريبية تحفظ محليًا بلا رسالة إنجليزية.
            state.saveDailyTasksConfig(draftConfig);dirty=false
            state.showToast("اتحفظت على الجهاز التجريبي، وهتوصل للناس مع خادم النشر")
        }finally{saving=false}}})
}

/** تحكم أدمن مهام الحفظ والمراجعة المنفصلة، ديناميكي بالعربي. */
@Composable
fun AdminMemorizationTasks(state: AppState) {
    var draft by remember(state.memorizationTasksConfig) {
        mutableStateOf(state.memorizationTasksConfig)
    }
    var newTitle by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AdminSectionHeader(
            Icons.Rounded.AutoStories, "مهام الحفظ والمراجعة",
            "منفصلة عن مهام القراءة. ضيف واحذف وعدّل الصفحات والجواهر براحتك، وبتتجدد 12 بالليل بالضبط بتوقيت مصر.",
        )
        GlassCard(Modifier.fillMaxWidth()) {
            Row(
                Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("مهام الحفظ والمراجعة كلها", fontWeight = FontWeight.Bold)
                    Text(
                        if (draft.enabled) "شغالة عند الناس"
                        else "متوقفة، ومفيش استلام جديد",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = draft.enabled, onCheckedChange = {
                    draft = draft.copy(enabled = it)
                })
            }
        }
        draft.tasks.forEachIndexed { index, def ->
            GlassCard(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = def.title,
                        onValueChange = { value ->
                            draft = draft.copy(tasks = draft.tasks.mapIndexed { i, d ->
                                if (i == index) d.copy(title = value) else d
                            })
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("اسم المهمة") },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = def.requiredPages.toString(),
                            onValueChange = { value ->
                                val pages = value.filter { it.isDigit() }
                                    .take(6).toIntOrNull() ?: 1
                                draft = draft.copy(tasks = draft.tasks.mapIndexed { i, d ->
                                    if (i == index) d.copy(requiredPages = pages) else d
                                })
                            },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text("عدد الصفحات") },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number),
                        )
                        OutlinedTextField(
                            value = def.rewardGems.toString(),
                            onValueChange = { value ->
                                val gems = value.filter { it.isDigit() }
                                    .take(13).toLongOrNull() ?: 0L
                                draft = draft.copy(tasks = draft.tasks.mapIndexed { i, d ->
                                    if (i == index) d.copy(rewardGems = gems) else d
                                })
                            },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text("الجواهر") },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("المهمة شغالة", Modifier.weight(1f),
                            fontWeight = FontWeight.Bold)
                        Switch(checked = def.enabled, onCheckedChange = { value ->
                            draft = draft.copy(tasks = draft.tasks.mapIndexed { i, d ->
                                if (i == index) d.copy(enabled = value) else d
                            })
                        })
                        TextButton(onClick = {
                            draft = draft.copy(tasks = draft.tasks
                                .filterIndexed { i, _ -> i != index })
                        }) {
                            Text("احذف المهمة",
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = newTitle,
                onValueChange = { newTitle = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("مهمة حفظ جديدة") },
            )
            Button(
                onClick = {
                    if (newTitle.isBlank()) return@Button
                    draft = draft.copy(tasks = draft.tasks +
                        com.iqra.app.data.MemorizationTaskDefinition(
                            id = "mem_${System.currentTimeMillis()}",
                            title = newTitle.trim(),
                            requiredPages = 1,
                            rewardGems = 1_000,
                            sortOrder = draft.tasks.size,
                        ))
                    newTitle = ""
                },
                modifier = Modifier.height(56.dp),
                shape = RoundedCornerShape(14.dp),
            ) { Text("ضيف", fontWeight = FontWeight.Bold) }
        }
        Button(
            onClick = {
                state.saveMemorizationTasksConfig(draft)
                state.showToast("اتحفظت مهام الحفظ والمراجعة ✓")
            },
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(15.dp),
        ) {
            Text("احفظ مهام الحفظ والمراجعة",
                fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
    }
}
