package com.iqra.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SpaceDashboard
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqra.app.AppState
import com.iqra.app.data.Api
import com.iqra.app.data.Quran
import com.iqra.app.data.egpText
import com.iqra.app.data.fmt
import com.iqra.app.data.items
import com.iqra.app.data.longOf
import com.iqra.app.data.relativeTime
import com.iqra.app.data.remainingTime
import com.iqra.app.data.strOf
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * لوحة الأدمن: سبعة أقسام منفصلة تمامًا، كل قسم له عنوانه وبطاقاته،
 * وشبكة تنقّل ظاهرة كلها مرة واحدة (٣×٢) فلا قسم يختفي ولا يدخل
 * في غيره. البيانات تُجلب مرة واحدة عند فتح اللوحة (وبالتوازي)،
 * والتبديل بين الأقسام فوري من الكاش بلا إعادة جلب، والأقسام
 * التي فُتحت تبقى حيّة فلا يضيع بحث أو مسودة رسالة أو موضع تمرير.
 */
private data class AdminTab(val label: String, val icon: ImageVector, val perm: String)

private val ADMIN_TABS = listOf(
  AdminTab("نظرة عامة", Icons.Rounded.SpaceDashboard, "stats"),
  AdminTab("طلبات السحب", Icons.Rounded.Payments, "withdrawals"),
  AdminTab("المستخدمين", Icons.Rounded.People, "users"),
  AdminTab("المحظورين", Icons.Rounded.Block, "ban"),
  AdminTab("الإذاعة", Icons.Rounded.Campaign, "broadcast"),
  AdminTab("التحكم", Icons.Rounded.Tune, "settings"),
  AdminTab("الكلمات", Icons.Rounded.TextFields, "words"),
  AdminTab("تحليل الاستخدام", Icons.Rounded.Warning, "usage"),
)

@Composable
fun AdminScreen(state: AppState) {
  var tab by remember { mutableIntStateOf(
    ADMIN_TABS.indexOfFirst { state.me?.hasPerm(it.perm) == true }.coerceAtLeast(0)) }
  var visited by remember { mutableStateOf(setOf(tab)) }
  fun open(i: Int) { visited = visited + i; tab = i }
  // جلب واحد متوازٍ عند فتح اللوحة؛ العرض من الكاش فورًا بلا دوّار،
  // والتبديل بعدها لا يعيد أي طلب (التحديث الدوري في AppState يكفي)
  LaunchedEffect(Unit) { state.refreshAdminAll() }

  Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
    // بلا عنوان ثابت فوق (أحمد): مساحة أكبر للأقسام، وشارة المستني
    // برتقالي داكن تظهر بس لو فيه طلبات
    if (state.adminPendingWithdrawals > 0) {
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        AdminPill(
          text = "${fmt(state.adminPendingWithdrawals)} طلب مستني",
          container = Color(0xFFC2410C),
          content = Color.White,
          modifier = Modifier.clickable { open(1) },
        )
      }
      Spacer(Modifier.height(10.dp))
    }

    Spacer(Modifier.height(14.dp))

    // شريط أقسام أفقي ينسحب يمين وشمال: أزرار أصغر ومساحة أكبر
    // للخانات اللي قدامها (أحمد)، والأقسام المعتمدة كما هي
    Row(
      Modifier.fillMaxWidth()
        .horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      ADMIN_TABS.forEachIndexed { index, adminTab ->
        if (state.me?.hasPerm(adminTab.perm) != true) return@forEachIndexed
        AdminTabTile(
          tab = adminTab,
          selected = tab == index,
          badge = if (index == 1) state.adminPendingWithdrawals else 0,
          onClick = { open(index) },
          modifier = Modifier.width(108.dp),
        )
      }
    }
    Spacer(Modifier.height(14.dp))

    // محتوى القسم المختار فقط ظاهر؛ الباقي حيّ في الخلفية بحجمه صفر
    Box(Modifier.weight(1f).fillMaxWidth()) {
      if (0 in visited) AdminSection(visible = tab == 0) {
        AdminStats(state, onOpenTab = ::open)
      }
      if (1 in visited) AdminSection(visible = tab == 1) { AdminWithdrawals(state) }
      if (2 in visited) AdminSection(visible = tab == 2) { AdminUsers(state) }
      if (3 in visited) AdminSection(visible = tab == 3) { AdminBanned(state) }
      if (4 in visited) AdminSection(visible = tab == 4) { AdminBroadcasts(state) }
      if (5 in visited) AdminSection(visible = tab == 5) { AdminControl(state) }
      if (6 in visited) AdminSection(visible = tab == 6) { AdminTexts(state) }
      if (7 in visited) AdminSection(visible = tab == 7) { AdminUsageAnalysis(state) }
    }
  }
}

@Composable
private fun AdminTabTile(
  tab: AdminTab,
  selected: Boolean,
  badge: Int,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val container by animateColorAsState(
    if (selected) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
    tween(180), label = "adminTabContainer",
  )
  val content = if (selected) MaterialTheme.colorScheme.onPrimary
  else MaterialTheme.colorScheme.onSurface
  Box(
    modifier.height(72.dp)
      .clip(RoundedCornerShape(18.dp))
      .background(container)
      .border(
        1.5.dp,
        if (selected) Color(0xFFC9A227).copy(alpha = 0.85f)
        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        RoundedCornerShape(18.dp),
      )
      .clickable { onClick() }
      .padding(horizontal = 6.dp, vertical = 9.dp),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      Icon(
        tab.icon, contentDescription = tab.label,
        tint = if (selected) Color(0xFFFDE68A) else MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(26.dp),
      )
      Spacer(Modifier.height(5.dp))
      Text(tab.label, color = content, fontSize = 12.5.sp, lineHeight = 15.sp,
        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Bold,
        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
    if (badge > 0) {
      Box(
        Modifier.align(Alignment.TopEnd)
          .clip(CircleShape)
          .background(Color(0xFFC2410C))
          .border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape)
          .padding(horizontal = 6.dp, vertical = 1.dp),
      ) {
        Text(fmt(badge), color = Color.White,
          fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
      }
    }
  }
}

/** قسم حيّ لكن مخفي تمامًا (حجم صفر، بلا لمس ولا قارئ شاشة) حتى يُفتح */
@Composable
private fun AdminSection(visible: Boolean, content: @Composable () -> Unit) {
  Box(
    if (visible) Modifier.fillMaxSize()
    else Modifier.size(0.dp).clearAndSetSemantics { }
  ) { content() }
}

// ---------- عناصر مشتركة داخل اللوحة ----------

@Composable
private fun AdminPanel(
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  Card(
    modifier.fillMaxWidth(),
    shape = RoundedCornerShape(20.dp),
    colors = CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)),
    border = androidx.compose.foundation.BorderStroke(
      1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
  ) { content() }
}

@Composable
private fun AdminSectionHeader(
  icon: ImageVector,
  title: String,
  subtitle: String,
  trailing: @Composable (() -> Unit)? = null,
) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Box(
      Modifier.size(42.dp).clip(RoundedCornerShape(13.dp))
        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)),
      contentAlignment = Alignment.Center,
    ) {
      Icon(icon, contentDescription = null,
        tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(23.dp))
    }
    Spacer(Modifier.width(11.dp))
    Column(Modifier.weight(1f)) {
      Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, maxLines = 1,
        overflow = TextOverflow.Ellipsis)
      Text(subtitle, fontSize = 12.5.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    trailing?.invoke()
  }
}

@Composable
private fun AdminPill(
  text: String,
  container: Color,
  content: Color,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier.clip(RoundedCornerShape(50)).background(container)
      .padding(horizontal = 11.dp, vertical = 5.dp),
  ) {
    Text(text, color = content, fontSize = 12.sp,
      fontWeight = FontWeight.ExtraBold, maxLines = 1)
  }
}

@Composable
private fun AdminCountPill(count: Int, label: String) {
  AdminPill(
    text = "${fmt(count)} $label",
    container = MaterialTheme.colorScheme.primary.copy(alpha = 0.13f),
    content = MaterialTheme.colorScheme.primary,
  )
}

@Composable
private fun AdminEmpty(icon: ImageVector, text: String) {
  AdminPanel {
    Column(
      Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 30.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Box(
        Modifier.size(56.dp).clip(CircleShape)
          .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)),
        contentAlignment = Alignment.Center,
      ) {
        Icon(icon, contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(28.dp))
      }
      Spacer(Modifier.height(12.dp))
      Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center, fontSize = 14.sp)
    }
  }
}

/** تأكيد موحّد قبل أي إجراء حساس — نفس «أنت متأكد؟» كما هي */
@Composable
private fun AdminConfirm(
  text: String,
  confirmLabel: String,
  dismissLabel: String = "لا",
  destructive: Boolean = false,
  onConfirm: () -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("أنت متأكد؟", fontWeight = FontWeight.ExtraBold) },
    text = { Text(text) },
    confirmButton = {
      TextButton(
        onClick = onConfirm,
        colors = if (destructive) ButtonDefaults.textButtonColors(
          contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.textButtonColors(),
      ) { Text(confirmLabel, fontWeight = FontWeight.Bold) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
  )
}

// ---------- نظرة عامة / إحصائيات (المحتوى كما هو، تنظيم أوضح) ----------

@Composable
private fun AdminStatTile(
  label: String,
  value: String,
  accent: Color,
  modifier: Modifier = Modifier,
  onClick: (() -> Unit)? = null,
) {
  Box(
    modifier.clip(RoundedCornerShape(16.dp))
      .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
      .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
      .padding(horizontal = 14.dp, vertical = 12.dp),
  ) {
    Column {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
        Spacer(Modifier.width(7.dp))
        Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
          overflow = TextOverflow.Ellipsis)
      }
      Spacer(Modifier.height(5.dp))
      Text(value, fontWeight = FontWeight.ExtraBold, fontSize = 16.5.sp,
        color = MaterialTheme.colorScheme.onSurface)
    }
  }
}

