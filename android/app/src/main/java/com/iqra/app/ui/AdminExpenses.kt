package com.iqra.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.iqra.app.data.ExpensePeriodTotals
import com.iqra.app.data.ManualExpense
import com.iqra.app.data.egyptDayStartMillis
import com.iqra.app.data.egyptMonthStartMillis
import com.iqra.app.data.fmt
import com.iqra.app.data.gemsToPiasters
import com.iqra.app.data.longOf
import com.iqra.app.data.manualExpensesSince
import com.iqra.app.data.parseEgpToPiasters
import com.iqra.app.data.parseServerMillis
import com.iqra.app.data.piastersText
import com.iqra.app.data.relativeTime
import com.iqra.app.data.strOf
import org.json.JSONObject

@Composable
internal fun AdminExpenses(state: AppState) {
  LaunchedEffect(state.me?.username) { state.loadAdminManualExpenses() }
  var amount by remember { mutableStateOf("") }
  var reason by remember { mutableStateOf("") }
  var editing by remember { mutableStateOf<ManualExpense?>(null) }
  var deleteTarget by remember { mutableStateOf<ManualExpense?>(null) }
  var confirmDeleteAll by remember { mutableStateOf(false) }
  var search by remember { mutableStateOf("") }
  var feedback by remember { mutableStateOf("") }

  val now = System.currentTimeMillis()
  val manual = state.adminManualExpenses
  val statsRoot = state.adminStats
  val s = statsRoot?.optJSONObject("stats") ?: statsRoot

  fun periodPiasters(
    objectKey: String,
    piastersKeys: List<String>,
    gemsKeys: List<String>,
  ): Long? {
    if (s == null) return null
    val obj = s.optJSONObject(objectKey)
    if (obj != null) {
      piastersKeys.firstOrNull { obj.has(it) }?.let { return obj.longOf(it) }
      gemsKeys.firstOrNull { obj.has(it) }?.let {
        return gemsToPiasters(obj.longOf(it), state.gemsPerEgp)
      }
      if (obj.has("gems")) {
        return gemsToPiasters(obj.longOf("gems"), state.gemsPerEgp)
      }
    }
    piastersKeys.firstOrNull { s.has(it) }?.let { return s.longOf(it) }
    gemsKeys.firstOrNull { s.has(it) }?.let {
      return gemsToPiasters(s.longOf(it), state.gemsPerEgp)
    }
    return null
  }

  fun totals(
    manualPiasters: Long,
    withdrawalObject: String,
    withdrawalPiasters: List<String>,
    withdrawalGems: List<String>,
    donationPiasters: List<String>,
    donationGems: List<String>,
  ) = ExpensePeriodTotals(
    manualPiasters = manualPiasters,
    withdrawalsPiasters = periodPiasters(
      withdrawalObject, withdrawalPiasters, withdrawalGems),
    programDonationsPiasters = periodPiasters(
      "", donationPiasters, donationGems),
  )

  val today = totals(
    manualExpensesSince(manual, egyptDayStartMillis(now), now),
    "transferred_today",
    listOf("withdrawals_today_piasters", "transferred_today_piasters"),
    listOf("withdrawals_today_gems", "transferred_today_gems"),
    listOf("program_donations_today_piasters"),
    listOf("program_donations_today_gems", "donations_today_gems"),
  )
  val month = totals(
    manualExpensesSince(manual, egyptMonthStartMillis(now), now),
    "transferred_month",
    listOf("withdrawals_month_piasters", "transferred_month_piasters"),
    listOf("withdrawals_month_gems", "transferred_month_gems"),
    listOf("program_donations_month_piasters"),
    listOf("program_donations_month_gems", "donations_month_gems"),
  )
  val total = totals(
    manual.sumOf { it.amountPiasters },
    "transferred_total",
    listOf("withdrawals_total_piasters", "transferred_total_piasters"),
    listOf("withdrawals_total_gems", "transferred_total_gems"),
    listOf("program_donations_total_piasters", "donations_total_piasters"),
    listOf(
      "program_donations_total_gems", "donations_total_gems",
      "program_donation_gems", "donation_gems_total"),
  )

  val donors = state.proofs.filter {
    it.strOf("kind", "type") == "program_donation"
  }.sortedByDescending {
    parseServerMillis(it.strOf("created_at", "date", "paid_at"))
  }.take(10)

  val visible = manual.filter {
    search.isBlank() || it.reason.contains(search.trim(), ignoreCase = true)
  }

  fun clearForm() {
    amount = ""
    reason = ""
    editing = null
  }

  LazyColumn(
    verticalArrangement = Arrangement.spacedBy(14.dp),
    contentPadding = PaddingValues(bottom = 20.dp),
  ) {
    item {
      AdminPanel {
        Column(Modifier.padding(16.dp)) {
          AdminSectionHeader(
            Icons.Rounded.ReceiptLong,
            "المصاريف",
            "الصافي = مصاريفك اليدوية + سحوبات الناس − تبرعات البرنامج",
          )
          Spacer(Modifier.height(14.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ExpenseNetTile("النهاردة", today, Modifier.weight(1f))
            ExpenseNetTile("الشهر ده", month, Modifier.weight(1f))
          }
          Spacer(Modifier.height(10.dp))
          ExpenseNetTile("إجمالي المصاريف", total, Modifier.fillMaxWidth())
          Spacer(Modifier.height(12.dp))
          ExpenseBreakdown("النهاردة", today)
          ExpenseBreakdown("الشهر ده", month)
          ExpenseBreakdown("الإجمالي", total)
          if (!today.complete || !month.complete || !total.complete) {
            Spacer(Modifier.height(8.dp))
            Text(
              "لو رقم مكتوب جنبه «لسه مش مكتمل» يبقى سحوبات أو " +
                "تبرعات الفترة دي هتظهر كاملة بعد تحديث الخادم.",
              fontSize = 12.5.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            "مين اتبرع للبرنامج؟",
            "أحدث المتبرعين؛ تبرعهم بينقص من صافي مصاريفك",
          )
          Spacer(Modifier.height(12.dp))
          if (donors.isEmpty()) {
            Text(
              "لسه مفيش تبرعات برنامج ظاهرة هنا.",
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          } else {
            donors.forEach { row ->
              val gems = row.longOf(
                "gems", "amount_gems", "donation_gems", "amount")
              val name = row.strOf(
                "donor_name", "donor_display_name", "from_name", "name")
              val email = row.strOf("donor_email", "from_email", "email")
              val who = when {
                name.isNotBlank() && name != "فاعل خير" && email.isNotBlank() ->
                  "$name ($email)"
                name.isNotBlank() && name != "فاعل خير" -> name
                email.isNotBlank() -> "فاعل خير ($email)"
                else -> "فاعل خير"
              }
              Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(Modifier.weight(1f)) {
                  Text(who, fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                  Text(
                    relativeTime(row.strOf("created_at", "date", "paid_at")),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                Text(
                  "-${piastersText(gemsToPiasters(gems, state.gemsPerEgp))}",
                  fontWeight = FontWeight.ExtraBold,
                  color = Color(0xFF16A34A),
                )
              }
            }
          }
        }
      }
    }

    item {
      AdminPanel {
        Column(Modifier.padding(16.dp)) {
          AdminSectionHeader(
            if (editing == null) Icons.Rounded.Add else Icons.Rounded.Edit,
            if (editing == null) "ضيف مصروف يدوي" else "عدّل المصروف",
            "السجل ده فيه اللي كتبته بنفسك بس، زي الإعلان الممول",
          )
          Spacer(Modifier.height(14.dp))
          OutlinedTextField(
            value = amount,
            onValueChange = { amount = it.take(20) },
            label = { Text("المبلغ بالجنيه") },
            placeholder = { Text("مثال: 500 أو 12.50") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          Spacer(Modifier.height(10.dp))
          OutlinedTextField(
            value = reason,
            onValueChange = { reason = it.take(300) },
            label = { Text("السبب (اختياري)") },
            placeholder = { Text("مثال: إعلان ممول") },
            modifier = Modifier.fillMaxWidth(),
          )
          if (feedback.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(feedback, color = MaterialTheme.colorScheme.primary,
              fontWeight = FontWeight.Bold, fontSize = 13.sp)
          }
          Spacer(Modifier.height(12.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
              onClick = {
                val piasters = parseEgpToPiasters(amount)
                if (piasters == null) {
                  feedback = "اكتب مبلغ صحيح بالجنيه، زي 500 أو 12.50"
                } else {
                  val ok = if (editing == null) {
                    state.addAdminManualExpense(piasters, reason)
                  } else {
                    state.editAdminManualExpense(editing!!.id, piasters, reason)
                  }
                  feedback = if (ok) {
                    if (editing == null) "اتسجل المصروف" else "اتعدل المصروف"
                  } else "ما اتسجلش، جرّب تاني"
                  if (ok) clearForm()
                }
              },
              modifier = Modifier.weight(1f),
            ) {
              Text(
                if (editing == null) "ضيف المصروف" else "احفظ التعديل",
                fontWeight = FontWeight.ExtraBold,
              )
            }
            if (editing != null) {
              OutlinedButton(onClick = { clearForm(); feedback = "" }) {
                Text("إلغاء")
              }
            }
          }
        }
      }
    }

    item {
      AdminPanel {
        Column(Modifier.padding(16.dp)) {
          AdminSectionHeader(
            Icons.Rounded.ReceiptLong,
            "سجل مصاريفك اليدوية",
            "سحوبات الناس وتبرعات البرنامج مش هنا ومش بتتحذف",
            trailing = {
              if (manual.isNotEmpty()) {
                OutlinedButton(onClick = { confirmDeleteAll = true }) {
                  Icon(Icons.Rounded.Delete, contentDescription = null,
                    modifier = Modifier.size(17.dp))
                  Spacer(Modifier.width(5.dp))
                  Text("حذف الكل")
                }
              }
            },
          )
          Spacer(Modifier.height(12.dp))
          OutlinedTextField(
            value = search,
            onValueChange = { search = it.take(100) },
            label = { Text("دوّر في أسباب المصاريف") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
    }

    if (visible.isEmpty()) {
      item {
        AdminEmpty(
          Icons.Rounded.ReceiptLong,
          if (manual.isEmpty()) {
            "لسه ما كتبتش أي مصروف يدوي"
          } else {
            "مفيش مصروف يدوي مطابق لبحثك"
          },
        )
      }
    } else {
      items(visible, key = { it.id }) { item ->
        AdminPanel {
          Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              Modifier.size(42.dp).clip(CircleShape)
                .background(Color(0xFFF97316).copy(alpha = 0.14f)),
              contentAlignment = Alignment.Center,
            ) {
              Icon(Icons.Rounded.Payments, contentDescription = null,
                tint = Color(0xFFF97316))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
              Text(
                item.reason.ifBlank { "مصروف يدوي" },
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                relativeTime(item.createdAtMillis.toString()) +
                  if (item.updatedAtMillis > item.createdAtMillis) {
                    " • اتعدل ${relativeTime(item.updatedAtMillis.toString())}"
                  } else "",
                fontSize = 12.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Text(
              piastersText(item.amountPiasters),
              fontWeight = FontWeight.ExtraBold,
              color = Color(0xFFC2410C),
            )
            IconButton(onClick = {
              editing = item
              amount = expenseAmountInput(item.amountPiasters)
              reason = item.reason
              feedback = ""
            }) {
              Icon(Icons.Rounded.Edit, contentDescription = "تعديل المصروف")
            }
            IconButton(onClick = { deleteTarget = item }) {
              Icon(Icons.Rounded.Delete, contentDescription = "حذف المصروف",
                tint = MaterialTheme.colorScheme.error)
            }
          }
        }
      }
    }
  }

  deleteTarget?.let { item ->
    AdminConfirm(
      text = "متأكد إنك عايز تحذف مصروف «${item.reason.ifBlank { "مصروف يدوي" }}» " +
        "بقيمة ${piastersText(item.amountPiasters)}؟",
      confirmLabel = "أيوه، احذفه",
      destructive = true,
      onConfirm = {
        state.deleteAdminManualExpense(item.id)
        if (editing?.id == item.id) clearForm()
        deleteTarget = null
        feedback = "اتحذف المصروف"
      },
      onDismiss = { deleteTarget = null },
    )
  }
  if (confirmDeleteAll) {
    AdminConfirm(
      text = "متأكد إنك عايز تحذف كل مصاريفك اليدوية " +
        "(${fmt(manual.size)} سجل)؟ سحوبات الناس وتبرعات البرنامج مش هتتمس.",
      confirmLabel = "أيوه، احذف الكل",
      destructive = true,
      onConfirm = {
        state.deleteAllAdminManualExpenses()
        clearForm()
        confirmDeleteAll = false
        feedback = "اتحذفت كل المصاريف اليدوية"
      },
      onDismiss = { confirmDeleteAll = false },
    )
  }
}

@Composable
private fun ExpenseNetTile(
  label: String,
  totals: ExpensePeriodTotals,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier.clip(RoundedCornerShape(16.dp))
      .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
      .padding(horizontal = 14.dp, vertical = 12.dp),
  ) {
    Column {
      Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
      Spacer(Modifier.height(5.dp))
      Text(
        piastersText(totals.netPiasters),
        fontWeight = FontWeight.ExtraBold,
        fontSize = 17.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      if (!totals.complete) {
        Text("لسه مش مكتمل", fontSize = 11.5.sp,
          color = MaterialTheme.colorScheme.error,
          fontWeight = FontWeight.Bold)
      }
    }
  }
}

@Composable
private fun ExpenseBreakdown(label: String, totals: ExpensePeriodTotals) {
  Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
    Text(label, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
    ExpenseLine("مصاريفك اليدوية", piastersText(totals.manualPiasters))
    ExpenseLine(
      "سحوبات الناس",
      totals.withdrawalsPiasters?.let { "+${piastersText(it)}" }
        ?: "هيظهر بعد تحديث الخادم",
    )
    ExpenseLine(
      "تبرعات البرنامج",
      totals.programDonationsPiasters?.let { "-${piastersText(it)}" }
        ?: "هيظهر بعد تحديث الخادم",
    )
  }
}

@Composable
private fun ExpenseLine(label: String, value: String) {
  Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
    Text(label, Modifier.weight(1f), fontSize = 12.5.sp,
      color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
  }
}

private fun expenseAmountInput(piasters: Long): String {
  val pounds = piasters / 100L
  val rest = piasters % 100L
  return when {
    rest == 0L -> pounds.toString()
    rest % 10L == 0L -> "$pounds.${rest / 10L}"
    else -> "$pounds.${rest.toString().padStart(2, '0')}"
  }
}
