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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import com.iqra.app.data.egpText
import com.iqra.app.data.fmt
import com.iqra.app.data.longOf
import com.iqra.app.data.strOf
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode

private data class AdminRewardPeriod(
  val key: String,
  val label: String,
  val collected: Long,
  val pool: Long,
  val rewards: List<Long>,
)

private fun percentText(value: Double): String {
  if (!value.isFinite()) return "0"
  val bd = BigDecimal.valueOf(value)
    .setScale(6, RoundingMode.HALF_UP)
    .stripTrailingZeros()
  return bd.toPlainString().ifBlank { "0" }
}

private fun shareText(value: Double): String = percentText(value)

/**
 * خانة «الترتيب» في الأدمن: تحكم كامل في مكافآت الترتيب من غير
 * مبرمج. تشغيل/تعطيل، نسبة إجمالية، أي عدد فائزين، نسبة كل مركز،
 * وتفاصيل اليوم والأسبوع والشهر قبل الحفظ وبعده.
 */
@Composable
fun AdminLeaderboard(state: AppState) {
  val scope = rememberCoroutineScope()
  val saved = state.leaderboardRewardConfig.normalized()
  var enabled by remember { mutableStateOf(saved.enabled) }
  var totalPercentText by remember { mutableStateOf(percentText(saved.totalPercent)) }
  var winnerCountText by remember { mutableStateOf(saved.winnerCount.toString()) }
  var winnerCount by remember { mutableStateOf(saved.winnerCount) }
  val shares = remember {
    mutableStateListOf<String>().also { list ->
      list.addAll(saved.shares.map(::shareText))
    }
  }
  var dailyResetHourText by remember {
    mutableStateOf(state.dailyTasksConfig.leaderboardDailyResetHourCairo.toString())
  }
  var dirty by remember { mutableStateOf(false) }
  var saving by remember { mutableStateOf(false) }
  var confirmSave by remember { mutableStateOf(false) }

  LaunchedEffect(Unit) {
    state.refreshAdminSettings()
    state.refreshAdminStats()
    listOf("daily", "weekly", "monthly").forEach { state.refreshLeaderboard(it) }
  }
  LaunchedEffect(saved) {
    if (!dirty) {
      enabled = saved.enabled
      totalPercentText = percentText(saved.totalPercent)
      winnerCountText = saved.winnerCount.toString()
      winnerCount = saved.winnerCount
      shares.clear()
      shares.addAll(saved.shares.map(::shareText))
    }
  }

  LaunchedEffect(state.dailyTasksConfig.leaderboardDailyResetHourCairo) {
    if (!dirty) {
      dailyResetHourText =
        state.dailyTasksConfig.leaderboardDailyResetHourCairo.toString()
    }
  }

  fun setShares(values: List<Double>) {
    shares.clear()
    shares.addAll(values.map(::shareText))
    dirty = true
  }

  fun resizeShares(count: Int) {
    val old = shares.map { it.toDoubleOrNull() ?: 0.0 }
    val defaults = LeaderboardRewardConfig.defaultShares(count)
    val next = List(count) { i -> old.getOrNull(i) ?: defaults[i] }
      .toMutableList()
    val sum = next.sum()
    if (sum > 0.0 && kotlin.math.abs(sum - 100.0) >= 0.000001) {
      for (i in next.indices) next[i] = next[i] * 100.0 / sum
      next[count - 1] += 100.0 - next.sum()
    }
    winnerCount = count
    winnerCountText = count.toString()
    setShares(next)
  }

  fun applyWinnerCount() {
    val count = winnerCountText.toIntOrNull()
    if (count == null || count < 1 ||
      count > LeaderboardRewardConfig.MAX_WINNER_COUNT) {
      state.showToast(
        "اكتب عدد فائزين من 1 ل${fmt(LeaderboardRewardConfig.MAX_WINNER_COUNT)}")
      return
    }
    resizeShares(count)
  }

  val draftTotalPercent = totalPercentText.toDoubleOrNull()
  val draftShareValues = shares.map { it.toDoubleOrNull() }
  val sharesSum = draftShareValues.filterNotNull().sum()
  val draftDailyResetHour = dailyResetHourText.toIntOrNull()
  val draftValid = draftDailyResetHour != null &&
    draftDailyResetHour in 0..23 &&
    draftTotalPercent != null &&
    draftTotalPercent.isFinite() &&
    draftTotalPercent in 0.0..100.0 &&
    winnerCount in 1..LeaderboardRewardConfig.MAX_WINNER_COUNT &&
    shares.size == winnerCount &&
    draftShareValues.all { it != null && it.isFinite() && it >= 0.0 } &&
    kotlin.math.abs(sharesSum - 100.0) < 0.001
  val draftConfig = if (draftValid) {
    LeaderboardRewardConfig(
      enabled = enabled,
      totalPercent = draftTotalPercent!!,
      winnerCount = winnerCount,
      shares = draftShareValues.filterNotNull(),
    ).normalized()
  } else {
    saved.copy(enabled = enabled)
  }

  val stats = state.adminStats?.let { it.optJSONObject("stats") ?: it }
  fun collectedFor(period: String): Long {
    val meta = state.leaderboardRewardMetaByPeriod[period]
    val fromMeta = listOf(
      "period_total_gems", "total_period_gems", "period_gems",
    ).firstNotNullOfOrNull { key ->
      meta?.optLong(key, 0L)?.takeIf { it > 0 }
    }
    if (fromMeta != null) return fromMeta
    val fromStats = when (period) {
      "daily" -> stats?.longOf("gems_issued_today") ?: 0L
      "weekly" -> stats?.longOf("gems_issued_week") ?: 0L
      else -> stats?.longOf("gems_issued_month") ?: 0L
    }
    if (fromStats > 0) return fromStats
    return state.leaderboardByPeriod[period].orEmpty()
      .sumOf { it.longOf("gems", "total_gems", "earned", "score") }
  }

  val periods = listOf(
    "daily" to "النهاردة",
    "weekly" to "الأسبوع",
    "monthly" to "الشهر",
  ).map { (key, label) ->
    val collected = collectedFor(key)
    val pool = leaderboardRewardPool(collected, draftConfig)
    AdminRewardPeriod(
      key = key,
      label = label,
      collected = collected,
      pool = pool,
      rewards = leaderboardRewardsFromPool(pool, draftConfig),
    )
  }

  LazyColumn(
    verticalArrangement = Arrangement.spacedBy(14.dp),
    contentPadding = PaddingValues(bottom = 24.dp),
  ) {
    item {
      AdminPanel {
        Column(Modifier.padding(16.dp)) {
          AdminSectionHeader(
            Icons.Rounded.EmojiEvents,
            "الترتيب ومكافآته",
            "تحكم كامل براحتك، من غير ما تحتاج مبرمج",
          )
          Spacer(Modifier.height(16.dp))
          Row(
            Modifier.fillMaxWidth()
              .clip(RoundedCornerShape(16.dp))
              .background(
                if (enabled) {
                  MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                } else {
                  MaterialTheme.colorScheme.error.copy(alpha = 0.08f)
                })
              .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(Modifier.weight(1f)) {
              Text(
                "مكافآت الترتيب",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.sp,
              )
              Text(
                if (enabled) {
                  "شغالة: خانات اليوم والأسبوع والشهر والمكافآت ظاهرة للناس"
                } else {
                  "متعطلة: خانات اليوم والأسبوع والشهر والمكافآت مخفية من عند الناس"
                },
                fontSize = 12.5.sp,
                lineHeight = 19.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Spacer(Modifier.width(10.dp))
            Switch(
              checked = enabled,
              onCheckedChange = {
                enabled = it
                dirty = true
              },
            )
          }
          Spacer(Modifier.height(14.dp))
          OutlinedTextField(
            value = totalPercentText,
            onValueChange = {
              totalPercentText = it.replace(',', '.')
                .filter { c -> c.isDigit() || c == '.' }
                .take(12)
              dirty = true
            },
            label = { Text("النسبة الإجمالية (% من جواهر الفترة)") },
            supportingText = {
              Text("نفس النسبة لليوم والأسبوع والشهر، والافتراضي 0.10%")
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(13.dp),
          )
          Spacer(Modifier.height(8.dp))
          Text(
            "النسبة الحالية: النهاردة ${percentText(draftConfig.totalPercent)}% • " +
              "الأسبوع ${percentText(draftConfig.totalPercent)}% • " +
              "الشهر ${percentText(draftConfig.totalPercent)}%",
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.primary,
          )
          Spacer(Modifier.height(14.dp))
          OutlinedTextField(
            value = dailyResetHourText,
            onValueChange = {
              dailyResetHourText = it.filter { c -> c.isDigit() }.take(2)
              dirty = true
            },
            label = { Text("ساعة تجديد الترتيب اليومي بتوقيت مصر") },
            supportingText = {
              Text("من 0 ل23؛ 0 يعني 12 بالليل، و11 صباحًا، و23 يعني 11 بالليل")
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(13.dp),
          )
          Spacer(Modifier.height(16.dp))
          Text(
            "عدد الفائزين",
            fontWeight = FontWeight.ExtraBold,
            fontSize = 15.sp,
          )
          Spacer(Modifier.height(8.dp))
          Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedTextField(
              value = winnerCountText,
              onValueChange = {
                winnerCountText = it.filter { c -> c.isDigit() }.take(6)
                dirty = true
              },
              label = { Text("أي رقم براحتك") },
              supportingText = {
                Text("من 1 ل${fmt(LeaderboardRewardConfig.MAX_WINNER_COUNT)} فائز")
              },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(13.dp),
            )
            Button(
              onClick = { applyWinnerCount() },
              modifier = Modifier.height(56.dp),
              shape = RoundedCornerShape(13.dp),
            ) {
              Text("طبّق العدد", fontWeight = FontWeight.Bold)
            }
          }
          Spacer(Modifier.height(8.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf(1, 3, 5, 10, 25, 50, 100).forEach { count ->
              FilterChip(
                selected = winnerCount == count,
                onClick = { resizeShares(count) },
                label = { Text(fmt(count)) },
              )
            }
          }
          Spacer(Modifier.height(14.dp))
          Text(
            "نسب المراكز",
            fontWeight = FontWeight.ExtraBold,
            fontSize = 15.sp,
          )
          Spacer(Modifier.height(4.dp))
          Text(
            "عدّل نسبة أي مركز براحتك، ولازم مجموع النسب يكون 100%.",
            fontSize = 12.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(Modifier.height(10.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = {
                setShares(LeaderboardRewardConfig.defaultShares(winnerCount))
              },
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(13.dp),
            ) { Text("توزيع افتراضي", fontSize = 12.5.sp) }
            OutlinedButton(
              onClick = {
                val each = 100.0 / winnerCount
                val equal = MutableList(winnerCount) { each }
                equal[winnerCount - 1] += 100.0 - equal.sum()
                setShares(equal)
              },
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(13.dp),
            ) { Text("توزيع بالتساوي", fontSize = 12.5.sp) }
            OutlinedButton(
              onClick = {
                val values = shares.map { it.toDoubleOrNull() ?: 0.0 }
                  .toMutableList()
                val sum = values.sum()
                if (sum > 0.0) {
                  for (i in values.indices) values[i] = values[i] * 100.0 / sum
                  values[values.lastIndex] += 100.0 - values.sum()
                  setShares(values)
                } else {
                  state.showToast("اكتب نسبة واحدة على الأقل أكبر من صفر")
                }
              },
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(13.dp),
            ) { Text("ظبّط المجموع 100%", fontSize = 12.5.sp) }
          }
          Spacer(Modifier.height(10.dp))
          Text(
            "مجموع نسب المراكز: ${percentText(sharesSum)}% — لازم يكون 100%",
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (draftValid) {
              MaterialTheme.colorScheme.primary
            } else {
              MaterialTheme.colorScheme.error
            },
          )
        }
      }
    }

    itemsIndexed(shares, key = { index, _ -> "share-$index" }) { index, share ->
      AdminPanel {
        Row(
          Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Box(
            Modifier.size(42.dp)
              .clip(RoundedCornerShape(13.dp))
              .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              fmt(index + 1),
              fontWeight = FontWeight.ExtraBold,
              color = MaterialTheme.colorScheme.primary,
              maxLines = 1,
            )
          }
          OutlinedTextField(
            value = share,
            onValueChange = {
              shares[index] = it.replace(',', '.')
                .filter { c -> c.isDigit() || c == '.' }
                .take(14)
              dirty = true
            },
            label = { Text("نسبة المركز ${fmt(index + 1)} (% من الصندوق)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(13.dp),
          )
        }
      }
    }

    item {
      Button(
        onClick = {
          if (!draftValid) {
            state.showToast(
              "راجع التحكمات: ساعة التجديد من 0 ل23، والنسبة الإجمالية من 0 ل100، وعدد الفائزين صحيح، ومجموع نسب المراكز 100%")
          } else {
            confirmSave = true
          }
        },
        enabled = !saving,
        modifier = Modifier.fillMaxWidth().height(56.dp),
        shape = RoundedCornerShape(15.dp),
      ) {
        Text(
          if (saving) "بيتحفظ…" else "احفظ تحكمات الترتيب",
          fontWeight = FontWeight.ExtraBold,
          fontSize = 16.sp,
        )
      }
      if (dirty) {
        Spacer(Modifier.height(6.dp))
        Text(
          "فيه تعديلات لسه ما اتحفظتش، والتفاصيل اللي تحت محسوبة عليها للمعاينة.",
          fontSize = 12.5.sp,
          color = MaterialTheme.colorScheme.error,
          fontWeight = FontWeight.Bold,
        )
      }
    }

    item {
      AdminPanel {
        Column(Modifier.padding(16.dp)) {
          AdminSectionHeader(
            Icons.Rounded.EmojiEvents,
            "تفاصيل المكافآت دلوقتي",
            if (enabled) {
              "النسبة والناس جمعت كام والصندوق وكل فائز هياخد كام"
            } else {
              "المكافآت متعطلة، فالصندوق والمكافآت صفر عند الناس"
            },
          )
          Spacer(Modifier.height(14.dp))
          periods.forEachIndexed { index, period ->
            if (index > 0) Spacer(Modifier.height(10.dp))
            Box(
              Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                .border(
                  1.dp,
                  MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                  RoundedCornerShape(16.dp),
                )
                .padding(14.dp),
            ) {
              Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Text(
                    period.label,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp,
                    modifier = Modifier.weight(1f),
                  )
                  AdminPill(
                    "${percentText(draftConfig.totalPercent)}%",
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.13f),
                    MaterialTheme.colorScheme.primary,
                  )
                }
                Spacer(Modifier.height(8.dp))
                Text("الناس جمعت: ${fmt(period.collected)} جوهرة")
                Text(
                  "الصندوق: ${fmt(period.pool)} جوهرة " +
                    "(${egpText(period.pool, state.gemsPerEgp)})")
                Text(
                  "إجمالي المكافآت: ${fmt(period.rewards.sum())} جوهرة " +
                    "(${egpText(period.rewards.sum(), state.gemsPerEgp)})",
                  fontWeight = FontWeight.ExtraBold,
                  color = MaterialTheme.colorScheme.primary,
                )
                Text(
                  "عدد الفائزين: ${fmt(draftConfig.winnerCount)}",
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      }
    }

    periods.forEach { period ->
      item(key = "period-${period.key}") {
        AdminPanel {
          Column(Modifier.padding(16.dp)) {
            Text(
              "فائزو ${period.label} هياخدوا كام",
              fontWeight = FontWeight.ExtraBold,
              fontSize = 17.sp,
            )
            Spacer(Modifier.height(4.dp))
            Text(
              "النسبة ${percentText(draftConfig.totalPercent)}% • " +
                "الناس جمعت ${fmt(period.collected)} • " +
                "الصندوق ${fmt(period.pool)} • " +
                "الإجمالي ${fmt(period.rewards.sum())} جوهرة",
              fontSize = 12.5.sp,
              lineHeight = 19.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
      itemsIndexed(
        period.rewards,
        key = { index, _ -> "winner-${period.key}-$index" },
      ) { index, reward ->
        val row = state.leaderboardByPeriod[period.key]?.getOrNull(index)
        val name = row?.strOf("display_name", "name")
          ?.ifBlank { row.strOf("username", "user").substringBefore("@") }
          ?: "مركز فاضي لسه"
        AdminPanel {
          Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Box(
              Modifier.size(42.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(Color(0xFFC9A227).copy(alpha = 0.16f)),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                fmt(index + 1),
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
              )
            }
            Column(Modifier.weight(1f)) {
              Text(
                name,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                "نسبته ${percentText(draftConfig.shares.getOrElse(index) { 0.0 })}% من الصندوق",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Column(horizontalAlignment = Alignment.End) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                GemIcon(Modifier.size(17.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                  fmt(reward),
                  fontWeight = FontWeight.ExtraBold,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              Text(
                egpText(reward, state.gemsPerEgp),
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }
  }

  if (confirmSave) {
    AdminConfirm(
      text = if (enabled) {
        "متأكد إنك عايز تحفظ مكافآت الترتيب؟ النسبة " +
          "${percentText(draftConfig.totalPercent)}% وأول " +
          "${fmt(draftConfig.winnerCount)} هياخدوا مكافأة."
      } else {
        "متأكد إنك عايز تعطّل مكافآت الترتيب؟ خانات اليوم والأسبوع " +
          "والشهر والمكافآت هتختفي من عند المستخدمين."
      },
      confirmLabel = "نعم، احفظ",
      destructive = !enabled,
      onDismiss = { confirmSave = false },
      onConfirm = {
        confirmSave = false
        saving = true
        scope.launch {
          try {
            val payload = JSONObject()
              .put("leaderboard_rewards_enabled", draftConfig.enabled)
              .put(
                "leaderboard_reward_total_percent",
                draftConfig.totalPercent,
              )
              .put(
                "leaderboard_reward_winner_count",
                draftConfig.winnerCount,
              )
              .put(
                "leaderboard_daily_reset_hour_cairo",
                draftDailyResetHour ?: 0,
              )
              .put(
                "leaderboard_reward_shares",
                JSONArray().also { arr ->
                  draftConfig.shares.forEach { arr.put(it) }
                },
              )
            state.applyAdminSettings(Api.adminSaveSettings(payload))
            state.saveLeaderboardRewardConfig(draftConfig)
            state.saveDailyTasksConfig(
              state.dailyTasksConfig.copy(
                leaderboardDailyResetHourCairo = draftDailyResetHour ?: 0,
              )
            )
            dirty = false
            state.refreshAdminSettings(force = true)
            state.refreshConfig()
            listOf("daily", "weekly", "monthly").forEach {
              state.refreshLeaderboard(it)
            }
            state.showToast(
              if (draftConfig.enabled) {
                "اتحفظت تحكمات الترتيب ✓"
              } else {
                "اتعطلت مكافآت الترتيب واختفت من عند الناس ✓"
              })
          } catch (e: Exception) {
            state.showToast(e.message ?: "معرفناش نحفظ تحكمات الترتيب")
          } finally {
            saving = false
          }
        }
      },
    )
  }
}
