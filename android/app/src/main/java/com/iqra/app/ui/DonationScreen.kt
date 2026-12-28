package com.iqra.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqra.app.AppState
import com.iqra.app.data.Api
import com.iqra.app.data.DonationValidation
import com.iqra.app.data.PendingDonation
import com.iqra.app.data.egpText
import com.iqra.app.data.fmt
import com.iqra.app.data.longOf
import com.iqra.app.data.strOf
import kotlinx.coroutines.launch
import org.json.JSONObject

private val DonationOrange = Color(0xFFF97316)
private val DonationDeepOrange = Color(0xFFC2410C)

/**
 * خانة «تبرع» قبل «سحب فلوسي»:
 * 1) تبرع للبرنامج من الحد الأدنى اللي حدده الأدمن (افتراضيًا
 * 5,000 جوهرة)، باسم المتبرع أو «فاعل خير».
 * 2) تبرع لشخص بالبريد فقط، بفئات جواهر ومدة بالأيام من يوم
 * واحد (24 ساعة)؛ يكمل الصفحات في المدة فيصرف، أو تنتهي فيرجع.
 * الأدمن يقدر يعطل التبرع كله أو نوعًا واحدًا ويعدل الحد الأدنى.
 * الخصم فوري بعد التأكيد، ومفتاح منع التكرار ثابت لنفس المحاولة.
 */
