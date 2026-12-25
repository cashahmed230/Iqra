package com.iqra.app.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import org.json.JSONObject

/**
 * كلمات البرنامج القابلة للتعديل من لوحة الأدمن (1.0.19).
 *
 * كل Text في الواجهة يمر هنا: لو الأدمن عدّل النص الافتراضي على
 * الخادم يظهر التعديل فورًا، ولو لا يوجد تعديل أو البيانات تالفة
 * يظهر الافتراضي المكتوب في الكود كما هو. القوالب ذات المتغيرات
 * تُمثَّل في الكتالوج بـ{…} وتُستبدل قيمها الفعلية بالترتيب، فيقدر
 * الأدمن يعيد صياغة الجملة ويبقي {…} مكان الرقم/الاسم.
 * نص القرآن وأسماء السور لا تمر هنا أصلًا ولا تُعدَّل.
 */
object AppTexts {
  private data class Entry(
    val key: String,
    val default: String,
    val value: String,
    val regex: Regex?,
  )

  @Volatile private var entries: List<Entry> = emptyList()
  var language by mutableStateOf("ar")
  private val english = mapOf(
    "إقرأ" to "Iqra", "حسابي" to "My Account", "الترتيب" to "Leaderboard",
    "الإعدادات" to "Settings", "الأدمن" to "Admin", "شكل الصفحة" to "Page style",
    "خط المصحف" to "Mushaf font", "صوت القارئ" to "Reciter voice",
    "الوضع الداكن" to "Dark mode", "داكن للمصحف فقط" to "Dark mushaf only",
    "تذكير" to "Reminder", "تسجيل الخروج" to "Sign out",
    "سجل دخولك بجوجل" to "Sign in with Google",
    "الدخول بجوجل" to "Continue with Google",
    "دوس على جوجل واختار حساب Gmail بتاعك على طول" to "Tap Google and choose your Gmail account",
    "القرآن الكريم • اقرأ واكسب جواهر" to "The Holy Quran • Read and earn gems",
    "الفلوس في إقرأ تشجيع على قراءة القرآن فقط" to "Money in Iqra is only encouragement to read the Quran",
    "لازم نت عشان البرنامج يشتغل" to "Internet is required for the app to work",
    "حاول تاني" to "Try again", "لحظة واحدة…" to "One moment…",
    "تم تحديث التطبيق، حدّث التطبيق" to "The app was updated, please update",
    "حمّل النسخة الجديدة" to "Download the new version",
    "جواهرك وبياناتك محفوظة زي ما هي، حدّث وكمل من مكانك" to "Your gems and data are safe, update and continue",
    "اختار الشكل اللي يريح عينك، وهيتحفظ على حسابك" to "Choose a style that suits your eyes, saved to your account",
    "اختار الخط لوحده، من غير ما شكل الصفحة وألوانها تتغير" to "Choose the font alone, without changing page style or colors",
    "اللغة" to "Language", "العربية" to "Arabic", "English" to "English",
    "كل اللي جمعته" to "Total earned", "الختمة رقم" to "Khatma number",
    "إزاي بتتحسب؟" to "How is it calculated?", "جوهرة" to "gems",
    "التالي" to "Next", "تخطي" to "Skip", "ابدأ" to "Start",
    "إذاعة وإشعارات إقرأ" to "Iqra broadcasts and notifications",
  )
  var version by mutableIntStateOf(0)
    private set

