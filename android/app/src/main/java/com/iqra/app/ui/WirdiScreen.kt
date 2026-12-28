package com.iqra.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.iqra.app.AppState
import com.iqra.app.Reminder
import com.iqra.app.Screen
import com.iqra.app.data.PrayerTimes
import com.iqra.app.data.WirdiConfig
import com.iqra.app.data.WirdiItem
import com.iqra.app.data.fmt
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

private fun prayerTimeText(ms: Long): String {
  val f = SimpleDateFormat("h:mm a", Locale("ar", "EG"))
  f.timeZone = TimeZone.getTimeZone("Africa/Cairo")
  return f.format(java.util.Date(ms))
}

/** «وردي اليومي»: خاص بصاحبه بس، يعلم صح، بلا جواهر. */
@Composable
fun WirdiScreen(state: AppState) {
  val context = LocalContext.current
  val username = state.me?.username?.takeIf { it.isNotBlank() }
    ?: state.store.username?.takeIf { it.isNotBlank() } ?: ""
  var cityName by remember {
    mutableStateOf(
      state.store.cachedJson("wirdi_location")
        ?.optString("city")?.ifBlank { "القاهرة" } ?: "القاهرة"
    )
  }
  var lat by remember {
    mutableDoubleStateOf(
      state.store.cachedJson("wirdi_location")?.optDouble("lat", 30.0444)
        ?: 30.0444
    )
  }
  var lng by remember {
    mutableDoubleStateOf(
      state.store.cachedJson("wirdi_location")?.optDouble("lng", 31.2357)
        ?: 31.2357
    )
  }
  var cityMenu by remember { mutableStateOf(false) }
  var locationNote by remember { mutableStateOf("") }
  fun saveLocation(name: String, la: Double, ln: Double) {
    cityName = name; lat = la; lng = ln
    state.store.putCachedJson(
      "wirdi_location",
      JSONObject().put("city", name).put("lat", la).put("lng", ln),
    )
    Reminder.schedulePrayer(context)
  }
  val locationLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission()
  ) { granted ->
    if (!granted) {
      locationNote = "تمام، اختار مدينتك بنفسك من تحت"
      return@rememberLauncherForActivityResult
    }
    val lm = context.getSystemService(Context.LOCATION_SERVICE)
      as? LocationManager
    val loc = listOf(
      LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER,
      LocationManager.PASSIVE_PROVIDER,
    ).firstNotNullOfOrNull { provider ->
      runCatching { lm?.getLastKnownLocation(provider) }.getOrNull()
    }
    if (loc != null) {
      saveLocation("موقعي الحالي", loc.latitude, loc.longitude)
      locationNote = "اتحدد موقعك واتحفظ على جهازك بس"
    } else {
      locationNote = "معرفناش نجيب الموقع دلوقتي، اختار مدينتك بنفسك"
    }
  }
  var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
  LaunchedEffect(Unit) {
    while (true) {
      kotlinx.coroutines.delay(20_000)
      now = System.currentTimeMillis()
    }
  }
  val day = remember(lat, lng, now / 60_000) { PrayerTimes.forDay(lat, lng, now) }
  val period = remember(lat, lng, state.wirdiConfig.renewAfterIsha, now / 60_000) {
    PrayerTimes.periodKey(lat, lng, now, state.wirdiConfig.renewAfterIsha)
  }
  var checked by remember(username, period) {
    val saved = if (username.isBlank()) null else
      state.store.cachedJson("wirdi_state_$username")
    val arr = if (saved?.optString("period") == period)
      saved.optJSONArray("checked") else null
    mutableStateOf(
      if (arr == null) emptySet()
      else List(arr.length()) { arr.optString(it) }.toSet()
    )
  }
  fun toggle(id: String) {
    if (username.isBlank()) return
    val w = PrayerTimes.window(id, lat, lng, period)
    if (w != null && (now < w.first || now >= w.second)) return
    checked = if (id in checked) checked - id else checked + id
    state.store.putCachedJson(
      "wirdi_state_$username",
      JSONObject().put("period", period)
        .put("checked", JSONArray(checked.toList())),
    )
  }
  val items = state.wirdiConfig.items.filter { it.enabled }
  val done = items.count { it.id in checked }
  LazyColumn(
    Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { state.screen = Screen.READING }) {
          Icon(Icons.Rounded.ArrowForward, contentDescription = "رجوع")
        }
        Icon(
          Icons.Rounded.NightsStay, contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(30.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
          Text("وردي اليومي", fontWeight = FontWeight.ExtraBold, fontSize = 21.sp)
          Text(
            "خاص بيك بس، علّم صح على اللي عملته",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Text(
          "${fmt(done)} من ${fmt(items.size)}",
          fontWeight = FontWeight.ExtraBold,
          color = MaterialTheme.colorScheme.primary,
        )
      }
    }
    if (!state.wirdiConfig.enabled) {
      item {
        GlassCard(Modifier.fillMaxWidth()) {
          Text(
            "وردي اليومي متوقف دلوقتي",
            Modifier.padding(16.dp), fontWeight = FontWeight.Bold,
          )
        }
      }
    } else {
      item {
        GlassCard(Modifier.fillMaxWidth()) {
          Column(Modifier.padding(16.dp)) {
            Text(
              "مواقيت الصلاة في $cityName",
              fontWeight = FontWeight.Bold, fontSize = 16.sp,
            )
            Spacer(Modifier.height(8.dp))
            day.list().chunked(3).forEach { row ->
              Row(Modifier.fillMaxWidth()) {
                row.forEach { (name, ms) ->
                  Column(
                    Modifier.weight(1f).padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                  ) {
                    Text(name, fontSize = 12.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(prayerTimeText(ms), fontWeight = FontWeight.Bold,
                      fontSize = 14.sp)
                  }
                }
              }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              Box(Modifier.weight(1f)) {
                OutlinedButton(
                  onClick = { cityMenu = true },
                  modifier = Modifier.fillMaxWidth().height(48.dp),
                  shape = RoundedCornerShape(14.dp),
                ) { Text("اختار مدينتك", fontWeight = FontWeight.Bold) }
                DropdownMenu(
                  expanded = cityMenu,
                  onDismissRequest = { cityMenu = false },
                  modifier = Modifier.heightIn(max = 320.dp),
                ) {
                  PrayerTimes.CITIES.forEach { city ->
                    DropdownMenuItem(
                      text = { Text(city.name) },
                      onClick = {
                        saveLocation(city.name, city.lat, city.lng)
                        cityMenu = false
                        locationNote = ""
                      },
                    )
                  }
                }
              }
              Button(
                onClick = {
                  val granted = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.ACCESS_COARSE_LOCATION,
                  ) == PackageManager.PERMISSION_GRANTED
                  if (granted) {
                    locationLauncher.launch(
                      Manifest.permission.ACCESS_COARSE_LOCATION)
                  } else {
                    locationLauncher.launch(
                      Manifest.permission.ACCESS_COARSE_LOCATION)
                  }
                },
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(14.dp),
              ) { Text("موقعي تلقائيًا", fontWeight = FontWeight.Bold) }
            }
            if (locationNote.isNotBlank()) {
              Text(locationNote, fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp))
            }
            Text(
              "الموقع اختياري مش إجبار، وبيتحفظ على جهازك بس",
              fontSize = 12.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(top = 6.dp),
            )
          }
        }
      }
      items(items, key = { it.id }) { item ->
        val isDone = item.id in checked
        val win = PrayerTimes.window(item.id, lat, lng, period)
        val inWindow = win == null || (now >= win.first && now < win.second)
        val passed = win != null && now >= win.second && !isDone
        Row(
          Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(
              when {
                isDone -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                passed -> Color(0xFF3A3A3A)
                !inWindow -> MaterialTheme.colorScheme.surface.copy(alpha = 0.45f)
                else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
              }
            )
            .border(
              1.dp,
              if (isDone) MaterialTheme.colorScheme.primary
              else MaterialTheme.colorScheme.surfaceVariant,
              RoundedCornerShape(16.dp),
            )
            .clickable(enabled = inWindow) { toggle(item.id) }
            .padding(horizontal = 14.dp, vertical = 13.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Box(
            Modifier.size(30.dp).clip(CircleShape)
              .background(
                if (isDone) MaterialTheme.colorScheme.primary
                else Color.Transparent
              )
              .border(
                2.dp, MaterialTheme.colorScheme.primary, CircleShape),
            contentAlignment = Alignment.Center,
          ) {
            if (isDone) {
              Icon(Icons.Rounded.CheckCircle, contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(22.dp))
            }
          }
          Spacer(Modifier.width(12.dp))
          Column(Modifier.weight(1f)) {
            Text(
              item.title,
              fontWeight = FontWeight.Bold, fontSize = 16.sp,
              color = if (passed) Color(0xFF9E9E9E)
                else MaterialTheme.colorScheme.onSurface,
            )
            if (win != null) {
              Text(
                when {
                  passed -> "فات وقته"
                  !inWindow -> "يبدأ ${prayerTimeText(win.first)}"
                  else -> "لحد ${prayerTimeText(win.second)}"
                },
                fontSize = 12.sp,
                color = if (passed) Color(0xFF9E9E9E)
                  else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          if (isDone) {
            Text("تم ✓", fontWeight = FontWeight.ExtraBold,
              color = MaterialTheme.colorScheme.primary)
          }
        }
      }
      item {
        Text(
          if (state.wirdiConfig.renewAfterIsha)
            "الورد بيتجدد بعد العشاء لليوم اللي بعده"
          else "الورد بيتجدد كل يوم",
          fontSize = 12.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

/** خانة «وردي اليومي» في الأدمن: تحكم ديناميكي كامل بالعربي. */
@Composable
fun AdminWirdi(state: AppState) {
  var draft by remember(state.wirdiConfig) {
    mutableStateOf(state.wirdiConfig)
  }
  var newTitle by remember { mutableStateOf("") }
  Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
      .padding(bottom = 24.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    AdminSectionHeader(
      Icons.Rounded.NightsStay, "وردي اليومي",
      "شغّل أو وقّف الورد، وضيف واحذف وعدّل بنوده، وتحكم في إشعار الصلاة والتجديد بعد العشاء.",
    )
    GlassCard(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text("وردي اليومي كله", fontWeight = FontWeight.Bold)
            Text(if (draft.enabled) "شغال عند الناس" else "متوقف عند الناس",
              fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Switch(checked = draft.enabled,
            onCheckedChange = { draft = draft.copy(enabled = it) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text("إشعار الصلاة", fontWeight = FontWeight.Bold)
            Text("إشعار عند كل صلاة بمواقيت مدينة المستخدم",
              fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Switch(checked = draft.notificationsEnabled,
            onCheckedChange = { draft = draft.copy(notificationsEnabled = it) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text("التجديد بعد العشاء", fontWeight = FontWeight.Bold)
            Text("الورد يتصفر بعد العشاء لليوم اللي بعده",
              fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Switch(checked = draft.renewAfterIsha,
            onCheckedChange = { draft = draft.copy(renewAfterIsha = it) })
        }
      }
    }
    draft.items.forEachIndexed { index, item ->
      GlassCard(Modifier.fillMaxWidth()) {
        Row(
          Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedTextField(
            value = item.title,
            onValueChange = { value ->
              draft = draft.copy(items = draft.items.mapIndexed { i, d ->
                if (i == index) d.copy(title = value) else d
              })
            },
            modifier = Modifier.weight(1f),
            singleLine = true,
            label = { Text("اسم البند") },
          )
          Switch(
            checked = item.enabled,
            onCheckedChange = { value ->
              draft = draft.copy(items = draft.items.mapIndexed { i, d ->
                if (i == index) d.copy(enabled = value) else d
              })
            },
          )
          IconButton(onClick = {
            draft = draft.copy(
              items = draft.items.filterIndexed { i, _ -> i != index })
          }) {
            Icon(Icons.Rounded.Delete, contentDescription = "احذف البند",
              tint = MaterialTheme.colorScheme.error)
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
        label = { Text("بند جديد") },
      )
      Button(
        onClick = {
          if (newTitle.isBlank()) return@Button
          draft = draft.copy(items = draft.items + WirdiItem(
            id = "wirdi_${System.currentTimeMillis()}",
            title = newTitle.trim(),
            sortOrder = draft.items.size,
          ))
          newTitle = ""
        },
        modifier = Modifier.height(56.dp),
        shape = RoundedCornerShape(14.dp),
      ) { Text("ضيف", fontWeight = FontWeight.Bold) }
    }
    Button(
      onClick = {
        state.saveWirdiConfig(draft)
        state.showToast("اتحفظ وردي اليومي ✓")
      },
      modifier = Modifier.fillMaxWidth().height(56.dp),
      shape = RoundedCornerShape(15.dp),
    ) { Text("احفظ وردي اليومي", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
  }
}