@Composable
fun AdminStats(state: AppState, onOpenTab: (Int) -> Unit = {}) {
  val stats = state.adminStats
  if (stats == null) {
    Column {
      AdminSectionHeader(Icons.Rounded.SpaceDashboard, "نظرة عامة",
        "أرقام الجواهر والسحب والناس")
      Spacer(Modifier.height(14.dp))
      AdminEmpty(Icons.Rounded.SpaceDashboard,
        "لسه مفيش إحصائيات محفوظة، هتظهر أول ما توصل من السيرفر")
    }
    return
  }
  val s = stats.optJSONObject("stats") ?: stats
  fun gems(key: String) = s.longOf(key)
  fun wd(key: String): Pair<Long, Long> {
    val o = s.optJSONObject(key)
    return (o?.longOf("gems") ?: 0L) to (o?.longOf("count") ?: 0L)
  }
  val teal = Color(0xFF0FA38A)
  val gold = Color(0xFFC9A227)
  val blue = Color(0xFF3B82F6)
  val violet = Color(0xFF8B5CF6)

  LazyColumn(
    verticalArrangement = Arrangement.spacedBy(14.dp),
    contentPadding = PaddingValues(bottom = 20.dp),
  ) {
    item {
      AdminSectionHeader(Icons.Rounded.SpaceDashboard, "نظرة عامة",
        "أرقام الجواهر والسحب والناس")
    }
    item {
      AdminPanel {
        Column(Modifier.padding(16.dp)) {
          AdminSectionHeader(Icons.Rounded.Diamond, "الناس جمعت جواهر",
            "الجواهر اللي اتوزعت على القراء")
          Spacer(Modifier.height(14.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AdminStatTile("النهاردة", "${fmt(gems("gems_issued_today"))} جوهرة",
              teal, Modifier.weight(1f))
            AdminStatTile("الأسبوع ده", "${fmt(gems("gems_issued_week"))} جوهرة",
              gold, Modifier.weight(1f))
          }
          Spacer(Modifier.height(10.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AdminStatTile("الشهر ده", "${fmt(gems("gems_issued_month"))} جوهرة",
              blue, Modifier.weight(1f))
            AdminStatTile("الإجمالي", "${fmt(gems("gems_issued_total"))} جوهرة",
              violet, Modifier.weight(1f))
          }
        }
      }
    }
    item {
      val (todayG, _) = wd("transferred_today")
      val (monthG, _) = wd("transferred_month")
      val (totalG, _) = wd("transferred_total")
      val pending = s.longOf("pending_withdrawals")
      AdminPanel {
        Column(Modifier.padding(16.dp)) {
          AdminSectionHeader(Icons.Rounded.Payments, "الناس سحبت",
            "اللي اتحوّل فعلًا على فودافون كاش")
          Spacer(Modifier.height(14.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AdminStatTile("سحبوا النهاردة",
              egpText(todayG, state.gemsPerEgp),
              teal, Modifier.weight(1f))
            AdminStatTile("سحبوا الشهر ده",
              egpText(monthG, state.gemsPerEgp),
              gold, Modifier.weight(1f))
          }
          Spacer(Modifier.height(10.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AdminStatTile("إجمالي السحب",
              egpText(totalG, state.gemsPerEgp),
              blue, Modifier.weight(1f))
            AdminStatTile("طلبات مستنية", fmt(pending),
              if (pending > 0) MaterialTheme.colorScheme.error else violet,
              Modifier.weight(1f), onClick = { onOpenTab(1) })
          }
        }
      }
    }
    item {
      AdminPanel {
        Column(Modifier.padding(16.dp)) {
          AdminSectionHeader(Icons.Rounded.People, "الناس",
            "المستخدمين والجدد والمحظورين")
          Spacer(Modifier.height(14.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AdminStatTile("كل المستخدمين", fmt(s.longOf("users_total")),
              teal, Modifier.weight(1f), onClick = { onOpenTab(2) })
            AdminStatTile("جدد النهاردة", fmt(s.longOf("users_new_today")),
              gold, Modifier.weight(1f), onClick = { onOpenTab(2) })
          }
          Spacer(Modifier.height(10.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AdminStatTile("المحظورين", fmt(s.longOf("users_banned")),
              MaterialTheme.colorScheme.error, Modifier.weight(1f),
              onClick = { onOpenTab(3) })
            Spacer(Modifier.weight(1f))
          }
        }
      }
    }
  }
}

// ---------- طلبات السحب (أحدث ٥٠) ----------

@Composable
fun AdminWithdrawals(state: AppState) {
  val scope = rememberCoroutineScope()
  val context = LocalContext.current
  val items = state.adminWithdrawals
  var filter by remember { mutableStateOf("all") }
  var rejectTarget by remember { mutableStateOf<JSONObject?>(null) }
  var approveTarget by remember { mutableStateOf<JSONObject?>(null) }
  var detailUser by remember { mutableStateOf<JSONObject?>(null) }
  var banTarget by remember { mutableStateOf<String?>(null) }
  var confirmDeleteAll by remember { mutableStateOf(false) }

  fun statusOf(w: JSONObject) = w.strOf("status").lowercase()
  fun isPending(w: JSONObject) = statusOf(w) in listOf("", "pending")
  fun isPaid(w: JSONObject) = statusOf(w) in
    listOf("approved", "paid", "done", "completed")
  val shown = when (filter) {
    "pending" -> items.filter { isPending(it) }
    "paid" -> items.filter { isPaid(it) }
    "rejected" -> items.filter { !isPending(it) && !isPaid(it) }
    else -> items
  }

  Column {
    AdminSectionHeader(
      Icons.Rounded.Payments, "طلبات السحب",
      "أحدث ${fmt(items.size)} طلب • المستني يتحوّل من هنا",
    ) {
      if (state.adminPendingWithdrawals > 0) {
        AdminPill("${fmt(state.adminPendingWithdrawals)} مستني",
          MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError)
      } else {
        AdminCountPill(items.size, "طلب")
      }
    }
    Spacer(Modifier.height(12.dp))
    if (items.isNotEmpty()) {
      OutlinedButton(
        onClick = { confirmDeleteAll = true },
        modifier = Modifier.fillMaxWidth().height(48.dp),
        shape = RoundedCornerShape(13.dp),
      ) {
        Icon(Icons.Rounded.Delete, contentDescription = null,
          tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(7.dp))
        Text("احذف كل طلبات السحب", color = MaterialTheme.colorScheme.error,
          fontWeight = FontWeight.Bold)
      }
      Spacer(Modifier.height(12.dp))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      listOf(
        "all" to "الكل (${fmt(items.size)})",
        "pending" to "مستنية (${fmt(items.count { isPending(it) })})",
        "paid" to "اتحولت (${fmt(items.count { isPaid(it) })})",
        "rejected" to "اترفضت (${fmt(items.count { !isPending(it) && !isPaid(it) })})",
      ).forEach { (key, label) ->
        FilterChip(selected = filter == key, onClick = { filter = key },
          label = { Text(label, fontSize = 12.5.sp) })
      }
    }
    Spacer(Modifier.height(12.dp))
    when {
      items.isEmpty() -> AdminEmpty(Icons.Rounded.Payments,
        "مفيش طلبات سحب دلوقتي")
      shown.isEmpty() -> AdminEmpty(Icons.Rounded.Payments,
        "مفيش طلبات في الاختيار ده")
      else -> LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 20.dp),
      ) {
        items(shown) { w ->
          val username = w.strOf("username", "user")
          val phone = w.strOf("phone")
          val gems = w.longOf("amount_gems", "gems", "amount")
          val egp = (gems / state.gemsPerEgp).coerceAtLeast(0)
          val dial = "*9*7*$phone*$egp#"
          val pending = isPending(w)
          AdminPanel {
            Column(Modifier.padding(16.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                FramedAvatar(username.ifBlank { "؟" }, null, 0, 44)
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                  Text(username, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                  Text(relativeTime(w.strOf("created_at", "date")),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StatusChip(w.strOf("status"))
              }
              Spacer(Modifier.height(13.dp))
              Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                  Text(egpText(gems, state.gemsPerEgp),
                    fontWeight = FontWeight.ExtraBold, fontSize = 20.sp,
                    color = MaterialTheme.colorScheme.primary)
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    GemIcon(Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("${fmt(gems)} جوهرة", fontSize = 12.5.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant)
                  }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Icon(Icons.Rounded.PhoneAndroid, contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(5.dp))
                  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(phone, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                  }
                }
              }
              Spacer(Modifier.height(12.dp))
              // كود تحويل فودافون كاش جاهز للنسخ أو الاتصال
              Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                  .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                  .padding(horizontal = 14.dp, vertical = 6.dp),
              ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(dial, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp,
                      modifier = Modifier.weight(1f))
                  }
                  IconButton(onClick = {
                    val cm = context.getSystemService(
                      Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("vodafone", dial))
                    state.showToast("اتنسخ كود التحويل")
                  }) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "انسخ كود التحويل",
                      tint = MaterialTheme.colorScheme.primary)
                  }
                  IconButton(onClick = {
                    runCatching {
                      context.startActivity(Intent(
                        Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(dial))))
                    }
                  }) {
                    Icon(Icons.Rounded.Call, contentDescription = "اتصل بكود التحويل",
                      tint = MaterialTheme.colorScheme.primary)
                  }
                }
              }
              if (pending) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                  Button(onClick = { approveTarget = w },
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(14.dp)) {
                    Text("حوّلت، أكّد", fontWeight = FontWeight.Bold)
                  }
                  OutlinedButton(onClick = { rejectTarget = w },
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(14.dp)) {
                    Text("إلغاء الطلب", color = MaterialTheme.colorScheme.error,
                      fontWeight = FontWeight.Bold)
                  }
                }
              }
              Spacer(Modifier.height(9.dp))
              Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                OutlinedButton(
                  onClick = {
                    detailUser = w
                    scope.launch {
                      runCatching { Api.adminUser(username) }.onSuccess { fresh ->
                        if (detailUser?.strOf("username", "user") == username) {
                          detailUser = fresh
                        }
                      }
                    }
                  },
                  modifier = Modifier.weight(1f).height(44.dp),
                  shape = RoundedCornerShape(13.dp),
                ) { Text("تفاصيل المستخدم", fontSize = 13.sp) }
                if (pending) {
                  OutlinedButton(onClick = { banTarget = username },
                    modifier = Modifier.weight(1f).height(44.dp),
                    shape = RoundedCornerShape(13.dp)) {
                    Icon(Icons.Rounded.Block, contentDescription = null,
                      tint = MaterialTheme.colorScheme.error,
                      modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("حظر", color = MaterialTheme.colorScheme.error,
                      fontSize = 13.sp, fontWeight = FontWeight.Bold)
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  if (confirmDeleteAll) {
    AdminConfirm(
      text = "هل أنت متأكد؟ هتحذف كل طلبات السحب نهائيًا. " +
        "الطلبات المستنية جواهرها هترجع لأصحابها الأول.",
      confirmLabel = "نعم، احذف الكل", destructive = true,
      onDismiss = { confirmDeleteAll = false },
      onConfirm = {
        confirmDeleteAll = false
        scope.launch {
          try {
            val res = Api.adminDeleteAllWithdrawals()
            state.showToast("اتحذف ${fmt(res.longOf("deleted"))} طلب سحب")
            state.refreshAdminWithdrawals()
            state.refreshAdminStats()
          } catch (e: Exception) {
            state.showToast(e.message ?: "معرفناش نحذف الطلبات")
          }
        }
      },
    )
  }
  banTarget?.let { username ->
    AdminConfirm(
      text = "متأكد إنك عايز تحظر $username؟ مش هيقدر يستخدم التطبيق.",
      confirmLabel = "نعم، احظر", destructive = true,
      onDismiss = { banTarget = null },
      onConfirm = {
        banTarget = null
        scope.launch {
          try {
            Api.adminBan(username, true)
            state.showToast("اتحظر $username")
            state.refreshAdminUsers()
          } catch (e: Exception) { state.showToast(e.message ?: "معرفناش نحظر") }
        }
      },
    )
  }
  approveTarget?.let { w ->
    AdminConfirm(
      text = "متأكد إنك حوّلت " +
        "${egpText(w.longOf("amount_gems", "gems", "amount"), state.gemsPerEgp)} " +
        "لرقم ${w.strOf("phone")}؟",
      confirmLabel = "نعم، حوّلت", dismissLabel = "لا",
      onDismiss = { approveTarget = null },
      onConfirm = {
        val id = w.strOf("id", "_id")
        approveTarget = null
        scope.launch {
          try {
            Api.adminApproveWithdrawal(id)
            state.showToast("اتسجل التحويل")
            state.refreshAdminWithdrawals()
          } catch (e: Exception) { state.showToast(e.message ?: "معرفناش نأكد") }
        }
      },
    )
  }
  rejectTarget?.let { w ->
    AdminConfirm(
      text = "متأكد إنك عايز تلغي طلب ${w.strOf("username", "user")}؟ " +
        "الجواهر (${fmt(w.longOf("amount_gems", "gems", "amount"))}) هترجع لحسابه.",
      confirmLabel = "نعم، إلغاء وإرجاع الجواهر", destructive = true,
      onDismiss = { rejectTarget = null },
      onConfirm = {
        val id = w.strOf("id", "_id")
        rejectTarget = null
        scope.launch {
          try {
            Api.adminRejectWithdrawal(id)
            state.showToast("اتلغى الطلب والجواهر رجعت للمستخدم")
            state.refreshAdminWithdrawals()
          } catch (e: Exception) { state.showToast(e.message ?: "معرفناش نلغي") }
        }
      },
    )
  }
  detailUser?.let { raw ->
    AdminUserDialog(state, raw.optJSONObject("user") ?: raw,
      onClose = { detailUser = null },
      onChanged = { state.refreshAdminWithdrawals() })
  }
}

// ---------- المستخدمين والجدد ----------

@Composable
fun AdminUsers(state: AppState) {
  val scope = rememberCoroutineScope()
  var query by remember { mutableStateOf("") }
  var searchResults by remember { mutableStateOf<List<JSONObject>?>(null) }
  var selected by remember { mutableStateOf<JSONObject?>(null) }
  // القائمة المحفوظة تتعرض فورًا؛ البحث يبدلها لما نتيجته توصل
  val users = searchResults ?: state.adminUsers
  val statsObj = state.adminStats?.let { it.optJSONObject("stats") ?: it }
  val newToday = statsObj?.longOf("users_new_today") ?: 0L

  suspend fun load() {
    if (query.isBlank()) {
      searchResults = null
      state.refreshAdminUsers()
    } else {
      runCatching { Api.adminUsers(query).items("users") }
        .onSuccess { searchResults = it }
    }
  }

  Column {
    AdminSectionHeader(
      Icons.Rounded.People, "المستخدمين",
      if (newToday > 0) "سجّل النهاردة ${fmt(newToday)} مستخدم جديد"
      else "ابحث وافتح تفاصيل أي مستخدم",
    ) { AdminCountPill(users.size, "مستخدم") }
    Spacer(Modifier.height(12.dp))
    AdminPanel {
      Row(
        Modifier.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
      ) {
        OutlinedTextField(
          value = query,
          onValueChange = { query = it },
          label = { Text("ابحث باسم المستخدم") },
          leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
          singleLine = true,
          modifier = Modifier.weight(1f),
          shape = RoundedCornerShape(14.dp),
        )
        Button(onClick = { scope.launch { load() } },
          modifier = Modifier.height(56.dp),
          shape = RoundedCornerShape(14.dp)) {
          Text("ابحث", fontWeight = FontWeight.Bold)
        }
      }
    }
    if (searchResults != null) {
      Spacer(Modifier.height(6.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text("نتائج البحث عن «$query»", fontSize = 12.5.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f))
        TextButton(onClick = { query = ""; searchResults = null }) {
          Text("عرض الكل")
        }
      }
    }
    Spacer(Modifier.height(12.dp))
    when {
      users.isEmpty() -> AdminEmpty(Icons.Rounded.People,
        "مفيش مستخدمين بالاسم ده")
      else -> LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 20.dp),
      ) {
        items(users) { u ->
          val username = u.strOf("username", "user")
          val banned = u.optBoolean("banned")
          Card(
            onClick = {
              // التفاصيل تفتح فورًا ببيانات الصف، وتتكمل في الخلفية
              selected = u
              scope.launch {
                runCatching { Api.adminUser(username) }.onSuccess { fresh ->
                  if (selected?.strOf("username", "user") == username) selected = fresh
                }
              }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
              containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)),
            border = androidx.compose.foundation.BorderStroke(
              1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
          ) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically) {
              FramedAvatar(username.ifBlank { "؟" },
                u.strOf("avatar_url").ifBlank { null }, 0, 46)
              Spacer(Modifier.width(12.dp))
              Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Text(username, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                  if (banned) {
                    Spacer(Modifier.width(8.dp))
                    AdminPill("محظور",
                      MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                      MaterialTheme.colorScheme.error)
                  }
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                  GemIcon(Modifier.size(15.dp))
                  Spacer(Modifier.width(4.dp))
                  Text(
                    "${fmt(u.longOf("gems"))} • ليفل " +
                      fmt(u.longOf("total_gems", default = u.longOf("gems")) /
                        state.levelGems),
                    fontSize = 12.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              Text("التفاصيل", color = MaterialTheme.colorScheme.primary,
                fontSize = 13.sp, fontWeight = FontWeight.Bold)
              Icon(Icons.Rounded.KeyboardArrowLeft, contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp))
            }
          }
        }
      }
    }
  }

  selected?.let { raw ->
    val u = raw.optJSONObject("user") ?: raw
    AdminUserDialog(state, u, onClose = { selected = null },
      onChanged = { scope.launch { load() } })
  }
}

// ---------- المحظورين ----------

@Composable
fun AdminBanned(state: AppState) {
  val scope = rememberCoroutineScope()
  var unbanTarget by remember { mutableStateOf<JSONObject?>(null) }
  val users = state.adminBannedUsers

  Column {
    AdminSectionHeader(
      Icons.Rounded.Block, "المحظورين",
      "الناس الموقوفة عن استخدام التطبيق",
    ) { AdminCountPill(users.size, "محظور") }
    Spacer(Modifier.height(12.dp))
    when {
      users.isEmpty() -> AdminEmpty(Icons.Rounded.Block,
        "مفيش ناس محظورة دلوقتي")
      else -> LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 20.dp),
      ) {
        items(users) { u ->
          val username = u.strOf("username", "user")
          Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
              containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)),
            border = androidx.compose.foundation.BorderStroke(
              1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
          ) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically) {
              FramedAvatar(username.ifBlank { "؟" },
                u.strOf("avatar_url").ifBlank { null }, 0, 46)
              Spacer(Modifier.width(12.dp))
              Column(Modifier.weight(1f)) {
                Text(username, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp,
                  maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                  AdminPill("محظور",
                    MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                    MaterialTheme.colorScheme.error)
                  Spacer(Modifier.width(8.dp))
                  GemIcon(Modifier.size(15.dp))
                  Spacer(Modifier.width(4.dp))
                  Text(fmt(u.longOf("gems")), fontSize = 12.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
              }
              Button(onClick = { unbanTarget = u },
                modifier = Modifier.height(46.dp),
                shape = RoundedCornerShape(13.dp)) {
                Text("إلغاء الحظر", fontWeight = FontWeight.Bold, fontSize = 13.sp)
              }
            }
          }
        }
      }
    }
  }

  unbanTarget?.let { u ->
    val username = u.strOf("username", "user")
    AdminConfirm(
      text = "متأكد إنك عايز تلغي حظر $username؟ هيرجع يقدر يستخدم التطبيق.",
      confirmLabel = "نعم، إلغاء الحظر",
      onDismiss = { unbanTarget = null },
      onConfirm = {
        unbanTarget = null
        scope.launch {
          try {
            Api.adminBan(username, false)
            state.showToast("اتفك حظر $username")
            state.refreshAdminUsers()
          } catch (e: Exception) { state.showToast(e.message ?: "معرفناش نلغي الحظر") }
        }
      },
    )
  }
}

