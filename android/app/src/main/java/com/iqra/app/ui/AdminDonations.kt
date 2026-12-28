package com.iqra.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqra.app.AppState
import com.iqra.app.data.Api
import com.iqra.app.data.DonationConfig
import com.iqra.app.data.egpText
import com.iqra.app.data.fmt
import com.iqra.app.data.items
import com.iqra.app.data.longOf
import com.iqra.app.data.parseServerMillis
import com.iqra.app.data.relativeTime
import com.iqra.app.data.strOf
import kotlinx.coroutines.launch
import org.json.JSONObject

private val AdminDonationOrange = Color(0xFFF97316)
private val AdminDonationDeepOrange = Color(0xFFC2410C)

private fun donationStatusLabel(status: String): String =
    when (status.lowercase()) {
        "completed", "paid", "done" -> "اكتمل واتصرف"
        "expired", "refunded" -> "المدة خلصت ورجعت الجواهر"
        "cancelled", "canceled" -> "اتلغى ورجعت الجواهر"
        "rejected" -> "اترفض"
        else -> "معلق لسه بيقرأ"
    }

private fun donationStatusColor(status: String): Color =
    when (status.lowercase()) {
        "completed", "paid", "done" -> Color(0xFF0E6B4F)
        "expired", "refunded", "cancelled", "canceled", "rejected" ->
            Color(0xFFB3261E)
        else -> AdminDonationDeepOrange
    }

private fun isPendingDonation(row: JSONObject): Boolean =
    row.strOf("status").lowercase() in setOf("pending", "active", "")

private fun isCompletedDonationExpired(row: JSONObject): Boolean {
    if (row.strOf("status").lowercase() !in setOf(
            "completed", "paid", "done", "expired", "refunded",
            "cancelled", "canceled",
        )) return false
    val completedMs = parseServerMillis(
        row.strOf(
            "completed_at", "paid_at", "refunded_at", "expired_at",
            "cancelled_at", "updated_at", "created_at",
        ),
    )
    return completedMs > 0 &&
        System.currentTimeMillis() - completedMs >
        30L * 24 * 60 * 60 * 1000
}

/**
 * خانة «التبرع» في الأدمن: تحكم كامل وإحصائيات وسجل تبرعات
 * الناس لبعضها. تبرع الشخص لا يظهر في إثباتات السحب أبدًا؛
 * تفاصيله هنا وللأدمن فقط.
 */