@Composable
fun DonationTab(state: AppState) {
    val scope = rememberCoroutineScope()
    val me = state.me
    val balance = me?.gems ?: 0L
    val config = state.donationConfig.normalized()
    var mode by remember(config.programAllowed, config.personAllowed) {
        mutableStateOf(if (config.programAllowed) 0 else 1)
    } // 0 برنامج، 1 شخص
    var programAmountText by remember { mutableStateOf("") }
    var anonymous by remember { mutableStateOf(false) }
    var recipientEmail by remember { mutableStateOf("") }
    var personAmountText by remember { mutableStateOf("") }
    var pagesText by remember { mutableStateOf("") }
    var durationDaysText by remember { mutableStateOf("1") }
    var confirmProgram by remember { mutableStateOf(false) }
    var confirmPerson by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var success by remember { mutableStateOf("") }

    // مفاتيح منع التكرار محفوظة على القرص في Store قبل الإرسال:
    // قتل التطبيق أو قطع الرد بعد تنفيذ الخادم ما يخصمش مرتين.

    val programAmount = programAmountText.toLongOrNull() ?: 0L
    val personAmount = personAmountText.toLongOrNull() ?: 0L
    val requiredPages = pagesText.toIntOrNull() ?: 0
    val durationDays = durationDaysText.toIntOrNull() ?: 0
    val ownEmail = me?.email?.ifBlank {
        me.username.takeIf { it.contains("@") } ?: ""
    } ?: ""
    val programError = DonationValidation.programError(
        programAmount, balance, config.minGems,
    )
    val personError = DonationValidation.personError(
        recipientEmail = recipientEmail,
        ownEmail = ownEmail,
        amountGems = personAmount,
        requiredPages = requiredPages,
        durationDays = durationDays,
        balanceGems = balance,
        minGems = config.minGems,
        maxDurationDays = config.maxDurationDays,
    )

    fun applyServerBalance(response: JSONObject) {
        if (response.has("user") || response.has("me") ||
            response.has("gems")) {
            state.applyMe(response)
        }
    }

    Column(Modifier.verticalScroll(rememberScrollState())) {
        Box(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(
                    Brush.linearGradient(
                        listOf(DonationOrange, DonationDeepOrange),
                    ),
                )
                .border(1.5.dp, Color(0xFFFDBA74), RoundedCornerShape(26.dp))
                .padding(18.dp),
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(52.dp).clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.20f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Favorite,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "تبرع بجواهرك",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 24.sp,
                        )
                        Text(
                            "رصيدك ${fmt(balance)} جوهرة = " +
                                egpText(balance, state.gemsPerEgp),
                            color = Color.White.copy(alpha = 0.92f),
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                        )
                    }
                    GemIcon(Modifier.size(34.dp))
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "اتبرع للبرنامج أو شجع شخص يقرأ صفحات من القرآن. " +
                        "الخصم بيحصل فورًا بعد التأكيد.",
                    color = Color.White,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                )
            }
        }


        val outgoing = me?.outgoingDonations.orEmpty()
        if (outgoing.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            SectionTitle("تبرعات جاري التنفيذ")
            Text(
                "دي التبرعات اللي بعتها لشخص ولسه بيقرأ عشان يستلمها.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 20.sp,
            )
            Spacer(Modifier.height(8.dp))
            outgoing.forEach { donation ->
                GlassCard(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(42.dp).clip(CircleShape)
                                    .background(DonationOrange.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Rounded.Person,
                                    contentDescription = null,
                                    tint = DonationDeepOrange,
                                    modifier = Modifier.size(25.dp),
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    donation.recipientName,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 16.sp,
                                    maxLines = 1,
                                )
                                Text(
                                    "متبرع له عشان يقرأ " +
                                        "${fmt(donation.requiredPages)} صفحة",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 13.sp,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        fmt(donation.amountGems),
                                        fontWeight = FontWeight.ExtraBold,
                                        color = DonationDeepOrange,
                                        fontSize = 17.sp,
                                        maxLines = 1,
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    GemIcon(Modifier.size(21.dp))
                                }
                                Text(
                                    "قيمة التبرع",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        DonationProgressBar(donation.progress)
                        Spacer(Modifier.height(7.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "قرأ ${donationPagesText(donation.completedPages)} صفحة",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF0E6B4F),
                            )
                            Text(
                                "فاضل ${donationPagesText(donation.remainingPages)} صفحة",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = DonationDeepOrange,
                            )
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            donationCountdownText(donation),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                .border(1.dp, DonationOrange.copy(alpha = 0.55f), RoundedCornerShape(50))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf("تبرع للبرنامج", "تبرع لشخص").forEachIndexed { index, label ->
                val allowed = if (index == 0) {
                    config.programAllowed
                } else {
                    config.personAllowed
                }
                val selected = mode == index && allowed
                Box(
                    Modifier.weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (selected) {
                                Brush.linearGradient(
                                    listOf(DonationOrange, DonationDeepOrange),
                                )
                            } else {
                                Brush.linearGradient(
                                    listOf(Color.Transparent, Color.Transparent),
                                )
                            },
                        )
                        .clickable(enabled = allowed) {
                            mode = index
                            error = ""
                            success = ""
                        }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = when {
                            selected -> Color.White
                            !allowed -> MaterialTheme.colorScheme.onSurfaceVariant
                                .copy(alpha = 0.45f)
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        if (!config.enabled || (!config.programAllowed &&
                !config.personAllowed)) {
            Box(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.10f))
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.error.copy(alpha = 0.40f),
                        RoundedCornerShape(16.dp),
                    )
                    .padding(14.dp),
            ) {
                Text(
                    "التبرع واقف مؤقتًا من الإدارة. تقدر تكمل قراءة " +
                        "وتجمع جواهر، والتبرع هيرجع أول ما الإدارة تشغله.",
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                )
            }
            Spacer(Modifier.height(12.dp))
        } else if (!config.programAllowed || !config.personAllowed) {
            Text(
                if (!config.programAllowed) {
                    "تبرع البرنامج واقف مؤقتًا، وتبرع الأشخاص شغال."
                } else {
                    "تبرع الأشخاص واقف مؤقتًا، وتبرع البرنامج شغال."
                },
                color = DonationDeepOrange,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
            )
            Spacer(Modifier.height(10.dp))
        }
        if (success.isNotBlank()) {
            Box(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF0E6B4F).copy(alpha = 0.14f))
                    .border(1.dp, Color(0xFF0E6B4F).copy(alpha = 0.45f),
                        RoundedCornerShape(16.dp))
                    .padding(14.dp),
            ) {
                Text(
                    success,
                    color = Color(0xFF0E6B4F),
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                )
            }
            Spacer(Modifier.height(12.dp))
        }
        if (error.isNotBlank()) {
            Text(
                error,
                color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                lineHeight = 22.sp,
            )
            Spacer(Modifier.height(10.dp))
        }

        if (mode == 0 && config.programAllowed) {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        "تبرع للبرنامج",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 19.sp,
                    )
                    Text(
                        "أقل تبرع ${fmt(config.minGems)} جوهرة. تبرعك هيظهر في " +
                            "إثبات سحب باسمك، أو «فاعل خير» " +
                            "لو اخترت تتبرع من غير اسمك.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                    )
                    Spacer(Modifier.height(14.dp))
                    OutlinedTextField(
                        value = programAmountText,
                        onValueChange = {
                            programAmountText = it.filter { c -> c.isDigit() }
                                .take(15)
                            error = ""
                            success = ""
                        },
                        label = { Text("عدد الجواهر") },
                        placeholder = { Text(fmt(config.minGems)) },
                        supportingText = {
                            Text(
                                when {
                                    programAmountText.isEmpty() ->
                                        "أقل تبرع ${fmt(config.minGems)} جوهرة"
                                    programError != null -> programError
                                    else -> "= ${egpText(programAmount, state.gemsPerEgp)}"
                                },
                            )
                        },
                        isError = programAmountText.isNotEmpty() &&
                            programError != null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(DonationOrange.copy(alpha = 0.10f))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "اتبرع من غير اسمي",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp,
                            )
                            Text(
                                if (anonymous) {
                                    "هيظهر في الإثباتات باسم «فاعل خير»"
                                } else {
                                    "هيظهر في الإثباتات باسمك"
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp,
                            )
                        }
                        Switch(
                            checked = anonymous,
                            onCheckedChange = {
                                anonymous = it
                                error = ""
                                success = ""
                            },
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = { confirmProgram = true },
                        enabled = !sending && config.programAllowed && programError == null,
                        modifier = Modifier.fillMaxWidth().height(58.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DonationOrange,
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(
                            Icons.Rounded.Favorite,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (sending) "بيتنفذ التبرع…" else "تبرع للبرنامج",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.sp,
                        )
                    }
                }
            }
        } else if (config.personAllowed) {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        "تبرع لشخص معين",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 19.sp,
                    )
                    Text(
                        "اكتب بريد الشخص بس، واختار فئة جواهر أو اكتب " +
                            "عدد براحتك، وحدد المدة بالأيام. الجواهر هتتخصم " +
                            "منك فورًا وتفضل معلقة عنده؛ لو قرأ الصفحات " +
                            "المطلوبة قبل المدة ما تخلص تنزل في رصيده، " +
                            "ولو المدة خلصت ترجع لك.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                    )
                    Spacer(Modifier.height(14.dp))
                    OutlinedTextField(
                        value = recipientEmail,
                        onValueChange = {
                            recipientEmail = it.trim().take(254)
                            error = ""
                            success = ""
                        },
                        label = { Text("بريد المستلم") },
                        placeholder = { Text("name@example.com") },
                        supportingText = {
                            Text("بالبريد فقط، مش بالـID")
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "فئات جاهزة أو اكتب العدد براحتك",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    DonationValidation.AMOUNT_PRESETS.chunked(4).forEach { row ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            row.forEach { preset ->
                                val selected = personAmount == preset
                                Box(
                                    Modifier.weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (selected) DonationOrange
                                            else DonationOrange.copy(alpha = 0.10f),
                                        )
                                        .border(
                                            1.dp,
                                            DonationOrange.copy(alpha = 0.65f),
                                            RoundedCornerShape(14.dp),
                                        )
                                        .clickable {
                                            personAmountText = preset.toString()
                                            error = ""
                                            success = ""
                                        }
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            fmt(preset),
                                            color = if (selected) Color.White
                                            else DonationDeepOrange,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        GemIcon(Modifier.size(15.dp))
                                    }
                                }
                            }
                            repeat(4 - row.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = personAmountText,
                            onValueChange = {
                                personAmountText = it.filter { c -> c.isDigit() }
                                    .take(15)
                                error = ""
                                success = ""
                            },
                            label = { Text("عدد الجواهر") },
                            placeholder = { Text(fmt(config.minGems)) },
                            supportingText = {
                                Text(
                                    if (personAmount > 0) {
                                        "= ${egpText(personAmount, state.gemsPerEgp)}"
                                    } else {
                                        "أقل تبرع ${fmt(config.minGems)}"
                                    },
                                )
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                            ),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                        )
                        OutlinedTextField(
                            value = pagesText,
                            onValueChange = {
                                pagesText = it.filter { c -> c.isDigit() }
                                    .take(6)
                                error = ""
                                success = ""
                            },
                            label = { Text("عدد الصفحات") },
                            placeholder = { Text("1") },
                            supportingText = { Text("من صفحة واحدة") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                            ),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "مدة التبرع بالأيام",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                    )
                    Text(
                        "أقل مدة يوم واحد = 24 ساعة من لحظة التبرع، " +
                            "وأقصى مدة ${fmt(config.maxDurationDays)} يوم. " +
                            "لو ما خلصش الصفحات قبل ما تخلص، الجواهر ترجع لك.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DonationValidation.DURATION_DAY_PRESETS
                            .filter { it <= config.maxDurationDays }
                            .forEach { preset ->
                            val selected = durationDays == preset
                            Box(
                                Modifier.weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (selected) DonationOrange
                                        else DonationOrange.copy(alpha = 0.10f),
                                    )
                                    .border(
                                        1.dp,
                                        DonationOrange.copy(alpha = 0.65f),
                                        RoundedCornerShape(14.dp),
                                    )
                                    .clickable {
                                        durationDaysText = preset.toString()
                                        error = ""
                                        success = ""
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    when (preset) {
                                        1 -> "يوم"
                                        2 -> "يومين"
                                        else -> "${fmt(preset)} أيام"
                                    },
                                    color = if (selected) Color.White
                                    else DonationDeepOrange,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = durationDaysText,
                        onValueChange = {
                            durationDaysText = it.filter { c -> c.isDigit() }
                                .take(2)
                            error = ""
                            success = ""
                        },
                        label = { Text("أو اكتب عدد الأيام براحتك") },
                        placeholder = { Text("1") },
                        supportingText = {
                            Text(
                                when {
                                    durationDays > config.maxDurationDays ->
                                        "أقصى مدة ${fmt(config.maxDurationDays)} يوم"
                                    durationDays >= 1 ->
                                        "المدة ${fmt(durationDays)} يوم من لحظة التأكيد"
                                    else -> "أقل مدة يوم واحد = 24 ساعة"
                                },
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )
                    if ((recipientEmail.isNotBlank() ||
                            personAmountText.isNotBlank() ||
                            pagesText.isNotBlank() ||
                            durationDaysText.isNotBlank()) && personError != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            personError,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = { confirmPerson = true },
                        enabled = !sending && config.personAllowed && personError == null,
                        modifier = Modifier.fillMaxWidth().height(58.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DonationOrange,
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(
                            Icons.Rounded.Person,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (sending) "بيتنفذ التبرع…" else "تبرع للشخص ده",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.sp,
                        )
                    }
                }
            }
        }

        val pending = me?.pendingDonations.orEmpty()
        if (pending.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            SectionTitle("تبرعات معلقة ليك")
            pending.forEach { donation ->
                GlassCard(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.MenuBook,
                                contentDescription = null,
                                tint = DonationOrange,
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "تبرع من ${donation.donorName}",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp,
                                )
                                Text(
                                    "اقرأ ${fmt(donation.requiredPages)} صفحة " +
                                        "عشان تنزل الجواهر في رصيدك",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 13.sp,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    fmt(donation.amountGems),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = DonationDeepOrange,
                                    fontSize = 16.sp,
                                )
                                Spacer(Modifier.width(4.dp))
                                GemIcon(Modifier.size(20.dp))
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        DonationProgressBar(donation.progress)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            donationProgressText(
                                donation.completedPages,
                                donation.requiredPages,
                            ),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            donationCountdownText(donation),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = DonationDeepOrange,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }

    if (confirmProgram) {
        AlertDialog(
            onDismissRequest = { if (!sending) confirmProgram = false },
            title = {
                Text("تأكيد التبرع للبرنامج", fontWeight = FontWeight.ExtraBold)
            },
            text = {
                Text(
                    "هتتبرع بـ${fmt(programAmount)} جوهرة = " +
                        "${egpText(programAmount, state.gemsPerEgp)} للبرنامج.\n\n" +
                        "الخصم هيحصل فورًا من رصيدك، والتبرع هيظهر في " +
                        "إثبات سحب " +
                        if (anonymous) "باسم «فاعل خير»." else "باسمك.",
                    lineHeight = 24.sp,
                )
            },
            confirmButton = {
                Button(
                    enabled = !sending && config.programAllowed && programError == null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DonationOrange,
                        contentColor = Color.White,
                    ),
                    onClick = {
                        val signature = "$programAmount|$anonymous"
                        val key = state.store.pendingIdempotencyKey(
                            state.me?.username.orEmpty(),
                            "donate_program", signature,
                        )
                        val before = state.me
                        confirmProgram = false
                        sending = true
                        error = ""
                        success = ""
                        before?.let {
                            state.me = it.copy(
                                gems = (it.gems - programAmount)
                                    .coerceAtLeast(0),
                            )
                        }
                        scope.launch {
                            try {
                                val response = Api.donateToProgram(
                                    amountGems = programAmount,
                                    anonymous = anonymous,
                                    idempotencyKey = key,
                                )
                                applyServerBalance(response)
                                val row = response.optJSONObject("donation")
                                    ?: response.optJSONObject("proof")
                                    ?: JSONObject()
                                        .put("kind", "program_donation")
                                        .put(
                                            "id",
                                            response.strOf(
                                                "id", "donation_id",
                                            ).ifBlank { key },
                                        )
                                        .put("amount_gems", programAmount)
                                        .put("anonymous", anonymous)
                                        .put(
                                            "display_name",
                                            if (anonymous) "فاعل خير"
                                            else before?.displayName.orEmpty(),
                                        )
                                        .put(
                                            "created_at",
                                            response.strOf("created_at"),
                                        )
                                state.prependProgramDonationProof(row)
                                programAmountText = ""
                                anonymous = false
                                state.store.clearPendingIdempotencyKey(
                                    state.me?.username.orEmpty(),
                                    "donate_program", signature,
                                )
                                success = "ربنا يتقبل منك 🧡 تبرعك للبرنامج " +
                                    "اتنفذ وظهر في إثبات سحب."
                                state.refreshProofs()
                                state.pollOnce()
                            } catch (e: Exception) {
                                state.me = before
                                error = e.message
                                    ?: "معرفناش ننفذ التبرع، حاول تاني"
                            } finally {
                                sending = false
                            }
                        }
                    },
                ) { Text("أيوه، اتبرع دلوقتي") }
            },
            dismissButton = {
                TextButton(
                    enabled = !sending,
                    onClick = { confirmProgram = false },
                ) { Text("إلغاء") }
            },
        )
    }

    if (confirmPerson) {
        AlertDialog(
            onDismissRequest = { if (!sending) confirmPerson = false },
            title = {
                Text("تأكيد التبرع لشخص", fontWeight = FontWeight.ExtraBold)
            },
            text = {
                Text(
                    "هتتبرع بـ${fmt(personAmount)} جوهرة = " +
                        "${egpText(personAmount, state.gemsPerEgp)} " +
                        "لصاحب البريد:\n${recipientEmail.trim().lowercase()}\n\n" +
                        "الخصم فوري من رصيدك ومفيش إلغاء منك. " +
                        "المدة ${fmt(durationDays)} يوم من لحظة التأكيد، " +
                        "وأقل مدة يوم واحد = 24 ساعة. الجواهر هتفضل " +
                        "معلقة عند المستلم، ولو قرأ ${fmt(requiredPages)} " +
                        "صفحة قراءة فعلية قبل المدة ما تخلص تنزل في " +
                        "رصيده، ولو المدة خلصت قبلها ترجع لك.\n\n" +
                        "اتأكد من البريد كويس قبل ما تأكد.",
                    lineHeight = 24.sp,
                )
            },
            confirmButton = {
                Button(
                    enabled = !sending && config.personAllowed && personError == null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DonationOrange,
                        contentColor = Color.White,
                    ),
                    onClick = {
                        val email = recipientEmail.trim().lowercase()
                        val signature = "$email|$personAmount|$requiredPages|$durationDays"
                        val key = state.store.pendingIdempotencyKey(
                            state.me?.username.orEmpty(),
                            "donate_person", signature,
                        )
                        val before = state.me
                        confirmPerson = false
                        sending = true
                        error = ""
                        success = ""
                        before?.let {
                            state.me = it.copy(
                                gems = (it.gems - personAmount)
                                    .coerceAtLeast(0),
                            )
                        }
                        scope.launch {
                            try {
                                val response = Api.donateToPerson(
                                    recipientEmail = email,
                                    amountGems = personAmount,
                                    requiredPages = requiredPages,
                                    durationDays = durationDays,
                                    idempotencyKey = key,
                                )
                                applyServerBalance(response)
                                val created = response.optJSONObject("donation")
                                    ?: response.optJSONObject("outgoing_donation")
                                    ?: JSONObject()
                                val createdId = created.strOf(
                                    "id", "_id", "donation_id",
                                ).ifBlank {
                                    response.strOf("id", "donation_id")
                                        .ifBlank { key }
                                }
                                val recipientName = created.strOf(
                                    "recipient_name",
                                    "recipient_display_name", "to_name",
                                    "display_name", "name",
                                ).ifBlank {
                                    response.strOf(
                                        "recipient_name",
                                        "recipient_display_name",
                                    ).ifBlank { "المستلم" }
                                }
                                val createdAt = com.iqra.app.data
                                    .parseServerMillis(
                                        created.strOf("created_at")
                                            .ifBlank {
                                                response.strOf("created_at")
                                            },
                                    ).takeIf { it > 0 }
                                    ?: System.currentTimeMillis()
                                val expiresAt = com.iqra.app.data
                                    .parseServerMillis(
                                        created.strOf("expires_at")
                                            .ifBlank {
                                                response.strOf("expires_at")
                                            },
                                    ).takeIf { it > 0 }
                                    ?: createdAt + durationDays.toLong() *
                                        24 * 60 * 60 * 1000
                                state.me?.let { current ->
                                    if (current.outgoingDonations.none {
                                            it.id == createdId
                                        }) {
                                        state.me = current.copy(
                                            outgoingDonations =
                                                listOf(
                                                    PendingDonation(
                                                        id = createdId,
                                                        donorName =
                                                            current.displayName,
                                                        recipientName =
                                                            recipientName,
                                                        amountGems =
                                                            personAmount,
                                                        requiredPages =
                                                            requiredPages,
                                                        completedPages = 0.0,
                                                        durationDays =
                                                            durationDays,
                                                        createdAtMs = createdAt,
                                                        expiresAtMs = expiresAt,
                                                    ),
                                                ) + current.outgoingDonations,
                                        )
                                    }
                                }
                                recipientEmail = ""
                                personAmountText = ""
                                pagesText = ""
                                durationDaysText = "1"
                                state.store.clearPendingIdempotencyKey(
                                    state.me?.username.orEmpty(),
                                    "donate_person", signature,
                                )
                                success = "ربنا يتقبل منك 🧡 التبرع اتخصم " +
                                    "وبقى معلق عند المستلم لمدة " +
                                    "${fmt(durationDays)} يوم لحد ما يقرأ " +
                                    "${fmt(requiredPages)} صفحة، ولو المدة " +
                                    "خلصت قبلها هترجع لك الجواهر. " +
                                    "وتقدر تتابع تقدمه من «تبرعات جاري التنفيذ»."
                                state.pollOnce()
                            } catch (e: Exception) {
                                state.me = before
                                error = e.message
                                    ?: "معرفناش ننفذ التبرع، حاول تاني"
                            } finally {
                                sending = false
                            }
                        }
                    },
                ) { Text("أيوه، اخصم واتبرع") }
            },
            dismissButton = {
                TextButton(
                    enabled = !sending,
                    onClick = { confirmPerson = false },
                ) { Text("راجع البيانات") }
            },
        )
    }
}

@Composable
fun DonationProgressBar(progress: Float) {
    Box(
        Modifier.fillMaxWidth().height(12.dp)
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Box(
            Modifier.fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(12.dp)
                .clip(RoundedCornerShape(50))
                .background(
                    Brush.horizontalGradient(
                        listOf(DonationOrange, Color(0xFFFBBF24)),
                    ),
                ),
        )
    }
}

fun donationPagesText(pages: Double): String {
    val safe = pages.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
    return if (safe % 1.0 == 0.0) {
        fmt(safe.toLong())
    } else {
        String.format(java.util.Locale.US, "%.1f", safe)
    }
}

fun donationProgressText(completedPages: Double, requiredPages: Int): String {
    val remaining = (requiredPages - completedPages).coerceAtLeast(0.0)
    return "خلصت ${donationPagesText(completedPages)} من " +
        "${fmt(requiredPages)} صفحة • فاضل ${donationPagesText(remaining)} صفحة"
}

@Composable
fun donationCountdownText(donation: PendingDonation): String {
    var nowMs by remember(donation.id, donation.expiresAtMs) {
        mutableStateOf(System.currentTimeMillis())
    }
    LaunchedEffect(donation.id, donation.expiresAtMs) {
        while (donation.expiresAtMs > System.currentTimeMillis()) {
            kotlinx.coroutines.delay(1_000)
            nowMs = System.currentTimeMillis()
        }
        nowMs = System.currentTimeMillis()
    }
    if (donation.expiresAtMs <= 0L) {
        return "المدة ${fmt(donation.durationDays)} يوم من لحظة التبرع"
    }
    val remainingMs = donation.expiresAtMs - nowMs
    if (remainingMs <= 0L) {
        return "المدة خلصت، والجواهر بترجع لصاحبها"
    }
    val totalSeconds = (remainingMs + 999) / 1000
    val days = totalSeconds / 86_400
    val hours = (totalSeconds % 86_400) / 3_600
    val minutes = (totalSeconds % 3_600) / 60
    val seconds = totalSeconds % 60
    fun unit(n: Long, one: String, two: String, few: String, many: String) =
        when {
            n == 1L -> one
            n == 2L -> two
            n in 3..10 -> "${fmt(n)} $few"
            else -> "${fmt(n)} $many"
        }
    val parts = mutableListOf<String>()
    if (days > 0) parts += unit(days, "يوم", "يومين", "أيام", "يوم")
    if (hours > 0) parts += unit(hours, "ساعة", "ساعتين", "ساعات", "ساعة")
    if (minutes > 0) parts += unit(minutes, "دقيقة", "دقيقتين", "دقائق", "دقيقة")
    if (seconds > 0 || parts.isEmpty()) {
        parts += unit(seconds, "ثانية", "ثانيتين", "ثواني", "ثانية")
    }
    return "فاضل على انتهاء المدة: " + parts.joinToString(" و")
}

/** شريط التبرع المعلق تحت المايك والسماع في خانة القراءة. */
@Composable
fun PendingDonationReadingBar(state: AppState, modifier: Modifier = Modifier) {
    val pending = state.me?.pendingDonations.orEmpty()
    val donation = pending.firstOrNull() ?: return
    Box(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0xFF7C2D12), DonationDeepOrange, DonationOrange),
                ),
            )
            .border(1.5.dp, Color(0xFFFDBA74), RoundedCornerShape(18.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "تبرع من ${donation.donorName}",
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                if (pending.size > 1) {
                    Text(
                        "+${fmt(pending.size - 1)} تبرع معلق",
                        color = Color(0xFFFFEDD5),
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    fmt(donation.amountGems),
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.sp,
                    maxLines = 1,
                )
                Spacer(Modifier.width(4.dp))
                GemIcon(Modifier.size(20.dp))
            }
            Spacer(Modifier.height(7.dp))
            Box(
                Modifier.fillMaxWidth().height(9.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.28f)),
            ) {
                Box(
                    Modifier.fillMaxWidth(donation.progress)
                        .height(9.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFFFDE68A)),
                )
            }
            Spacer(Modifier.height(5.dp))
            Text(
                donationProgressText(
                    donation.completedPages,
                    donation.requiredPages,
                ) + " • " + donationCountdownText(donation),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