// ---------- تفاصيل مستخدم ----------

@Composable
fun AdminUserDialog(
  state: AppState,
  u: JSONObject,
  onClose: () -> Unit,
  onChanged: () -> Unit,
) {
  val scope = rememberCoroutineScope()
  val username = u.strOf("username", "user")
  var deltaText by remember { mutableStateOf("") }
  var reason by remember { mutableStateOf("") }
  var busy by remember { mutableStateOf(false) }
  var confirmBan by remember { mutableStateOf<Boolean?>(null) }
  var confirmGems by remember { mutableStateOf<Long?>(null) }
  var confirmLevel by remember { mutableStateOf<Int?>(null) }
  var levelText by remember(u) {
    mutableStateOf(u.longOf("level").toString())
  }
  var confirmLevelSet by remember { mutableStateOf<Long?>(null) }
  var privateTitle by remember { mutableStateOf("") }
  var privateBody by remember { mutableStateOf("") }
  val pos = u.optJSONObject("position")
  val surah = pos?.optInt("surah", u.optInt("surah", 1)) ?: u.optInt("surah", 1)
  val ayah = pos?.optInt("ayah", u.optInt("ayah", 1)) ?: u.optInt("ayah", 1)
  val total = u.longOf("total_gems", default = u.longOf("gems"))
  val banned = u.optBoolean("banned")

  AlertDialog(
    onDismissRequest = onClose,
    title = {
      Row(verticalAlignment = Alignment.CenterVertically) {
        FramedAvatar(username.ifBlank { "؟" },
          u.strOf("avatar_url").ifBlank { null }, 0, 42)
        Spacer(Modifier.width(11.dp))
        Column {
          Text(username, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
          Text(if (banned) "محظور" else "حساب شغال", fontSize = 12.sp,
            color = if (banned) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.primary)
        }
      }
    },
    text = {
      Column(Modifier.verticalScroll(rememberScrollState())) {
        Box(
          Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
          Column {
            DetailRow("الجواهر الحالية",
              "${fmt(u.longOf("gems"))} (${egpText(u.longOf("gems"), state.gemsPerEgp)})")
            DetailRow("كل اللي جمعه", fmt(total))
            DetailRow("الليفل", fmt(u.longOf("level", default = total / state.levelGems)))
            DetailRow("واقف عند",
              "سورة ${Quran.surah(surah.coerceIn(1, 114)).name} • آية ${fmt(ayah)}")
            DetailRow("الختمة",
              fmt(pos?.optInt("khatma", u.optInt("khatma", 1)) ?: 1))
            DetailRow("الحالة", if (banned) "محظور" else "شغال")
            u.strOf("created_at").takeIf { it.isNotBlank() }?.let {
              DetailRow("سجل", relativeTime(it))
            }
            u.strOf("device_id").takeIf { it.isNotBlank() }?.let {
              DetailRow("الجهاز", it.take(18) + "…")
            }
          }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          GemIcon(Modifier.size(20.dp))
          Spacer(Modifier.width(7.dp))
          Text("تعديل الجواهر", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
          value = deltaText,
          onValueChange = { deltaText = it.filter { c -> c.isDigit() || c == '-' } },
          label = { Text("جواهر تتضاف (+) أو تتخصم (−)") },
          placeholder = { Text("مثال: 1000 أو -500") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(13.dp),
        )
        Spacer(Modifier.height(9.dp))
        OutlinedTextField(
          value = reason,
          onValueChange = { reason = it },
          label = { Text("السبب (اختياري)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(13.dp),
        )
        Spacer(Modifier.height(11.dp))
        Button(
          onClick = {
            // تأكيد قبل أي تعديل رصيد
            confirmGems = deltaText.toLongOrNull()
          },
          enabled = !busy && (deltaText.toLongOrNull() ?: 0) != 0L,
          modifier = Modifier.fillMaxWidth().height(50.dp),
          shape = RoundedCornerShape(13.dp),
        ) { Text("نفّذ تعديل الجواهر", fontWeight = FontWeight.Bold) }
        Text("جواهر الأدمن رصيد بس، ما بتزوّدش الليفل",
          fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Rounded.Star, contentDescription = null,
            tint = Color(0xFFF59E0B), modifier = Modifier.size(20.dp))
          Spacer(Modifier.width(7.dp))
          Text("تعديل الليفل (منفصل عن الجواهر)",
            fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalAlignment = Alignment.CenterVertically) {
          OutlinedTextField(
            value = levelText,
            onValueChange = { levelText = it.filter { c -> c.isDigit() }.take(6) },
            label = { Text("الليفل بالظبط") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(13.dp),
          )
          Button(
            onClick = { confirmLevelSet = levelText.toLongOrNull() },
            enabled = !busy && levelText.toLongOrNull() != null,
            modifier = Modifier.weight(1f).height(56.dp),
            shape = RoundedCornerShape(13.dp),
          ) { Text("خليه ليفل كده", fontWeight = FontWeight.Bold) }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          Button(
            onClick = { confirmLevel = 1 },
            enabled = !busy,
            modifier = Modifier.weight(1f).height(50.dp),
            shape = RoundedCornerShape(13.dp),
          ) { Text("زوّد ليفل +1", fontWeight = FontWeight.Bold) }
          OutlinedButton(
            onClick = { confirmLevel = -1 },
            enabled = !busy,
            modifier = Modifier.weight(1f).height(50.dp),
            shape = RoundedCornerShape(13.dp),
          ) { Text("رجّع ليفل −1", fontWeight = FontWeight.Bold) }
        }
        if (state.me?.isAdmin == true) {
          Spacer(Modifier.height(16.dp))
          AdminModeratorSection(state, username, u)
        }
        Spacer(Modifier.height(16.dp))
        AdminUserLog(username)
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Rounded.Send, contentDescription = null,
            tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
          Spacer(Modifier.width(7.dp))
          Text("رسالة خاصة لـ$username",
            fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
          value = privateTitle,
          onValueChange = { privateTitle = it },
          label = { Text("عنوان الرسالة") },
          singleLine = true, modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(13.dp),
        )
        Spacer(Modifier.height(9.dp))
        OutlinedTextField(
          value = privateBody,
          onValueChange = { privateBody = it },
          label = { Text("نص الرسالة، هتوصله هو بس") },
          modifier = Modifier.fillMaxWidth().height(90.dp),
          shape = RoundedCornerShape(13.dp),
        )
        Spacer(Modifier.height(11.dp))
        var confirmPrivate by remember { mutableStateOf(false) }
        Button(
          onClick = { confirmPrivate = true },
          enabled = !busy && privateBody.isNotBlank(),
          modifier = Modifier.fillMaxWidth().height(50.dp),
          shape = RoundedCornerShape(13.dp),
        ) { Text("ابعت له الرسالة دلوقتي", fontWeight = FontWeight.Bold) }
        if (confirmPrivate) {
          AdminConfirm(
            text = "هل أنت متأكد؟ هتبعت الرسالة الخاصة دي لـ$username بس.",
            confirmLabel = "نعم، ابعت",
            onDismiss = { confirmPrivate = false },
            onConfirm = {
              confirmPrivate = false
              busy = true
              scope.launch {
              try {
                Api.adminCreateBroadcast(JSONObject()
                  .put("title", privateTitle.trim())
                  .put("body", privateBody.trim())
                  .put("duration", "month")
                  .put("target_username", username.lowercase()))
                state.showToast("الرسالة اتبعتت لـ$username بس")
                privateTitle = ""; privateBody = ""
                state.refreshAdminBroadcasts()
              } catch (e: Exception) {
                state.showToast(e.message ?: "معرفناش نبعت الرسالة")
              } finally { busy = false }
              }
            },
          )
        }
        Spacer(Modifier.height(14.dp))
        OutlinedButton(
          onClick = { confirmBan = !banned },
          modifier = Modifier.fillMaxWidth().height(50.dp),
          shape = RoundedCornerShape(13.dp),
        ) {
          Icon(Icons.Rounded.Block, contentDescription = null,
            tint = if (banned) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(7.dp))
          Text(if (banned) "فك الحظر عن المستخدم" else "احظر المستخدم",
            color = if (banned) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.Bold)
        }
      }
    },
    confirmButton = { TextButton(onClick = onClose) { Text("اقفل") } },
  )

  confirmBan?.let { target ->
    AdminConfirm(
      text = if (target) "متأكد إنك عايز تحظر $username؟ مش هيقدر يستخدم التطبيق."
      else "متأكد إنك عايز تفك الحظر عن $username؟",
      confirmLabel = "نعم، نفّذ", destructive = target,
      onDismiss = { confirmBan = null },
      onConfirm = {
        confirmBan = null
        scope.launch {
          try {
            Api.adminBan(username, target)
            state.showToast(if (target) "اتحظر $username" else "اتفك حظر $username")
            onChanged(); onClose()
          } catch (e: Exception) {
            state.showToast(e.message ?: "معرفناش ننفذ")
          }
        }
      },
    )
  }

  confirmGems?.let { delta ->
    AdminConfirm(
      text = "هل أنت متأكد؟ هتعدّل رصيد $username بـ${fmt(delta)} جوهرة، " +
        "والليفل مش هيتغير.",
      confirmLabel = "نعم، نفّذ", destructive = delta < 0,
      onDismiss = { confirmGems = null },
      onConfirm = {
        confirmGems = null
        busy = true
        scope.launch {
          try {
            Api.adminGems(username, delta, reason)
            state.showToast("تم تعديل جواهر $username")
            onChanged(); onClose()
          } catch (e: Exception) {
            state.showToast(e.message ?: "معرفناش نعدل الجواهر")
          } finally { busy = false }
        }
      },
    )
  }

  confirmLevel?.let { delta ->
    AdminConfirm(
      text = if (delta > 0)
        "هل أنت متأكد؟ هتزوّد ليفل $username ليفل واحد، من غير ما تمس رصيده."
      else
        "هل أنت متأكد؟ هترجّع ليفل $username ليفل واحد، من غير ما تمس رصيده.",
      confirmLabel = "نعم، نفّذ", destructive = delta < 0,
      onDismiss = { confirmLevel = null },
      onConfirm = {
        confirmLevel = null
        busy = true
        scope.launch {
          try {
            Api.adminLevel(username, delta)
            state.showToast("اتعدل ليفل $username")
            onChanged(); onClose()
          } catch (e: Exception) {
            state.showToast(e.message ?: "معرفناش نعدل الليفل")
          } finally { busy = false }
        }
      },
    )
  }

  confirmLevelSet?.let { targetLevel ->
    AdminConfirm(
      text = "هل أنت متأكد؟ هتخلي ليفل $username هو ${fmt(targetLevel)} بالظبط، " +
        "من غير ما تمس جواهره.",
      confirmLabel = "نعم، نفّذ",
      onDismiss = { confirmLevelSet = null },
      onConfirm = {
        confirmLevelSet = null
        busy = true
        scope.launch {
          try {
            Api.adminLevelSet(username, targetLevel)
            state.showToast("بقى ليفل $username هو ${fmt(targetLevel)}")
            onChanged(); onClose()
          } catch (e: Exception) {
            state.showToast(e.message ?: "معرفناش نعدل الليفل")
          } finally { busy = false }
        }
      },
    )
  }
}

@Composable
fun DetailRow(label: String, value: String) {
  Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically) {
    Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp,
      modifier = Modifier.weight(1f))
    Text(value, fontWeight = FontWeight.Bold, fontSize = 13.sp,
      color = MaterialTheme.colorScheme.onSurface)
  }
}

// ---------- الإذاعة والرسالة الخاصة ----------

@Composable
fun AdminBroadcasts(state: AppState) {
  val scope = rememberCoroutineScope()
  var title by remember { mutableStateOf("") }
  var body by remember { mutableStateOf("") }
  var imageUrl by remember { mutableStateOf("") }
  var link by remember { mutableStateOf("") }
  var duration by remember { mutableStateOf("يوم") }
  var sending by remember { mutableStateOf(false) }
  var deleteTarget by remember { mutableStateOf<JSONObject?>(null) }
  var deleteScope by remember { mutableStateOf<String?>(null) }
  var confirmBroadcast by remember { mutableStateOf(false) }
  val list = state.adminBroadcastsList.ifEmpty { state.broadcasts }

  fun load() { state.refreshAdminBroadcasts() }

  LazyColumn(
    verticalArrangement = Arrangement.spacedBy(14.dp),
    contentPadding = PaddingValues(bottom = 20.dp),
  ) {
    item {
      AdminSectionHeader(
        Icons.Rounded.Campaign, "الإذاعة",
        "توصل إشعار على الموبايل وتظهر في الجرس",
      ) { AdminCountPill(list.size, "رسالة") }
    }
    item {
      AdminPanel {
        Column(Modifier.padding(16.dp)) {
          Text(
            "الإذاعة دي هتوصل لكل المستخدمين. الرسالة الخاصة لشخص معين من تفاصيله في قسم المستخدمين.",
            fontSize = 12.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(Modifier.height(12.dp))
          OutlinedTextField(title, { title = it }, label = { Text("عنوان الرسالة") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(13.dp))
          Spacer(Modifier.height(10.dp))
          OutlinedTextField(body, { body = it }, label = { Text("نص الرسالة") },
            modifier = Modifier.fillMaxWidth().height(110.dp),
            shape = RoundedCornerShape(13.dp))
          Spacer(Modifier.height(14.dp))
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Schedule, contentDescription = null,
              tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(7.dp))
            Text("تفضل ظاهرة:", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
          }
          Spacer(Modifier.height(8.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("ساعة", "يوم", "شهر", "دايمًا").forEach { d ->
              FilterChip(selected = duration == d, onClick = { duration = d },
                label = { Text(d, fontSize = 13.sp) })
            }
          }
          Spacer(Modifier.height(14.dp))
          Text("اختياري", fontWeight = FontWeight.Bold, fontSize = 13.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
          Spacer(Modifier.height(8.dp))
          OutlinedTextField(
            imageUrl, { imageUrl = it },
            label = { Text("رابط صورة (اختياري)") },
            leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null) },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(13.dp),
          )
          Spacer(Modifier.height(10.dp))
          OutlinedTextField(
            link, { link = it },
            label = { Text("رابط يفتح عند الضغط (اختياري)") },
            leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null) },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(13.dp),
          )
          Spacer(Modifier.height(14.dp))
          Button(
            onClick = { confirmBroadcast = true },
            enabled = !sending && (title.isNotBlank() || body.isNotBlank()),
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(15.dp),
          ) {
            Icon(Icons.Rounded.Send, contentDescription = null,
              modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
              if (sending) "بتتبعت…" else "ابعت الإذاعة دلوقتي",
              fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp,
            )
          }
          if (confirmBroadcast) {
            AdminConfirm(
              text = "هل أنت متأكد؟ هتبعت الإذاعة دي لكل المستخدمين.",
              confirmLabel = "نعم، ابعت",
              onDismiss = { confirmBroadcast = false },
              onConfirm = {
                confirmBroadcast = false
                sending = true
                scope.launch {
                try {
                  val durationKey = when (duration) {
                    "ساعة" -> "hour"; "يوم" -> "day"; "شهر" -> "month"
                    else -> "forever"
                  }
                  val payload = JSONObject()
                    .put("title", title.trim())
                    .put("body", body.trim())
                    .put("image_url", imageUrl.trim())
                    .put("link_url", link.trim())
                    .put("duration", durationKey)
                    .put("target_username", "")
                  Api.adminCreateBroadcast(payload)
                  state.showToast("الإذاعة اتبعتت لكل المستخدمين")
                  title = ""; body = ""; imageUrl = ""; link = ""
                  load()
                  state.refreshBroadcasts(notify = false)
                } catch (e: Exception) {
                  state.showToast(e.message ?: "معرفناش نبعت الإذاعة")
                } finally { sending = false }
                }
              },
            )
          }
        }
      }
    }
    item {
      AdminPanel {
        Column(Modifier.padding(16.dp)) {
          Text("حذف الرسائل", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
          Spacer(Modifier.height(6.dp))
          Text("اختار تحذف الكل ولا اللي فات عليها أكتر من يوم أو شهر",
            fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
          Spacer(Modifier.height(12.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { deleteScope = "all" },
              modifier = Modifier.weight(1f).height(48.dp),
              shape = RoundedCornerShape(13.dp)) {
              Text("حذف الكل", color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            OutlinedButton(onClick = { deleteScope = "older_day" },
              modifier = Modifier.weight(1f).height(48.dp),
              shape = RoundedCornerShape(13.dp)) {
              Text("أكتر من يوم", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            OutlinedButton(onClick = { deleteScope = "older_month" },
              modifier = Modifier.weight(1f).height(48.dp),
              shape = RoundedCornerShape(13.dp)) {
              Text("أكتر من شهر", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
          }
        }
      }
    }
    if (list.isNotEmpty()) {
      item {
        AdminSectionHeader(Icons.Rounded.Campaign, "اللي اتبعت قبل كده",
          "الإذاعات السابقة")
      }
      items(list) { b ->
        val target = b.strOf("target_username")
        AdminPanel {
          Row(Modifier.padding(horizontal = 15.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(
              Modifier.size(42.dp).clip(RoundedCornerShape(13.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                if (target.isNotBlank()) Icons.Rounded.Person
                else Icons.Rounded.Campaign,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
              )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
              Text(b.strOf("title").ifBlank { "رسالة من الإدارة" },
                fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
              Text(b.strOf("body", "message", "text"), fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
              Spacer(Modifier.height(5.dp))
              Row(verticalAlignment = Alignment.CenterVertically) {
                AdminPill(
                  if (target.isNotBlank()) "خاصة لـ$target" else "لكل الناس",
                  MaterialTheme.colorScheme.primary.copy(alpha = 0.13f),
                  MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Text(relativeTime(b.strOf("created_at", "date")), fontSize = 11.5.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                AdminPill(
                  remainingTime(b.strOf("expires_at")),
                  Color(0xFF7C3AED).copy(alpha = 0.16f),
                  Color(0xFF7C3AED),
                )
              }
            }
            IconButton(onClick = { deleteTarget = b }) {
              Icon(Icons.Rounded.Delete, contentDescription = "احذف الرسالة",
                tint = MaterialTheme.colorScheme.error)
            }
          }
        }
      }
    }
  }

  deleteScope?.let { scopeKey ->
    val scopeLabel = when (scopeKey) {
      "all" -> "كل رسائل الإذاعة"
      "older_day" -> "رسائل الإذاعة اللي فات عليها أكتر من يوم"
      else -> "رسائل الإذاعة اللي فات عليها أكتر من شهر"
    }
    AdminConfirm(
      text = "هل أنت متأكد؟ هتحذف $scopeLabel نهائيًا.",
      confirmLabel = "نعم، احذف", destructive = true,
      onDismiss = { deleteScope = null },
      onConfirm = {
        deleteScope = null
        scope.launch {
          try {
            val res = Api.adminDeleteBroadcasts(scopeKey)
            state.showToast("اتحذف ${fmt(res.longOf("deleted"))} رسالة")
            load()
            state.refreshBroadcasts(notify = false)
          } catch (e: Exception) {
            state.showToast(e.message ?: "معرفناش نحذف الرسائل")
          }
        }
      },
    )
  }
  deleteTarget?.let { b ->
    AdminConfirm(
      text = "متأكد إنك عايز تحذف «${b.strOf("title")}»؟ هتختفي من عند كل المستخدمين.",
      confirmLabel = "نعم، احذف", dismissLabel = "لا", destructive = true,
      onDismiss = { deleteTarget = null },
      onConfirm = {
        val id = b.strOf("id", "_id")
        deleteTarget = null
        scope.launch {
          try {
            Api.adminDeleteBroadcast(id)
            state.showToast("اتحذفت الإذاعة")
            load()
            state.refreshBroadcasts(notify = false)
          } catch (e: Exception) { state.showToast(e.message ?: "معرفناش نحذف") }
        }
      },
    )
  }
}

// ---------- التحكم / أعلام وإعدادات ----------

/**
 * مجموعات الأعلام: كل مجموعة صف واحد واضح حتى لو الخادم بيستخدم
 * اسمين لنفس الحاجة (زي withdraw_enabled وwithdrawals_enabled)؛
 * التبديل بيحفظ كل أسماء المجموعة معًا فلا يبقى اسم شغال واسم واقف.
 */
private data class FlagGroup(
  val keys: List<String>,
  val label: String,
  val description: String,
  val icon: ImageVector,
  val defaultOn: Boolean = true,
)

private val FLAG_GROUPS = listOf(
  FlagGroup(listOf("reading_enabled"), "القراءة",
    "قراءة الآيات والتقدم فيها", Icons.Rounded.MenuBook),
  FlagGroup(listOf("earning_enabled"), "كسب الجواهر",
    "جواهر مقابل كل حرف صح، إيقافه يوقف الكسب بس والقراءة تكمل",
    Icons.Rounded.Diamond),
  FlagGroup(listOf("withdraw_enabled", "withdrawals_enabled"), "السحب",
    "طلبات سحب الجواهر على فودافون كاش", Icons.Rounded.Payments),
  FlagGroup(listOf("ads_enabled", "banner_enabled"), "بانر الإعلانات",
    "المساحة الإعلانية تحت الشاشات", Icons.Rounded.Campaign),
  FlagGroup(listOf("leaderboard_enabled"), "الترتيب",
    "شاشة ترتيب القراء", Icons.Rounded.EmojiEvents),
  FlagGroup(listOf("broadcasts_enabled"), "الإذاعة",
    "رسائل الإدارة والجرس", Icons.Rounded.Campaign),
  FlagGroup(listOf("registration_enabled"), "إنشاء حسابات جديدة",
    "تسجيل مستخدمين جدد", Icons.Rounded.PersonAdd),
  FlagGroup(listOf("maintenance_mode", "maintenance"), "وضع الصيانة",
    "يوقف التطبيق مؤقتًا عن المستخدمين", Icons.Rounded.Shield,
    defaultOn = false),
)

@Composable
fun AdminControl(state: AppState) {
  val scope = rememberCoroutineScope()
  // آخر إعدادات محفوظة فورًا بلا دوّار، وتتحدث في الخلفية؛
  // الحقول ما تتكتبش فوق تعديل الأدمن وهو بيكتب
  val settings = state.adminSettings
  var bannerText by remember { mutableStateOf("") }
  var bannerUrl by remember { mutableStateOf("") }
  var dailyCap by remember { mutableStateOf("") }
  var gemsPerEgp by remember { mutableStateOf("") }
  var minWithdraw by remember { mutableStateOf("") }
  var levelGems by remember { mutableStateOf("") }
  var dailyWithdrawLimit by remember { mutableStateOf("") }
  var maintenanceMessage by remember { mutableStateOf("") }
  var confirmSave by remember { mutableStateOf(false) }
  var pendingSwitch by remember { mutableStateOf<Pair<FlagGroup, Boolean>?>(null) }
  var saving by remember { mutableStateOf(false) }
  var dirty by remember { mutableStateOf(false) }

  LaunchedEffect(settings) {
    if (!dirty && settings != null) {
      bannerText = settings.strOf("banner_text", "ad_banner_text")
      bannerUrl = settings.strOf("banner_url", "ad_banner_url")
      val cap = settings.longOf("daily_gem_cap", "daily_cap", default = 0)
      dailyCap = if (cap > 0) cap.toString() else ""
      gemsPerEgp = settings.longOf("gems_per_egp", default = 5000).toString()
      minWithdraw = settings.longOf("min_withdraw_gems", default = 25000).toString()
      levelGems = settings.longOf("level_gems", default = 10000).toString()
      dailyWithdrawLimit =
        settings.longOf("daily_withdraw_egp_limit", default = 50).toString()
      maintenanceMessage = settings.strOf("maintenance_message")
    }
  }

  Column {
    AdminSectionHeader(
      Icons.Rounded.Tune, "التحكم",
      "شغّل وعطّل أي حاجة من هنا من غير تعديل كود",
    )
    Spacer(Modifier.height(12.dp))
    if (settings == null) {
      AdminEmpty(Icons.Rounded.Tune,
        "لسه مفيش إعدادات محفوظة، هتظهر أول ما توصل من السيرفر")
      return@Column
    }
    val s = settings
    // أعلام معروفة في مجموعاتها، وأي علم إضافي من الخادم يظهر لوحده
    val knownKeys = FLAG_GROUPS.flatMap { it.keys }.toSet()
    val extraKeys = mutableListOf<String>()
    val keys = s.keys()
    while (keys.hasNext()) {
      val k = keys.next()
      if (s.opt(k) is Boolean && k !in knownKeys) extraKeys.add(k)
    }
    // مفاتيح معروفة تظهر حتى لو الخادم لسه مرجعهاش
    val groups = FLAG_GROUPS.filter { group ->
      group.keys.any { s.has(it) } ||
        group.keys.first() in listOf(
          "reading_enabled", "earning_enabled", "withdraw_enabled", "ads_enabled",
          "leaderboard_enabled", "registration_enabled", "maintenance_mode")
    } + extraKeys.map { FlagGroup(listOf(it), it, "", Icons.Rounded.Tune) }

    LazyColumn(
      verticalArrangement = Arrangement.spacedBy(14.dp),
      contentPadding = PaddingValues(bottom = 20.dp),
    ) {
      item {
        AdminPanel {
          Column(Modifier.padding(16.dp)) {
            AdminSectionHeader(Icons.Rounded.Tune, "أعلام الميزات",
              "كل مفتاح بيتحفظ على السيرفر على طول أول ما تبدّله")
            Spacer(Modifier.height(8.dp))
            groups.forEachIndexed { index, group ->
              val value = group.keys.firstOrNull { s.has(it) }
                ?.let { s.optBoolean(it, group.defaultOn) } ?: group.defaultOn
              Row(
                Modifier.fillMaxWidth().padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Box(
                  Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                    .background(
                      if (value) MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)
                      else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                  contentAlignment = Alignment.Center,
                ) {
                  Icon(group.icon, contentDescription = null,
                    tint = if (value) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(21.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                  Text(group.label, fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.5.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                  if (group.description.isNotBlank()) {
                    Text(group.description, fontSize = 12.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant)
                  }
                }
                Spacer(Modifier.width(8.dp))
                Switch(checked = value, onCheckedChange = { checked ->
                  pendingSwitch = group to checked
                })
              }
              if (index < groups.lastIndex) {
                Box(
                  Modifier.fillMaxWidth().height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant
                      .copy(alpha = 0.4f)),
                )
              }
            }
          }
        }
      }
      item {
        AdminPanel {
          Column(Modifier.padding(16.dp)) {
            AdminSectionHeader(Icons.Rounded.Diamond, "الجواهر والسحب والليفل",
              "كل رقم هنا يتحكم في التطبيق والموقع فورًا من غير تعديل كود")
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
              dailyCap, { dailyCap = it.filter { c -> c.isDigit() }; dirty = true },
              label = { Text("حد أقصى جواهر اليوم للمستخدم") },
              supportingText = { Text("سيبه فاضي = بلا حد أقصى، يجمع براحته") },
              leadingIcon = { GemIcon(Modifier.size(22.dp)) },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(13.dp),
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
              dailyWithdrawLimit,
              { dailyWithdrawLimit = it.filter { c -> c.isDigit() }; dirty = true },
              label = { Text("حد سحب الشخص في اليوم (جنيه)") },
              supportingText = { Text("الافتراضي 50 جنيه، وصفر = بلا حد") },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(13.dp),
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
              gemsPerEgp, { gemsPerEgp = it.filter { c -> c.isDigit() }; dirty = true },
              label = { Text("سعر الجواهر: كام جوهرة = 1 جنيه") },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(13.dp),
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
              minWithdraw, { minWithdraw = it.filter { c -> c.isDigit() }; dirty = true },
              label = { Text("أقل سحب (جوهرة)") },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(13.dp),
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
              levelGems, { levelGems = it.filter { c -> c.isDigit() }; dirty = true },
              label = { Text("جواهر الليفل الواحد") },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(13.dp),
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
              bannerText, { bannerText = it; dirty = true },
              label = { Text("نص بانر الإعلانات") },
              modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(13.dp),
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
              bannerUrl, { bannerUrl = it; dirty = true },
              label = { Text("رابط بانر الإعلانات") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(13.dp),
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
              maintenanceMessage, { maintenanceMessage = it; dirty = true },
              label = { Text("رسالة وضع الصيانة") },
              modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(13.dp),
            )
          }
        }
      }
      item {
        Button(
          onClick = { confirmSave = true },
          enabled = !saving,
          modifier = Modifier.fillMaxWidth().height(56.dp),
          shape = RoundedCornerShape(15.dp),
        ) {
          Text(if (saving) "بيتحفظ…" else "احفظ التحكمات",
            fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
        }
      }
    }
  }

  pendingSwitch?.let { (group, checked) ->
    AdminConfirm(
      text = "هل أنت متأكد؟ هت${if (checked) "شغّل" else "وقف"} «${group.label}» " +
        "لكل المستخدمين فورًا.",
      confirmLabel = "نعم، نفّذ", destructive = !checked,
      onDismiss = { pendingSwitch = null },
      onConfirm = {
        pendingSwitch = null
        val updated = JSONObject((settings ?: JSONObject()).toString())
        val payload = JSONObject()
        group.keys.forEach { key ->
          updated.put(key, checked)
          payload.put(key, checked)
        }
        state.adminSettings = updated
        state.store.putCachedJson("admin_settings", updated)
        scope.launch {
          try {
            Api.adminSaveSettings(payload)
            state.showToast("اتحفظ")
            state.refreshConfig()
          } catch (e: Exception) {
            state.adminSettings = settings
            state.store.putCachedJson("admin_settings", settings)
            state.showToast(e.message ?: "معرفناش نحفظ")
          }
        }
      },
    )
  }

  if (confirmSave) {
    AdminConfirm(
      text = "هل أنت متأكد؟ التحكمات دي هتتطبق على كل المستخدمين فورًا " +
        "في التطبيق والموقع.",
      confirmLabel = "نعم، احفظ",
      onDismiss = { confirmSave = false },
      onConfirm = {
        confirmSave = false
        saving = true
        scope.launch {
          try {
            val payload = JSONObject()
              .put("banner_text", bannerText.trim())
              .put("banner_url", bannerUrl.trim())
              .put("daily_gem_cap", dailyCap.toLongOrNull() ?: 0)
              .put("daily_withdraw_egp_limit",
                dailyWithdrawLimit.toLongOrNull() ?: 50)
              .put("maintenance_message", maintenanceMessage.trim())
            gemsPerEgp.toLongOrNull()?.takeIf { it > 0 }
              ?.let { payload.put("gems_per_egp", it) }
            minWithdraw.toLongOrNull()?.takeIf { it > 0 }
              ?.let { payload.put("min_withdraw_gems", it) }
            levelGems.toLongOrNull()?.takeIf { it > 0 }
              ?.let { payload.put("level_gems", it) }
            Api.adminSaveSettings(payload)
            dirty = false
            state.refreshAdminSettings()
            state.showToast("اتحفظت التحكمات")
            state.refreshConfig()
          } catch (e: Exception) {
            state.showToast(e.message ?: "معرفناش نحفظ")
          } finally { saving = false }
        }
      },
    )
  }
}

/**
 * قسم «الكلمات»: كل كلمة مكتوبة في البرنامج يقدر الأدمن يغيّرها
 * براحته، مجمعة حسب الشاشة وقابلة للبحث. كل نص بافتراضيه الحالي
 * وخانة تعديل وحفظ بتأكيد وزر رجوع للافتراضي، وينعكس فورًا في
 * التطبيق والموقع دون تحديث. {…} مكان رقم/اسم يفضل زي ما هو.
 */
@Composable
private fun AdminBootPhrases(state: AppState) {
  val scope = rememberCoroutineScope()
  var phrases by remember { mutableStateOf<List<String>>(emptyList()) }
  var draft by remember { mutableStateOf("") }
  var confirmAdd by remember { mutableStateOf(false) }
  var confirmDelete by remember { mutableStateOf<Int?>(null) }
  var busy by remember { mutableStateOf(false) }
  var localError by remember { mutableStateOf("") }

  fun applyItems(obj: JSONObject) {
    val arr = obj.optJSONArray("items")
    phrases = if (arr == null) emptyList() else List(arr.length()) {
      arr.optString(it)
    }.filter { it.isNotBlank() }
  }
  fun reload() {
    scope.launch {
      try {
        applyItems(Api.adminBootPhrases())
        localError = ""
      } catch (e: Exception) {
        localError = e.message ?: "معرفناش نجيب عبارات صفحة التحميل"
      }
    }
  }
  LaunchedEffect(Unit) { reload() }

  AdminPanel {
    Column(Modifier.padding(15.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          "عبارات صفحة التحميل",
          fontWeight = FontWeight.ExtraBold, fontSize = 16.sp,
          modifier = Modifier.weight(1f),
        )
        if (phrases.isNotEmpty()) AdminCountPill(phrases.size, "عبارة")
      }
      Spacer(Modifier.height(5.dp))
      Text(
        "ضيف عبارات تدبر براحتك وبعدد غير محدود، وهتتبدل في صفحة التحميل عند الكل",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 13.sp, lineHeight = 21.sp,
      )
      Spacer(Modifier.height(10.dp))
      phrases.forEachIndexed { index, phrase ->
        Row(
          Modifier.fillMaxWidth().padding(vertical = 5.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            phrase,
            modifier = Modifier.weight(1f),
            fontSize = 14.sp, lineHeight = 22.sp,
          )
          IconButton(
            onClick = { confirmDelete = index },
            enabled = !busy && phrases.size > 1,
          ) {
            Icon(
              Icons.Rounded.Delete, contentDescription = "احذف العبارة",
              tint = MaterialTheme.colorScheme.error,
            )
          }
        }
      }
      Spacer(Modifier.height(8.dp))
      OutlinedTextField(
        value = draft,
        onValueChange = { if (it.length <= 300) draft = it },
        label = { Text("عبارة تدبر جديدة") },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(13.dp),
        minLines = 1,
        maxLines = 3,
      )
      if (localError.isNotBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(localError, color = MaterialTheme.colorScheme.error,
          fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
      }
      Spacer(Modifier.height(10.dp))
      Button(
        onClick = { confirmAdd = true },
        enabled = !busy && draft.isNotBlank(),
        modifier = Modifier.fillMaxWidth().height(50.dp),
        shape = RoundedCornerShape(13.dp),
      ) {
        Text("ضيف العبارة", fontWeight = FontWeight.ExtraBold)
      }
    }
  }

  if (confirmAdd) {
    AdminConfirm(
      text = "هل أنت متأكد؟ العبارة هتظهر في صفحة التحميل عند الكل.",
      confirmLabel = "نعم، ضيفها",
      onDismiss = { confirmAdd = false },
      onConfirm = {
        confirmAdd = false
        busy = true
        scope.launch {
          try {
            applyItems(Api.adminAddBootPhrase(draft.trim()))
            draft = ""
            localError = ""
            state.refreshConfig()
          } catch (e: Exception) {
            localError = e.message ?: "معرفناش نضيف العبارة"
          } finally { busy = false }
        }
      },
    )
  }
  confirmDelete?.let { index ->
    AdminConfirm(
      text = "هل أنت متأكد؟ العبارة دي هتتحذف من صفحة التحميل.",
      confirmLabel = "نعم، احذف",
      onDismiss = { confirmDelete = null },
      onConfirm = {
        confirmDelete = null
        busy = true
        scope.launch {
          try {
            applyItems(Api.adminDeleteBootPhrase(index))
            localError = ""
            state.refreshConfig()
          } catch (e: Exception) {
            localError = e.message ?: "معرفناش نحذف العبارة"
          } finally { busy = false }
        }
      },
    )
  }
}

private data class AdminTextEntry(
  val key: String, val group: String, val defaultText: String,
  val value: String, val edited: Boolean,
)

@Composable
private fun AdminTexts(state: AppState) {
  val scope = rememberCoroutineScope()
  var entries by remember { mutableStateOf<List<AdminTextEntry>>(emptyList()) }
  var query by remember { mutableStateOf("") }
  var debouncedQuery by remember { mutableStateOf("") }
  var groupFilter by remember { mutableStateOf("") }
  var error by remember { mutableStateOf("") }
  var loaded by remember { mutableStateOf(false) }

  // بحث مؤجل: الكتابة ما تعيدش فلترة 797 نص مع كل حرف على خيط الواجهة
  LaunchedEffect(query) {
    kotlinx.coroutines.delay(250)
    debouncedQuery = query
  }

  fun reload() {
    scope.launch {
      try {
        val raw = Api.adminTexts().items("entries")
        // تحويل JSON لبيانات خفيفة خارج خيط الواجهة مرة واحدة،
        // بدل قراءة JSONObject مع كل إعادة رسم وتمرير
        entries = kotlinx.coroutines.withContext(
          kotlinx.coroutines.Dispatchers.Default,
        ) {
          raw.map {
            AdminTextEntry(
              key = it.strOf("key"), group = it.strOf("group"),
              defaultText = it.strOf("default"), value = it.strOf("value"),
              edited = it.optBoolean("edited"),
            )
          }
        }
        error = ""
      } catch (e: Exception) {
        error = e.message ?: "معرفناش نجيب كلمات البرنامج"
      } finally {
        loaded = true
      }
    }
  }
  LaunchedEffect(Unit) { reload() }

  val groups = remember(entries) {
    entries.map { it.group }.filter { it.isNotBlank() }.distinct()
  }
  val filtered = remember(entries, debouncedQuery, groupFilter) {
    val q = debouncedQuery.trim()
    entries.filter { entry ->
      (groupFilter.isBlank() || entry.group == groupFilter) &&
        (q.isBlank() || entry.defaultText.contains(q) ||
          entry.value.contains(q) || entry.group.contains(q))
    }
  }
  val groupCounts = remember(filtered) {
    filtered.groupingBy { it.group }.eachCount()
  }
  val editedCount = remember(entries) { entries.count { it.edited } }

  // قائمة كسولة واحدة للشاشة كلها (إصلاح تهنيج 1.0.21): قبل كده
  // LazyColumn كانت محشورة تحت ترويسة كبيرة بلا وزن، فمساحة
  // تمريرها صغيرة والشاشة تبان معلقة وما بتنزلش.
  LazyColumn(
    Modifier.fillMaxSize(),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    contentPadding = PaddingValues(bottom = 24.dp),
  ) {
    item(key = "texts-header") {
      AdminSectionHeader(
        Icons.Rounded.TextFields, "الكلمات",
        "غيّر أي كلمة مكتوبة في البرنامج، وهتظهر فورًا عند الكل",
        trailing = {
          if (entries.isNotEmpty()) AdminCountPill(entries.size, "نص")
        },
      )
    }
    item(key = "boot-phrases") { AdminBootPhrases(state) }
    item(key = "texts-search") {
      Column {
        OutlinedTextField(
          value = query,
          onValueChange = { query = it },
          label = { Text("دوّر على كلمة أو شاشة") },
          leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(14.dp),
        )
        if (groups.isNotEmpty()) {
          Spacer(Modifier.height(10.dp))
          Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            FilterChip(
              selected = groupFilter.isBlank(),
              onClick = { groupFilter = "" },
              label = { Text("كل الشاشات") },
            )
            groups.forEach { group ->
              FilterChip(
                selected = groupFilter == group,
                onClick = { groupFilter = if (groupFilter == group) "" else group },
                label = { Text(group) },
              )
            }
          }
        }
        if (editedCount > 0) {
          Spacer(Modifier.height(8.dp))
          Text(
            "فيه ${fmt(editedCount)} نص متعدل عن الافتراضي",
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold, fontSize = 13.sp,
          )
        }
      }
    }
    when {
      error.isNotBlank() && entries.isEmpty() -> item(key = "texts-error") {
        AdminEmpty(Icons.Rounded.TextFields, error)
      }
      loaded && filtered.isEmpty() -> item(key = "texts-empty") {
        AdminEmpty(
          Icons.Rounded.Search, "مفيش كلمة مطابقة لبحثك، جرّب كلمة تانية")
      }
      else -> {
        var lastGroup = ""
        filtered.forEach { entry ->
          if (entry.group != lastGroup) {
            lastGroup = entry.group
            val group = entry.group
            item(key = "group-$group") {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                  Modifier.size(34.dp).clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)),
                  contentAlignment = Alignment.Center,
                ) {
                  Icon(Icons.Rounded.TextFields, contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(9.dp))
                Text(group, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                Spacer(Modifier.width(8.dp))
                AdminCountPill(groupCounts[group] ?: 0, "نص")
              }
            }
          }
          item(key = entry.key) {
            AdminTextCard(state, entry) { reload() }
          }
        }
      }
    }
  }
}

@Composable
private fun AdminTextCard(
  state: AppState,
  entry: AdminTextEntry,
  onChanged: () -> Unit,
) {
  val scope = rememberCoroutineScope()
  val key = entry.key
  val defaultText = entry.defaultText
  val current = entry.value.ifBlank { defaultText }
  // البطاقة مقفولة افتراضيًا وخانة التعديل تظهر عند الفتح بس:
  // 797 خانة نص مرسومة أثناء التمرير كانت بتخنق الموبايل
  var expanded by remember(key) { mutableStateOf(false) }
  var draft by remember(key, current) { mutableStateOf(current) }
  var confirmSave by remember { mutableStateOf(false) }
  var confirmReset by remember { mutableStateOf(false) }
  var busy by remember { mutableStateOf(false) }
  var localError by remember { mutableStateOf("") }
  val edited = entry.edited
  val maxLen = minOf(2000, maxOf(320, defaultText.length * 3))

  AdminPanel(Modifier.clickable { expanded = !expanded }) {
    Column(Modifier.padding(15.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          entry.group,
          color = MaterialTheme.colorScheme.primary,
          fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp,
          modifier = Modifier.weight(1f),
        )
        if (edited) {
          AdminPill(
            text = "متعدل",
            container = Color(0xFFC2410C),
            content = Color.White,
          )
        }
      }
      Spacer(Modifier.height(8.dp))
      Text("النص الافتراضي", fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.Bold)
      Spacer(Modifier.height(3.dp))
      // الافتراضي يتعرض خامًا كما هو، لا يمر بتعديلات الكلمات
      androidx.compose.material3.Text(
        defaultText,
        fontSize = 14.sp, lineHeight = 22.sp,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = if (expanded) Int.MAX_VALUE else 2,
        overflow = TextOverflow.Ellipsis,
      )
      if (!expanded) {
        Spacer(Modifier.height(6.dp))
        Text(
          "اضغط للتعديل",
          fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.primary,
        )
      }
      if (expanded) {
      if (defaultText.contains("{…}")) {
        Spacer(Modifier.height(5.dp))
        Text(
          "خلي {…} مكان الرقم أو الاسم زي ما هي عشان القيمة تظهر صح",
          fontSize = 12.sp, color = MaterialTheme.colorScheme.primary,
          fontWeight = FontWeight.SemiBold,
        )
      }
      Spacer(Modifier.height(10.dp))
      OutlinedTextField(
        value = draft,
        onValueChange = { if (it.length <= maxLen) draft = it },
        label = { Text("النص اللي هيظهر للناس") },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(13.dp),
        minLines = 1,
        maxLines = 5,
      )
      Row(
        Modifier.fillMaxWidth().padding(top = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          if (draft.trim() == current) "مفيش تغيير لسه"
          else "فيه تغيير ما اتحفظش",
          fontSize = 12.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("${fmt(draft.length)} / ${fmt(maxLen)}", fontSize = 12.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      if (localError.isNotBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(localError, color = MaterialTheme.colorScheme.error,
          fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
      }
      Spacer(Modifier.height(11.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Button(
          onClick = { confirmSave = true },
          enabled = !busy && draft.isNotBlank() && draft.trim() != current,
          modifier = Modifier.weight(1f).height(50.dp),
          shape = RoundedCornerShape(13.dp),
        ) {
          Text(if (busy) "بيتحفظ…" else "احفظ الكلمة",
            fontWeight = FontWeight.ExtraBold)
        }
        OutlinedButton(
          onClick = { confirmReset = true },
          enabled = !busy && (edited || draft != defaultText),
          modifier = Modifier.weight(1f).height(50.dp),
          shape = RoundedCornerShape(13.dp),
        ) {
          Text("رجوع للافتراضي", fontWeight = FontWeight.Bold)
        }
      }
      }
    }
  }

  if (confirmSave) {
    AdminConfirm(
      text = "هل أنت متأكد؟ الكلمة الجديدة هتظهر فورًا لكل المستخدمين " +
        "في التطبيق والموقع.",
      confirmLabel = "نعم، احفظ",
      onDismiss = { confirmSave = false },
      onConfirm = {
        confirmSave = false
        busy = true
        localError = ""
        scope.launch {
          try {
            Api.adminSaveText(key, draft.trim())
            state.refreshConfig()
            state.showToast("اتحفظت الكلمة")
            onChanged()
          } catch (e: Exception) {
            localError = e.message ?: "معرفناش نحفظ الكلمة"
          } finally { busy = false }
        }
      },
    )
  }
  if (confirmReset) {
    AdminConfirm(
      text = "هل أنت متأكد؟ الكلمة هترجع للنص الافتراضي فورًا " +
        "في التطبيق والموقع.",
      confirmLabel = "نعم، رجّعها",
      onDismiss = { confirmReset = false },
      onConfirm = {
        confirmReset = false
        busy = true
        localError = ""
        scope.launch {
          try {
            Api.adminResetText(key)
            draft = defaultText
            state.refreshConfig()
            state.showToast("رجعت للافتراضي")
            onChanged()
          } catch (e: Exception) {
            localError = e.message ?: "معرفناش نرجع الكلمة"
          } finally { busy = false }
        }
      },
    )
  }
}

// ---------- لوج المستخدم وتحليل الاستخدام (أحمد 1.0.25) ----------

@Composable
private fun AdminUserLog(username: String) {
  var data by remember(username) { mutableStateOf<JSONObject?>(null) }
  LaunchedEffect(username) {
    data = runCatching { Api.adminUserLog(username) }.getOrNull()
  }
  Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Rounded.Warning, contentDescription = null,
      tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
    Spacer(Modifier.width(7.dp))
    Text("اللوج (أحدث شهر بس)", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
  }
  Spacer(Modifier.height(8.dp))
  val d = data
  if (d == null) {
    Text("بنجهز اللوج…", fontSize = 13.sp,
      color = MaterialTheme.colorScheme.onSurfaceVariant)
    return
  }
  Text("جمع النهاردة ${fmt(d.longOf("gems_today"))} جوهرة في ${fmt(d.longOf("ayahs_today"))} آية",
    fontSize = 14.sp, fontWeight = FontWeight.Bold)
  Spacer(Modifier.height(10.dp))
  Text("سحبه", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
  Spacer(Modifier.height(6.dp))
  val ws = d.optJSONObject("withdraw_stats")
  listOf("today" to "النهاردة", "week" to "الأسبوع",
         "month" to "الشهر", "total" to "الإجمالي كله")
    .chunked(2).forEach { pair ->
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        pair.forEach { (key, label) ->
          val w = ws?.optJSONObject(key)
          Box(
            Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
              .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
              .padding(10.dp),
          ) {
            Column {
              Text(label, fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
              Text("${w?.optDouble("egp") ?: 0.0} جنيه",
                fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
              Text("${fmt(w?.longOf("gems") ?: 0)} جوهرة • ${fmt(w?.longOf("count") ?: 0)} طلب",
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
          }
        }
      }
      Spacer(Modifier.height(8.dp))
    }
  val items = d.items("items").take(60)
  if (items.isEmpty()) Text("مفيش لوج في آخر شهر", fontSize = 13.sp,
    color = MaterialTheme.colorScheme.onSurfaceVariant)
  items.forEach { r ->
    val secs = (r.longOf("duration_ms") / 1000).coerceAtLeast(0)
    Text(
      "سورة ${fmt(r.optInt("surah"))} آية ${fmt(r.optInt("ayah"))} • " +
        "+${fmt(r.longOf("gems"))} جوهرة • قرأها في ${fmt(secs)} ثانية • " +
        "بدأ ${relativeTime(r.strOf("started_at"))} وخلص ${relativeTime(r.strOf("created_at"))}",
      fontSize = 12.5.sp,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.padding(vertical = 2.dp),
    )
  }
}

@Composable
private fun AdminUsageAnalysis(state: AppState) {
  val scope = rememberCoroutineScope()
  var data by remember { mutableStateOf<JSONObject?>(null) }
  var detailUser by remember { mutableStateOf<JSONObject?>(null) }
  LaunchedEffect(Unit) {
    data = runCatching { Api.adminUsageAnalysis() }.getOrNull()
  }
  Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
    AdminSectionHeader(Icons.Rounded.Warning, "تحليل استخدام المستخدمين",
      "سرعة غير طبيعية = تحذير سكربت؛ الختمة الطبيعية ربع لنص ساعة كحد أقصى سرعة")
    Spacer(Modifier.height(12.dp))
    val d = data
    if (d == null) {
      Text("بنجهز التحليل…", color = MaterialTheme.colorScheme.onSurfaceVariant)
      return@Column
    }
    val warnings = d.items("warnings")
    if (warnings.isEmpty()) {
      Text("مفيش تحذيرات سرعة غير طبيعية دلوقتي",
        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
      Spacer(Modifier.height(12.dp))
    }
    d.items("items").forEach { r ->
      val suspicious = r.optBoolean("suspicious")
      Box(
        Modifier.fillMaxWidth().padding(vertical = 5.dp)
          .clip(RoundedCornerShape(14.dp))
          .background(if (suspicious) Color(0xFF7F1010)
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
          // الضغط على المستخدم في التحليل يجيب تفاصيله (أحمد 1.0.26)
          .clickable {
            val uname = r.strOf("username")
            scope.launch {
              detailUser = runCatching { Api.adminUser(uname) }
                .getOrDefault(JSONObject().put("username", uname))
            }
          }
          .padding(14.dp),
      ) {
        Column {
          Text(
            (if (suspicious) "⚠ تحذير سكربت: " else "") + r.strOf("username"),
            fontWeight = FontWeight.ExtraBold, fontSize = 15.sp,
            color = if (suspicious) Color.White
              else MaterialTheme.colorScheme.onSurface)
          Text(
            "جمع ${fmt(r.longOf("gems_week"))} جوهرة في ${fmt(r.longOf("ayahs_week"))} آية " +
              "الأسبوع ده • معدله يخلص الختمة في ${r.optDouble("projected_khatma_minutes")} دقيقة • " +
              "آخر نشاط ${relativeTime(r.strOf("last_at"))}",
            fontSize = 13.sp,
            color = if (suspicious) Color(0xFFFFE4E4)
              else MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
    }
  }
  detailUser?.let { raw ->
    AdminUserDialog(state, raw.optJSONObject("user") ?: raw,
      onClose = { detailUser = null },
      onChanged = { state.refreshAdminUsers() })
  }
}

private val MODERATOR_PERM_LABELS = listOf(
  "stats" to "نظرة عامة والإحصائيات",
  "users" to "شوف المستخدمين وتفاصيلهم",
  "withdrawals" to "طلبات السحب والدفع",
  "ban" to "حظر وإلغاء حظر",
  "balance" to "تعديل رصيد الجواهر",
  "level" to "تعديل الليفل",
  "log" to "اللوج وسحب المستخدم",
  "usage" to "تحليل الاستخدام",
  "broadcast" to "الإذاعة",
  "message" to "رسالة خاصة",
  "words" to "الكلمات وعبارات التحميل",
  "settings" to "التحكم والإعدادات",
)

/** صلاحية مشرف يديها الأدمن بس بصلاحيات محددة (أحمد 1.0.25) */
@Composable
private fun AdminModeratorSection(state: AppState, username: String, u: JSONObject) {
  val scope = rememberCoroutineScope()
  var isMod by remember(u) { mutableStateOf(u.optBoolean("is_moderator")) }
  var perms by remember(u) {
    mutableStateOf(
      u.optJSONArray("permissions")?.let { a ->
        List(a.length()) { a.optString(it) }.toSet()
      } ?: emptySet())
  }
  var busy by remember { mutableStateOf(false) }
  fun save(mod: Boolean, p: Set<String>) {
    busy = true
    scope.launch {
      try {
        Api.adminSetModerator(username, mod, p.toList())
        isMod = mod; perms = if (mod) p else emptySet()
        state.showToast(if (mod) "بقى مشرف بصلاحياته" else "اتشالت صلاحية المشرف")
      } catch (e: Exception) {
        state.showToast(e.message ?: "معرفناش نحفظ")
      } finally { busy = false }
    }
  }
  Text("صلاحية مشرف", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
  Spacer(Modifier.height(4.dp))
  Text("المشرف يشوف ويعمل اللي تحدده بس، والخادم يمنع الباقي",
    fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
  Row(verticalAlignment = Alignment.CenterVertically) {
    Text("مشرف", modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
    Switch(checked = isMod, enabled = !busy,
      onCheckedChange = { save(it, perms) })
  }
  if (isMod) {
    MODERATOR_PERM_LABELS.forEach { (key, label) ->
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 13.5.sp)
        Switch(checked = key in perms, enabled = !busy,
          onCheckedChange = { on ->
            save(true, if (on) perms + key else perms - key)
          })
      }
    }
  }
}
