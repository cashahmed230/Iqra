package com.iqra.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqra.app.AppState
import com.iqra.app.R
import com.iqra.app.data.fmt

private data class RechargePrice(val egp: Long, val gems: Long)

private val rechargePrices = listOf(
  RechargePrice(5, 15_000),
  RechargePrice(50, 200_000),
  RechargePrice(100, 400_000),
  RechargePrice(200, 800_000),
)

/**
 * شحن الجواهر بالتواصل مع الدعم فقط: لا دفع داخل التطبيق،
 * ولا شحن تلقائي، ورقم الواتساب نفسه ما يظهرش للمستخدم.
 * أحمد يشحن يدويًا من الأدمن رصيدًا فقط بلا خبرة أو ليفل أو ترتيب.
 */
@Composable
fun RechargeTab(state: AppState) {
  val context = LocalContext.current
  Column(Modifier.verticalScroll(rememberScrollState())) {
    Box(
      Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
        .background(
          Brush.linearGradient(
            listOf(Color(0xFF0B7A67), Color(0xFF06222B)),
          ),
        )
        .border(1.5.dp, Color(0xFFF3D27A), RoundedCornerShape(26.dp))
        .padding(20.dp),
    ) {
      Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            "شحن",
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 28.sp,
          )
          Spacer(Modifier.width(8.dp))
          GemIcon(Modifier.size(34.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(
          "اختار الباقة اللي تناسبك، وبعدين كلّم الدعم على واتساب عشان يشحن لك.",
          color = Color.White.copy(alpha = 0.92f),
          fontSize = 15.sp,
          lineHeight = 23.sp,
        )
      }
    }

    Spacer(Modifier.height(16.dp))
    SectionTitle("أسعار الشحن")
    Spacer(Modifier.height(8.dp))
    rechargePrices.forEach { price ->
      GlassCard(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Row(
          Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            GemIcon(Modifier.size(28.dp))
            Spacer(Modifier.width(6.dp))
            Text(
              fmt(price.gems),
              fontWeight = FontWeight.ExtraBold,
              fontSize = 21.sp,
              maxLines = 1,
              softWrap = false,
            )
          }
          Text(
            "=",
            fontWeight = FontWeight.ExtraBold,
            fontSize = 22.sp,
            color = MaterialTheme.colorScheme.primary,
          )
          Text(
            "${fmt(price.egp)} جنيه",
            fontWeight = FontWeight.ExtraBold,
            fontSize = 20.sp,
          )
        }
      }
    }

    Spacer(Modifier.height(18.dp))
    Box(
      Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
        .background(Color(0xFF25D366))
        .clickable {
          val message = Uri.encode("السلام عليكم، عايز أشحن جواهر في تطبيق إقرأ")
          runCatching {
            context.startActivity(
              Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://wa.me/${state.supportWhatsappIntl}?text=$message"),
              ),
            )
          }
        }
        .padding(horizontal = 18.dp, vertical = 16.dp),
      contentAlignment = Alignment.Center,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
          Modifier.size(52.dp).clip(CircleShape).background(Color.White),
          contentAlignment = Alignment.Center,
        ) {
          Image(
            painter = painterResource(R.drawable.whatsapp),
            contentDescription = "واتساب",
            modifier = Modifier.size(38.dp),
          )
        }
        Spacer(Modifier.width(12.dp))
        Column {
          Text(
            "كلّم الدعم على واتساب",
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 19.sp,
          )
          Text(
            "دوس هنا وهيحوّلك على طول",
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
          )
        }
      }
    }
    Spacer(Modifier.height(12.dp))
    Text(
      "الشحن بيتم يدويًا بعد التواصل مع الدعم.",
      modifier = Modifier.fillMaxWidth(),
      textAlign = TextAlign.Center,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      fontSize = 13.sp,
      lineHeight = 21.sp,
    )
    Spacer(Modifier.height(10.dp))
  }
}