@Composable
fun AdminDonations(state: AppState) {
    val scope = rememberCoroutineScope()
    val savedConfig = state.donationConfig.normalized()
    var enabled by remember(savedConfig) { mutableStateOf(savedConfig.enabled) }
    var programEnabled by remember(savedConfig) {
        mutableStateOf(savedConfig.programEnabled)
    }
    var personEnabled by remember(savedConfig) {
        mutableStateOf(savedConfig.personEnabled)
    }
    var minGemsText by remember(savedConfig) {
        mutableStateOf(savedConfig.minGems.toString())
    }
    var maxDaysText by remember(savedConfig) {
        mutableStateOf(savedConfig.maxDurationDays.toString())
    }
    var configDirty by remember { mutableStateOf(false) }
    var confirmSaveConfig by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("all") }
    var busy by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf("") }
    var cancelTarget by remember { mutableStateOf<JSONObject?>(null) }
    var deleteTarget by remember { mutableStateOf<JSONObject?>(null) }
    var confirmDeleteTerminal by remember { mutableStateOf(false) }
    var confirmDeleteNotifications by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        state.refreshAdminDonations()
        state.refreshAdminStats()
    }
    LaunchedEffect(query) {
        kotlinx.coroutines.delay(350)
        state.refreshAdminDonations(query.trim())
    }

    val allRows = state.adminPersonDonations
        .filter { !isCompletedDonationExpired(it) }
    val rows = allRows.filter { row ->
        when (statusFilter) {
            "pending" -> isPendingDonation(row)
            "completed" -> row.strOf("status").lowercase() in
                setOf("completed", "paid", "done")
            "cancelled" -> row.strOf("status").lowercase() in
                setOf("cancelled", "canceled", "expired", "refunded")
            else -> true
        }
    }
    val stats = state.adminDonationStats
        ?.optJSONObject("stats") ?: state.adminDonationStats
    val adminStats = state.adminStats?.optJSONObject("stats") ?: state.adminStats
    fun statLong(vararg keys: String): Long? {
        for (source in listOf(stats, adminStats)) {
            if (source == null) continue
            for (key in keys) {
                if (source.has(key) && !source.isNull(key)) {
                    return source.longOf(key)
                }
            }
        }
        return null
    }
    val programTotal = statLong(
        "program_donations_total_gems", "donations_total_gems",
        "program_donation_gems", "donation_gems_total",
    )
    val pendingRows = allRows.filter { isPendingDonation(it) }
    val pendingGems = statLong(
        "pending_person_donations_gems",
        "person_donations_pending_gems",
        "pending_donations_gems",
    ) ?: pendingRows.sumOf { it.longOf("amount_gems", "gems", "amount") }
    val completedGems = statLong(
        "person_donations_completed_gems",
        "completed_person_donations_gems",
    ) ?: allRows.filter {
        it.strOf("status").lowercase() in setOf("completed", "paid", "done")
    }.sumOf { it.longOf("amount_gems", "gems", "amount") }
    val cancelledGems = statLong(
        "person_donations_cancelled_gems",
        "cancelled_person_donations_gems",
    ) ?: allRows.filter {
        it.strOf("status").lowercase() in
            setOf("cancelled", "canceled", "expired", "refunded")
    }.sumOf { it.longOf("amount_gems", "gems", "amount") }
    val minGems = minGemsText.toLongOrNull() ?: 0L
    val maxDays = maxDaysText.toIntOrNull() ?: 0
    val configValid = minGems in 1..DonationConfig.MAX_MIN_GEMS &&
        maxDays in 1..DonationConfig.HARD_MAX_DURATION_DAYS

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            AdminPanel {
                Column(Modifier.padding(16.dp)) {
                    AdminSectionHeader(
                        Icons.Rounded.Favorite,
                        "التحكم في التبرع",
                        "شغّل أو عطّل الكل أو نوعًا واحدًا وحدد أقل تبرع",
                    )
                    Spacer(Modifier.height(14.dp))
                    DonationSwitchRow(
                        title = "التبرع كله",
                        subtitle = if (enabled) {
                            "شغال حسب اختيارات النوعين تحت"
                        } else {
                            "متعطل كله عند الناس"
                        },
                        checked = enabled,
                        onCheckedChange = {
                            enabled = it
                            configDirty = true
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    DonationSwitchRow(
                        title = "تبرع البرنامج",
                        subtitle = "يظهر في إثبات سحب، " +
                            "والمجهول يظهر «فاعل خير»",
                        checked = programEnabled,
                        enabledSwitch = enabled,
                        onCheckedChange = {
                            programEnabled = it
                            configDirty = true
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    DonationSwitchRow(
                        title = "تبرع الأشخاص",
                        subtitle = "ما يظهرش في إثباتات السحب خالص، " +
                            "وتفاصيله هنا للأدمن بس",
                        checked = personEnabled,
                        enabledSwitch = enabled,
                        onCheckedChange = {
                            personEnabled = it
                            configDirty = true
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = minGemsText,
                            onValueChange = {
                                minGemsText = it.filter { c -> c.isDigit() }
                                    .take(12)
                                configDirty = true
                            },
                            label = { Text("الحد الأدنى للتبرع بالجواهر") },
                            supportingText = {
                                Text(
                                    "الافتراضي 5,000 جوهرة = " +
                                        egpText(5_000, state.gemsPerEgp),
                                )
                            },
                            isError = minGemsText.isNotEmpty() && !configValid,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                            ),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(13.dp),
                        )
                        Button(
                            onClick = { confirmSaveConfig = true },
                            enabled = !busy && configDirty && configValid,
                            modifier = Modifier.height(58.dp),
                            shape = RoundedCornerShape(13.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AdminDonationOrange,
                                contentColor = Color.White,
                            ),
                        ) {
                            Text("احفظ", fontWeight = FontWeight.ExtraBold)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = maxDaysText,
                        onValueChange = {
                            maxDaysText = it.filter { c -> c.isDigit() }.take(2)
                            configDirty = true
                        },
                        label = { Text("الحد الأقصى لمدة تبرع شخص بالأيام") },
                        supportingText = {
                            Text(
                                "الافتراضي 30 يوم، وهو نفس حد " +
                                    "«شجّع ابنك وبنتك». التبرعات الجارية " +
                                    "مدتها ما تتغيرش.",
                            )
                        },
                        isError = maxDaysText.isNotEmpty() &&
                            maxDays !in 1..DonationConfig.HARD_MAX_DURATION_DAYS,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(13.dp),
                    )
                    if (configDirty) {
                        Text(
                            "فيه تعديلات لسه ما اتحفظتش",
                            color = AdminDonationDeepOrange,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                        )
                    }
                }
            }
        }

        item {
            AdminPanel {
                Column(Modifier.padding(16.dp)) {
                    AdminSectionHeader(
                        Icons.Rounded.Favorite,
                        "إحصائيات التبرع",
                        "تبرع البرنامج والمعلق والمكتمل والملغي",
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AdminDonationStat(
                            "إجمالي تبرع البرنامج",
                            programTotal,
                            state,
                            Modifier.weight(1f),
                        )
                        AdminDonationStat(
                            "معلق لناس لسه بيقروا",
                            pendingGems,
                            state,
                            Modifier.weight(1f),
                            sub = "${fmt(pendingRows.size)} تبرع معلق",
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AdminDonationStat(
                            "اكتمل واتصرف للناس",
                            completedGems,
                            state,
                            Modifier.weight(1f),
                        )
                        AdminDonationStat(
                            "اتلغى ورجع للمتبرعين",
                            cancelledGems,
                            state,
                            Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        item {
            AdminPanel {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "سجل تبرعات الناس لبعضها",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 17.sp,
                            )
                            Text(
                                "مين وبريده ولمين وبريده وكام جوهرة " +
                                    "وكام صفحة والحالة. المكتمل يختفي " +
                                    "بعد شهر كحد أقصى، والمعلق يفضل موجود.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                            )
                        }
                        if (pendingRows.isNotEmpty()) {
                            Box(
                                Modifier.clip(RoundedCornerShape(50))
                                    .background(AdminDonationOrange)
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    "${fmt(pendingRows.size)} معلق",
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it.take(254) },
                        label = { Text("ابحث ببريد المتبرع أو المستلم") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, contentDescription = null)
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(13.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        listOf(
                            "all" to "الكل",
                            "pending" to "معلق",
                            "completed" to "اكتمل",
                            "cancelled" to "اتلغى",
                        ).forEach { (key, label) ->
                            OutlinedButton(
                                onClick = { statusFilter = key },
                                modifier = Modifier.weight(1f).height(38.dp),
                                shape = RoundedCornerShape(50),
                                contentPadding = PaddingValues(horizontal = 2.dp),
                            ) {
                                Text(
                                    label,
                                    fontSize = 12.sp,
                                    fontWeight = if (statusFilter == key) {
                                        FontWeight.ExtraBold
                                    } else FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { confirmDeleteTerminal = true },
                            enabled = !busy,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(13.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text("احذف السجلات المنتهية", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { confirmDeleteNotifications = true },
                            enabled = !busy,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(13.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text("احذف الإشعارات", fontSize = 12.sp)
                        }
                    }
                    if (localError.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            localError,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                        )
                    }
                }
            }
        }

        if (rows.isEmpty()) {
            item {
                AdminEmpty(
                    Icons.Rounded.Favorite,
                    if (query.isBlank()) {
                        "لسه مفيش تبرعات من ناس لناس"
                    } else {
                        "مفيش تبرعات بالبريد ده"
                    },
                )
            }
        } else {
            items(rows, key = {
                it.strOf("id", "_id", "donation_id").ifBlank { it.toString() }
            }) { row ->
                AdminPersonDonationCard(
                    state = state,
                    row = row,
                    busy = busy,
                    onCancel = { cancelTarget = row },
                    onDelete = { deleteTarget = row },
                )
            }
        }
    }

    if (confirmSaveConfig) {
        AdminConfirm(
            text = "متأكد من حفظ تحكم التبرع؟\n" +
                "التبرع كله: ${if (enabled) "شغال" else "متعطل"}\n" +
                "تبرع البرنامج: ${if (programEnabled) "شغال" else "متعطل"}\n" +
                "تبرع الأشخاص: ${if (personEnabled) "شغال" else "متعطل"}\n" +
                "الحد الأدنى: ${fmt(minGems)} جوهرة\n" +
                "الحد الأقصى للمدة: ${fmt(maxDays)} يوم، " +
                "وينطبق كمان على «شجّع ابنك وبنتك»",
            confirmLabel = "نعم، احفظ",
            destructive = !enabled,
            onDismiss = { confirmSaveConfig = false },
            onConfirm = {
                confirmSaveConfig = false
                busy = true
                val cfg = savedConfig.copy(
                    enabled = enabled,
                    programEnabled = programEnabled,
                    personEnabled = personEnabled,
                    minGems = minGems,
                    maxDurationDays = maxDays,
                ).normalized()
                scope.launch {
                    try {
                        state.applyAdminSettings(
                            Api.adminSaveSettings(cfg.toJson()),
                        )
                        // خادم قديم ممكن يتجاهل المفاتيح؛ التحكم
                        // يفضل محفوظًا محليًا لحد دعم خادم النشر.
                        state.saveDonationConfig(cfg)
                        configDirty = false
                        localError = ""
                        state.refreshConfig()
                        state.showToast("اتحفظ تحكم التبرع ✓")
                    } catch (e: Exception) {
                        state.saveDonationConfig(cfg)
                        configDirty = false
                        localError = "اتحفظ على الجهاز التجريبي، " +
                            "وهيوصل للناس مع خادم النشر"
                    } finally {
                        busy = false
                    }
                }
            },
        )
    }

    cancelTarget?.let { row ->
        val id = row.strOf("id", "_id", "donation_id")
        val amount = row.longOf("amount_gems", "gems", "amount")
        val donor = row.strOf("donor_name", "donor_display_name")
            .ifBlank { "المتبرع" }
        val recipient = row.strOf("recipient_name", "recipient_display_name")
            .ifBlank { "المستلم" }
        AdminConfirm(
            text = "متأكد إنك عايز تلغي التبرع المعلق ده؟\n" +
                "${fmt(amount)} جوهرة هترجع فورًا لـ$donor، " +
                "وشريط التبرع وإشعاره هيتشالوا عند $recipient. " +
                "الرجوع بيحصل مرة واحدة بس ومفيش صرف بعد الإلغاء.",
            confirmLabel = "نعم، الغي ورجّع الجواهر",
            destructive = true,
            onDismiss = { cancelTarget = null },
            onConfirm = {
                cancelTarget = null
                busy = true
                val key = state.store.pendingIdempotencyKey(
                    state.me?.username.orEmpty(),
                    "admin_cancel_donation", id,
                )
                scope.launch {
                    try {
                        val response = Api.adminCancelDonation(id, key)
                        val updated = response.optJSONObject("donation")
                        if (updated != null) {
                            state.adminPersonDonations =
                                state.adminPersonDonations.map {
                                    if (it.strOf("id", "_id", "donation_id") == id) {
                                        updated
                                    } else it
                                }
                        } else {
                            state.adminPersonDonations =
                                state.adminPersonDonations.map {
                                    if (it.strOf("id", "_id", "donation_id") == id) {
                                        JSONObject(it.toString())
                                            .put("status", "cancelled")
                                    } else it
                                }
                        }
                        state.adminPendingDonations =
                            state.adminPersonDonations.count {
                                isPendingDonation(it)
                            }
                        state.store.clearPendingIdempotencyKey(
                            state.me?.username.orEmpty(),
                            "admin_cancel_donation", id,
                        )
                        localError = ""
                        state.showToast(
                            "اتلغى التبرع ورجعت الجواهر للمتبرع ✓",
                        )
                        state.refreshAdminDonations(query.trim())
                        state.pollOnce()
                    } catch (e: Exception) {
                        localError = e.message
                            ?: "معرفناش نلغي التبرع، حاول تاني"
                    } finally {
                        busy = false
                    }
                }
            },
        )
    }

    deleteTarget?.let { row ->
        val id = row.strOf("id", "_id", "donation_id")
        AdminConfirm(
            text = "متأكد إنك عايز تحذف سجل التبرع ده وإشعاره " +
                "لتوفير مساحة؟ الحذف للسجل المنتهي بس، ومش هيغير " +
                "رصيد حد ولا يرجع جواهر.",
            confirmLabel = "نعم، احذف السجل",
            destructive = true,
            onDismiss = { deleteTarget = null },
            onConfirm = {
                deleteTarget = null
                busy = true
                scope.launch {
                    try {
                        Api.adminDeleteDonation(id)
                        state.removeAdminDonationLocal(id)
                        localError = ""
                        state.showToast("اتحذف سجل التبرع ✓")
                    } catch (e: Exception) {
                        localError = e.message
                            ?: "معرفناش نحذف سجل التبرع"
                    } finally {
                        busy = false
                    }
                }
            },
        )
    }

    if (confirmDeleteTerminal) {
        AdminConfirm(
            text = "متأكد إنك عايز تحذف كل سجلات التبرعات المنتهية " +
                "وإشعاراتها لتوفير مساحة؟ المعلقة هتفضل موجودة " +
                "ومش هتتلمس.",
            confirmLabel = "نعم، احذف المنتهية",
            destructive = true,
            onDismiss = { confirmDeleteTerminal = false },
            onConfirm = {
                confirmDeleteTerminal = false
                busy = true
                scope.launch {
                    try {
                        Api.adminDeleteTerminalDonations()
                        state.clearTerminalAdminDonationsLocal()
                        localError = ""
                        state.showToast("اتحذفت سجلات التبرعات المنتهية ✓")
                    } catch (e: Exception) {
                        localError = e.message
                            ?: "معرفناش نحذف السجلات المنتهية"
                    } finally {
                        busy = false
                    }
                }
            },
        )
    }

    if (confirmDeleteNotifications) {
        AdminConfirm(
            text = "متأكد إنك عايز تحذف إشعارات تبرعات الأشخاص " +
                "عند الأدمن والمستلمين لتوفير مساحة؟ سجلات التبرع " +
                "المعلقة والشريط عند المستلم هيفضلوا موجودين.",
            confirmLabel = "نعم، احذف الإشعارات",
            destructive = true,
            onDismiss = { confirmDeleteNotifications = false },
            onConfirm = {
                confirmDeleteNotifications = false
                busy = true
                scope.launch {
                    try {
                        Api.adminDeleteDonationNotifications()
                        localError = ""
                        state.showToast("اتحذفت إشعارات التبرع ✓")
                    } catch (e: Exception) {
                        localError = e.message
                            ?: "معرفناش نحذف إشعارات التبرع"
                    } finally {
                        busy = false
                    }
                }
            },
        )
    }
}

@Composable
private fun DonationSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabledSwitch: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (checked && enabledSwitch) {
                    AdminDonationOrange.copy(alpha = 0.11f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                },
            )
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
            Text(
                subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.5.sp,
                lineHeight = 19.sp,
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            enabled = enabledSwitch,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun AdminDonationStat(
    label: String,
    gems: Long?,
    state: AppState,
    modifier: Modifier = Modifier,
    sub: String? = null,
) {
    Box(
        modifier.clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(8.dp).clip(CircleShape)
                        .background(AdminDonationOrange),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    label,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(5.dp))
            Text(
                if (gems == null) "—" else "${fmt(gems)} جوهرة",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.sp,
                maxLines = 1,
            )
            Text(
                sub ?: if (gems == null) {
                    "= هيظهر بعد تحديث الخادم"
                } else {
                    "= ${egpText(gems, state.gemsPerEgp)}"
                },
                color = AdminDonationDeepOrange,
                fontWeight = FontWeight.Bold,
                fontSize = 12.5.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun AdminPersonDonationCard(
    state: AppState,
    row: JSONObject,
    busy: Boolean,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val status = row.strOf("status").ifBlank { "pending" }
    val pending = isPendingDonation(row)
    val amount = row.longOf("amount_gems", "gems", "amount")
    val requiredPages = row.longOf("required_pages", "pages_required")
    val completedPages = row.optDouble("completed_pages", 0.0)
    val donorName = row.strOf("donor_name", "donor_display_name")
        .ifBlank { "متبرع" }
    val donorEmail = row.strOf("donor_email", "from_email")
    val recipientName = row.strOf("recipient_name", "recipient_display_name")
        .ifBlank { "مستلم" }
    val recipientEmail = row.strOf("recipient_email", "to_email")
    AdminPanel {
        Column(Modifier.padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(46.dp).clip(CircleShape)
                        .background(AdminDonationOrange.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Person,
                        contentDescription = null,
                        tint = AdminDonationDeepOrange,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "$donorName ← $recipientName",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        relativeTime(row.strOf("created_at", "date")),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                }
                Box(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(donationStatusColor(status).copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        donationStatusLabel(status),
                        color = donationStatusColor(status),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            AdminDonationDetail("المتبرع", donorName)
            AdminDonationDetail("بريد المتبرع", donorEmail)
            AdminDonationDetail("المستلم", recipientName)
            AdminDonationDetail("بريد المستلم", recipientEmail)
            AdminDonationDetail(
                "الجواهر",
                "${fmt(amount)} جوهرة = ${egpText(amount, state.gemsPerEgp)}",
            )
            AdminDonationDetail(
                "الصفحات المطلوبة",
                "${fmt(requiredPages)} صفحة" +
                    if (pending || completedPages > 0) {
                        " • خلص ${donationPagesText(completedPages)} " +
                            "• فاضل ${donationPagesText(
                                (requiredPages - completedPages)
                                    .coerceAtLeast(0.0),
                            )}"
                    } else "",
            )
            AdminDonationDetail(
                "المدة",
                "${fmt(row.longOf("duration_days", "days", default = 1L))} يوم",
            )
            AdminDonationDetail(
                "انتهاء المدة",
                relativeTime(row.strOf("expires_at", "expiry_at", "deadline_at"))
                    .ifBlank { "—" },
            )
            AdminDonationDetail("الحالة", donationStatusLabel(status))
            Spacer(Modifier.height(12.dp))
            if (pending) {
                Button(
                    onClick = onCancel,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        "إلغاء التبرع ورجوع الجواهر للمتبرع",
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                Text(
                    "السجل المعلق ما يتحذفش قبل الإلغاء، عشان الالتزام ما يضيعش.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (status.lowercase() in setOf(
                                "completed", "paid", "done", "expired",
                                "refunded", "cancelled", "canceled",
                            )) {
                            "السجل المنتهي يختفي بعد شهر كحد أقصى لو ما اتحذفش."
                        } else {
                            "تقدر تحذف السجل المنتهي لتوفير مساحة."
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.5.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDelete, enabled = !busy) {
                        Icon(
                            Icons.Rounded.Delete,
                            contentDescription = "احذف سجل التبرع",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminDonationDetail(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            modifier = Modifier.width(118.dp),
        )
        Text(
            value.ifBlank { "—" },
            fontWeight = FontWeight.Bold,
            fontSize = 13.5.sp,
            modifier = Modifier.weight(1f),
        )
    }
}
