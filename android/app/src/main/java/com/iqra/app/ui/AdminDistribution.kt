package com.iqra.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqra.app.AppState
import com.iqra.app.data.Api
import com.iqra.app.data.ApiException
import com.iqra.app.data.fmt
import com.iqra.app.data.longOf
import com.iqra.app.data.strOf
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

private data class Audience(val id:String,val label:String,val explain:String)
private val AUDIENCES=listOf(
 Audience("all_registered","كل المسجلين","كل حساب مسجل، ما عدا المحظورين"),
 Audience("active_24h","النشطين آخر 24 ساعة","النشط يعني فتح البرنامج أو قرأ في آخر 24 ساعة بساعة الخادم"),
 Audience("leaderboard_daily","اللي في ترتيب اليوم","اللي جمعوا جواهر قراءة في فترة ترتيب اليوم الحالية"),
 Audience("leaderboard_weekly","اللي في ترتيب الأسبوع","اللي جمعوا جواهر قراءة من الجمعة لحد دلوقتي"),
 Audience("leaderboard_monthly","اللي في ترتيب الشهر","اللي جمعوا جواهر قراءة من أول الشهر لحد دلوقتي"),
)

/** توزيع جماعي بلقطة جمهور من الخادم؛ لا تنفيذ من قائمة محلية. */
@Composable
fun AdminGemDistribution(state:AppState){
 val scope=rememberCoroutineScope()
 var audience by remember{mutableStateOf(AUDIENCES[0])}
 var amountText by remember{mutableStateOf("")}
 var note by remember{mutableStateOf("")}
 var includeAdmins by remember{mutableStateOf(true)}
 var includeModerators by remember{mutableStateOf(true)}
 var preview by remember{mutableStateOf<JSONObject?>(null)}
 var previewSignature by remember{mutableStateOf("")}
 var busy by remember{mutableStateOf(false)}
 var message by remember{mutableStateOf("")}
 var confirm by remember{mutableStateOf(false)}
 val amount=amountText.toLongOrNull()?:0L
 val signature="${audience.id}|$amount|$includeAdmins|$includeModerators|${note.trim()}"
 val previewValid=preview!=null&&previewSignature==signature
 val recipientCount=preview?.longOf("recipient_count","count","recipients")?:0L
 val total=preview?.longOf("total_gems","total")?:0L
 val previewToken=preview?.strOf("preview_token","token","snapshot_id").orEmpty()
 // لقطة تنفيذ معلقة من محاولة سابقة (التطبيق اتقتل أو الرد قطع
 // بعد التنفيذ): ترجع بنفس التوكن والمفتاح فلا توزيع مرتين.
 LaunchedEffect(Unit){
  val user=state.me?.username.orEmpty()
  val saved=if(user.isBlank())null else
   state.store.accountJson("pending_gem_distribution",user)
  if(saved!=null&&preview==null){
   audience=AUDIENCES.firstOrNull{it.id==saved.optString("audience")}?:AUDIENCES[0]
   amountText=saved.optLong("amount_gems").takeIf{it>0}?.toString().orEmpty()
   note=saved.optString("note")
   includeAdmins=saved.optBoolean("include_admins",true)
   includeModerators=saved.optBoolean("include_moderators",true)
   preview=JSONObject()
    .put("recipient_count",saved.optLong("recipient_count"))
    .put("total_gems",saved.optLong("total_gems"))
    .put("preview_token",saved.optString("preview_token"))
   previewSignature=saved.optString("signature")
   if(previewSignature.isNotBlank())
    message="فيه توزيع معلق من محاولة سابقة. أكد بنفس اللقطة، والخادم هيرجع النتيجة الأولى لو كان اتنفذ."
  }
 }
 fun body()=JSONObject().put("audience",audience.id).put("amount_gems",amount)
  .put("include_admins",includeAdmins).put("include_moderators",includeModerators)
  .put("exclude_banned",true).put("notification_text",note.trim().take(300))
 AdminPanel{Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
  AdminSectionHeader(Icons.Rounded.Diamond,"توزيع جواهر جماعي","اختار مين هياخد وكام لكل واحد، وشوف العدد والإجمالي قبل التأكيد. الجواهر رصيد بس، ما تزودش ترتيب ولا ليفل ولا خبرة.")
  AUDIENCES.forEach{a->
   Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if(audience==a)MaterialTheme.colorScheme.primary.copy(alpha=.12f)else MaterialTheme.colorScheme.surfaceVariant.copy(alpha=.45f)).padding(12.dp),verticalAlignment=Alignment.CenterVertically){
    RadioButton(audience==a,{audience=a;preview=null})
    Column(Modifier.weight(1f)){Text(a.label,fontWeight=FontWeight.Bold);Text(a.explain,fontSize=12.5.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)}
   }
  }
  OutlinedTextField(amountText,{amountText=it.filter{c->c.isDigit()}.take(13);preview=null},
   label={Text("كل واحد هياخد كام جوهرة؟")},singleLine=true,
   keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(13.dp))
  OutlinedTextField(note,{note=it.take(300);preview=null},
   label={Text("كلمة توصلهم في الإشعار (اختياري)")},
   supportingText={Text("لو سيبتها فاضية هيوصلهم: وصلتك جواهر هدية من إدارة إقرأ")},
   modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(13.dp))
  Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("الأدمن يدخل في التوزيع",fontWeight=FontWeight.Bold);Text("اقفلها لو مش عايز حسابك ياخد",fontSize=12.5.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)};Switch(includeAdmins,{includeAdmins=it;preview=null})}
  Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("المشرفين يدخلوا في التوزيع",fontWeight=FontWeight.Bold);Text("المحظورين ما بياخدوش أبدًا",fontSize=12.5.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)};Switch(includeModerators,{includeModerators=it;preview=null})}
  Button(onClick={
   if(amount<=0){message="اكتب عدد جواهر أكبر من صفر لكل واحد";return@Button}
   busy=true;message=""
   scope.launch{try{
    val res=Api.adminGemDistributionPreview(body())
    preview=res.optJSONObject("preview")?:res;previewSignature=signature
    message="دي لقطة ثابتة من الخادم. راجع العدد والإجمالي وبعدين أكد."
   }catch(e:ApiException){
    message=if(e.code==404||e.code==405)"التوزيع الجماعي هيشتغل مع خادم النشر، ولسه ما اتوزعش حاجة" else e.message?:"معرفناش نجهز المعاينة"
   }catch(e:Exception){message="معرفناش نجهز المعاينة دلوقتي"}finally{busy=false}}
  },enabled=!busy,modifier=Modifier.fillMaxWidth().height(54.dp),shape=RoundedCornerShape(15.dp)){
   Text(if(busy)"بيجهز…"else"شوف هيوصل لكم واحد والإجمالي",fontWeight=FontWeight.Bold)}
  if(previewValid){
   Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF0B7A67).copy(alpha=.12f)).padding(14.dp)){
    Column(verticalArrangement=Arrangement.spacedBy(5.dp)){
     Text("هيوصل لـ ${fmt(recipientCount)} واحد",fontWeight=FontWeight.ExtraBold,fontSize=18.sp)
     Text("كل واحد: ${fmt(amount)} جوهرة",fontWeight=FontWeight.Bold)
     Text("إجمالي الجواهر: ${fmt(total)} جوهرة",fontWeight=FontWeight.ExtraBold,fontSize=17.sp,color=MaterialTheme.colorScheme.primary)
     Text("الجمهور متثبت في لقطة الخادم، فالعدد والإجمالي مش هيتغيروا بين المعاينة والتنفيذ.",fontSize=12.5.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
   }
   Button(onClick={
    if(previewToken.isBlank()){
     message="الخادم ما بعتش توكن لقطة، فمش هننفذ توزيع من غير لقطة ثابتة. جهز المعاينة تاني."
    }else confirm=true
   },enabled=!busy&&recipientCount>0&&total>0,modifier=Modifier.fillMaxWidth().height(56.dp),shape=RoundedCornerShape(15.dp),
    colors=ButtonDefaults.buttonColors(containerColor=Color(0xFF15803D),contentColor=Color.White)){
    Text("وزّع دلوقتي وابعت إشعار لكل واحد",fontWeight=FontWeight.ExtraBold)}
  }
  if(message.isNotBlank())Text(message,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)
 }}
 if(confirm){
  val token=previewToken
  AdminConfirm(
   text="متأكد؟ ${fmt(amount)} جوهرة هتوصل لـ ${fmt(recipientCount)} واحد من «${audience.label}»، والإجمالي ${fmt(total)} جوهرة. كل واحد هيجيله إشعار مرة واحدة، والجواهر رصيد بس بلا ترتيب ولا ليفل ولا خبرة.",
   confirmLabel="نعم، وزّع",destructive=false,onDismiss={confirm=false},
   onConfirm={
    confirm=false;busy=true
    val key="gem-distribution:$token"
    // احفظ اللقطة على القرص قبل التنفيذ: لو الرد قطع أو التطبيق
    // اتقتل، الرجوع هنا بنفس التوكن والمفتاح لا بتوزيع جديد.
    state.store.putAccountJson(
     "pending_gem_distribution",state.me?.username.orEmpty(),
     JSONObject().put("audience",audience.id)
      .put("amount_gems",amount).put("note",note.trim())
      .put("include_admins",includeAdmins)
      .put("include_moderators",includeModerators)
      .put("recipient_count",recipientCount)
      .put("total_gems",total).put("preview_token",token)
      .put("signature",signature))
    scope.launch{try{
     val payload=body().put("preview_token",token).put("idempotency_key",key)
     val res=Api.adminGemDistributionExecute(payload)
     val done=res.longOf("recipient_count","distributed_count","count").takeIf{it>0}?:recipientCount
     message="اتوزعت الجواهر على ${fmt(done)} واحد، وكل واحد جاله إشعار ✓"
     state.store.putAccountJson(
      "pending_gem_distribution",state.me?.username.orEmpty(),null)
     preview=null;state.refreshAdminStats();state.refreshMe()
    }catch(e:ApiException){
     message=if(e.code==404||e.code==405)"التوزيع الجماعي هيشتغل مع خادم النشر، ولسه ما اتوزعش حاجة" else e.message?:"معرفناش ننفذ التوزيع"
    }catch(e:Exception){message="معرفناش ننفذ التوزيع دلوقتي"}finally{busy=false}}
   })
 }
}