  fun install(config: JSONObject?) {
    val parsed = runCatching {
      val texts = config?.optJSONObject("texts") ?: return@runCatching emptyList()
      val out = mutableListOf<Entry>()
      val keys = texts.keys()
      while (keys.hasNext()) {
        val key = keys.next()
        val item = texts.optJSONObject(key) ?: continue
        val default = item.optString("default")
        val value = item.optString("value")
        if (default.isBlank() || value.isBlank() || default == value) continue
        val regex = if (default.contains("{…}")) {
          val pattern = default.split("{…}")
            .joinToString("(.+?)") { Regex.escape(it) }
          runCatching { Regex("^$pattern$", RegexOption.DOT_MATCHES_ALL) }.getOrNull()
        } else null
        out.add(Entry(key, default, value, regex))
      }
      // الأطول أولًا حتى لا يسبق قالب قصير قالبًا أخص منه
      out.sortedByDescending { it.default.length }
    }.getOrDefault(emptyList())
    // نفس الكلمات ما تزودش version (1.0.61) فكل نصوص الشاشة ما
    // تتعادش رسمها كل دقيقة على الفاضي، والتعديل الحقيقي يبان فورًا
    val same = parsed.size == entries.size && parsed.zip(entries).all {
      (a, b) -> a.key == b.key && a.default == b.default && a.value == b.value
    }
    if (!same) {
      entries = parsed
      version++
    }
  }

  fun transform(raw: String): String {
    if (language == "en") {
      english[raw]?.let { return it }
      var out = raw
      for ((ar, en) in english) if (ar.length >= 3 && out.contains(ar)) out = out.replace(ar, en)
      if (out != raw) return out
    }
    if (raw.isBlank() || entries.isEmpty()) return raw
    for (entry in entries) {
      if (raw == entry.default) return entry.value
      val trimmed = raw.trim()
      if (trimmed.isNotEmpty() && trimmed == entry.default) {
        val start = raw.indexOf(trimmed)
        return raw.substring(0, start) + entry.value +
          raw.substring(start + trimmed.length)
      }
      val regex = entry.regex ?: continue
      val match = regex.matchEntire(raw) ?: continue
      var result = entry.value
      // {…} بالترتيب، و{1}/{2} لو الأدمن حب يرتب المتغيرات بنفسه
      match.groupValues.drop(1).forEachIndexed { index, captured ->
        result = result.replace("{${index + 1}}", captured)
      }
      for (captured in match.groupValues.drop(1)) {
        result = result.replaceFirst("{…}", captured)
      }
      return result
    }
    var result = raw
    for (entry in entries) {
      if (!entry.default.contains("{…}") && entry.default.length >= 4 &&
        result.contains(entry.default)
      ) {
        result = result.replace(entry.default, entry.value)
      }
    }
    return result
  }
}

/** بديل Text الموحد: نفس التوقيع المستخدم في المشروع، مع تعديلات الأدمن */
@Composable
fun Text(
  text: String,
  modifier: Modifier = Modifier,
  color: Color = Color.Unspecified,
  fontSize: TextUnit = TextUnit.Unspecified,
  fontStyle: FontStyle? = null,
  fontWeight: FontWeight? = null,
  fontFamily: FontFamily? = null,
  letterSpacing: TextUnit = TextUnit.Unspecified,
  textDecoration: TextDecoration? = null,
  textAlign: TextAlign? = null,
  lineHeight: TextUnit = TextUnit.Unspecified,
  overflow: TextOverflow = TextOverflow.Clip,
  softWrap: Boolean = true,
  maxLines: Int = Int.MAX_VALUE,
  minLines: Int = 1,
  onTextLayout: ((TextLayoutResult) -> Unit)? = null,
  style: TextStyle = LocalTextStyle.current,
) {
  // قراءة version تجعل كل النصوص تعيد الرسم فور وصول تعديل جديد
  @Suppress("UNUSED_EXPRESSION") AppTexts.version
  MaterialText(
    text = AppTexts.transform(text),
    modifier = modifier,
    color = color,
    fontSize = fontSize,
    fontStyle = fontStyle,
    fontWeight = fontWeight,
    fontFamily = fontFamily,
    letterSpacing = letterSpacing,
    textDecoration = textDecoration,
    textAlign = textAlign,
    lineHeight = lineHeight,
    overflow = overflow,
    softWrap = softWrap,
    maxLines = maxLines,
    minLines = minLines,
    onTextLayout = onTextLayout,
    style = style,
  )
}
