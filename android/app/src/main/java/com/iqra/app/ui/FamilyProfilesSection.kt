package com.iqra.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqra.app.AppState
import com.iqra.app.data.fmt
import kotlinx.coroutines.launch

/**
 * قسم «تبديل الحساب» في الإعدادات (1.0.74): حسابات عائلية
 * بنفس الجيميل. ما يظهرش أصلًا إلا لو الخادم قال الصلاحية
 * مفعّلة أو فيه حسابات إضافية موجودة، فالمستخدم العادي ما
 * يشوفوش. الضغط على أي حساب يبدّل له فورًا من غير تسجيل خروج
 * جوجل، وزرار إضافة شخص بالاسم لحد الحد اللي الأدمن حاطه.
 */
@Composable
fun FamilyAccountSection(state: AppState) {
  LaunchedEffect(Unit) { state.loadFamilyProfiles() }
  val family = state.familyProfiles ?: return
  if (!family.visible) return
  val scope = rememberCoroutineScope()
  var error by remember { mutableStateOf("") }
  var adding by remember { mutableStateOf(false) }
  var newName by remember { mutableStateOf("") }

  GlassCard(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          Icons.Rounded.People,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
          Text("تبديل الحساب", fontWeight = FontWeight.ExtraBold)
          Text(
            "حسابات عيلتك على نفس الجيميل، دوس على أي حساب " +
              "تبدّل له على طول من غير تسجيل خروج",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (family.limit > 1) {
          Box(
            Modifier.clip(CircleShape)
              .background(Color(0xFFC9A227).copy(alpha = 0.18f))
              .border(1.dp, Color(0xFFC9A227).copy(alpha = 0.55f),
                CircleShape)
              .padding(horizontal = 9.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              "${fmt(family.profiles.size)} من ${fmt(family.limit)}",
              fontSize = 12.sp, fontWeight = FontWeight.ExtraBold,
              color = Color(0xFF8A6D1F),
            )
          }
        }
      }
      Spacer(Modifier.height(12.dp))
      family.profiles.forEach { profile ->
        val isCurrent = profile.current ||
          profile.username == state.me?.username
        Row(
          Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
              if (isCurrent) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
              } else {
                MaterialTheme.colorScheme.surfaceVariant
                  .copy(alpha = 0.45f)
              }
            )
            .border(
              1.dp,
              if (isCurrent) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
              } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
              },
              RoundedCornerShape(16.dp),
            )
            .clickable(enabled = !isCurrent && !state.familyBusy) {
              error = ""
              scope.launch {
                error = state.switchFamilyProfile(profile.username)
                  .orEmpty()
              }
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          FramedAvatar(
            profile.shownName, profile.avatarUrl, 0, 44)
          Spacer(Modifier.width(12.dp))
          Column(Modifier.weight(1f)) {
            Text(
              profile.shownName,
              fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp,
              maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
              when {
                isCurrent -> "الحساب الحالي"
                profile.isMain -> "الحساب الأساسي"
                profile.email.isNotBlank() -> profile.email
                else -> "دوس عشان تبدّل له"
              },
              fontSize = 12.5.sp,
              color = if (isCurrent) {
                MaterialTheme.colorScheme.primary
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              },
              maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
          }
          if (isCurrent) {
            Icon(
              Icons.Rounded.CheckCircle,
              contentDescription = "الحساب الحالي",
              tint = Color(0xFF15803D),
              modifier = Modifier.size(24.dp),
            )
          } else {
            Text(
              "‹", fontSize = 24.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        Spacer(Modifier.height(9.dp))
      }
      if (state.familyBusy) {
        Text(
          "استنى لحظة…",
          fontSize = 13.sp, fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(9.dp))
      }
      if (error.isNotBlank()) {
        Text(
          error,
          fontSize = 13.sp, fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.height(9.dp))
      }
      when {
        family.canAdd && !adding -> {
          OutlinedButton(
            onClick = { adding = true; error = "" },
            enabled = !state.familyBusy,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(14.dp),
          ) {
            Icon(
              Icons.Rounded.PersonAdd, contentDescription = null,
              modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text("إضافة شخص", fontWeight = FontWeight.Bold)
          }
        }
        family.canAdd && adding -> {
          OutlinedTextField(
            value = newName,
            onValueChange = { if (it.length <= 40) newName = it },
            label = { Text("اسم الشخص") },
            placeholder = { Text("مثال: اسم ابنك أو بنتك") },
            supportingText = {
              Text("هيبقى له حسابه وجواهره وموضعه وترتيبه لوحده")
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
          )
          Spacer(Modifier.height(9.dp))
          Row {
            Button(
              onClick = {
                error = ""
                scope.launch {
                  val err = state.addFamilyProfile(newName)
                  if (err == null) {
                    newName = ""
                    adding = false
                  } else {
                    error = err
                  }
                }
              },
              enabled = !state.familyBusy &&
                newName.trim().length >= 2,
              modifier = Modifier.weight(1f).height(50.dp),
              shape = RoundedCornerShape(14.dp),
            ) {
              Text(
                if (state.familyBusy) "بيضيف…" else "ضيفه",
                fontWeight = FontWeight.Bold,
              )
            }
            Spacer(Modifier.width(10.dp))
            OutlinedButton(
              onClick = { adding = false; newName = ""; error = "" },
              enabled = !state.familyBusy,
              modifier = Modifier.weight(1f).height(50.dp),
              shape = RoundedCornerShape(14.dp),
            ) { Text("إلغاء", fontWeight = FontWeight.Bold) }
          }
        }
        family.enabled && family.limit > 1 -> {
          Text(
            "وصلت لآخر عدد حسابات مسموح بيه " +
              "(${fmt(family.limit)} حسابات)",
            fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        !family.enabled -> {
          Text(
            "تقدر تبدّل بين الحسابات الموجودة، وإضافة شخص جديد " +
              "مش متاحة دلوقتي",
            fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
  Spacer(Modifier.height(12.dp))
}
