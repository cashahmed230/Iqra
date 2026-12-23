package com.iqra.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.iqra.app.R

val PlexArabic = FontFamily(
  Font(R.font.plex_arabic_regular, FontWeight.Normal),
  Font(R.font.plex_arabic_medium, FontWeight.Medium),
  Font(R.font.plex_arabic_semibold, FontWeight.SemiBold),
  Font(R.font.plex_arabic_bold, FontWeight.Bold),
)

val AmiriQuran = FontFamily(Font(R.font.amiri_quran, FontWeight.Normal))
// خط المصحف KFGQPC Uthmanic Hafs Ver18 (Quran Foundation) (مجمع الملك فهد): GPOS/GSUB
// لعلامات الضبط والألف الخنجرية في مكانها الصحيح (حل 1.0.23)
val UthmanicHafs = FontFamily(Font(R.font.uthmanic_hafs, FontWeight.Normal))
// خطوط قرآنية اختيارية مرخصة OFL من google/fonts: شهرزاد الجديد ولطيف
val ScheherazadeNew = FontFamily(Font(R.font.scheherazade_new, FontWeight.Normal))
val Lateef = FontFamily(Font(R.font.lateef, FontWeight.Normal))
// نسخ عادي عريض واضح (Noto Naskh Arabic OFL): القاهرة الافتراضي
// بالتحديد عريض زي المصحف (أحمد 1.0.25: الحالي رفيع وحاسه رقعة)
val NaskhBold = FontFamily(Font(R.font.noto_naskh_bold, FontWeight.Bold))
val NaskhSemiBold = FontFamily(Font(R.font.noto_naskh_semibold, FontWeight.SemiBold))
val NaskhRegular = FontFamily(Font(R.font.noto_naskh_regular, FontWeight.Normal))
val ArefRuqaa = FontFamily(Font(R.font.aref_ruqaa, FontWeight.Normal))
val Harmattan = FontFamily(Font(R.font.harmattan, FontWeight.Normal))

/** خط مصحف مستقل عن شكل الصفحة وألوانها (أحمد 1.0.36) */
data class QuranFontOption(val id: String, val name: String, val family: FontFamily)
val QURAN_FONTS = listOf(
  QuranFontOption("uthmanic", "عثماني المدينة (الافتراضي)", UthmanicHafs),
  QuranFontOption("naskh_medium", "نسخ متوسط", NaskhSemiBold),
  QuranFontOption("naskh_bold", "نسخ عريض", NaskhBold),
  QuranFontOption("naskh_regular", "نسخ رفيع", NaskhRegular),
  QuranFontOption("amiri", "أميري قرآن", AmiriQuran),
  QuranFontOption("scheherazade", "شهرزاد", ScheherazadeNew),
  QuranFontOption("lateef", "لطيف", Lateef),
  QuranFontOption("harmattan", "هرمطان نسخ", Harmattan),
  QuranFontOption("ruqaa", "رقعة", ArefRuqaa),
)
fun quranFontOption(id: String) = QURAN_FONTS.firstOrNull { it.id == id } ?: QURAN_FONTS[0]
fun quranFontById(id: String): FontFamily = quranFontOption(id).family
/** خط المصحف حسب شكل الصفحة: متنوع وفيهم العريض، مش كلها رفيعة */
fun quranFontFor(shape: String): FontFamily = when (shape) {
  "emerald" -> UthmanicHafs // القاهرة الافتراضية: خط مصحف المدينة العثماني (أحمد 1.0.29، زي مرجع quran2read)
  "scheherazade" -> ScheherazadeNew
  "lateef" -> Lateef
  "night", "violet", "lilac" -> AmiriQuran
  "sand", "peach", "gold" -> NaskhSemiBold
  "rose", "blossom", "ruby" -> ScheherazadeNew
  "mint", "sky", "classic" -> NaskhBold
  "paper", "minimal" -> UthmanicHafs
  else -> NaskhBold
}

/** شكل صفحة: ألوان وزخرفة. كل شكل له نسخة فاتحة وداكنة */
data class PageStyle(
  val id: String,
  val name: String,
  val pattern: Int, // 0 نجوم، 1 أقواس، 2 معينات، 3 نقاط، 4 موجات، 5 شبكة، 6 بسيط، 7 زهور، 8 أوراق
  val lightBg: List<Color>,
  val darkBg: List<Color>,
  val lightCard: Color,
  val darkCard: Color,
  val accent: Color,
  val accent2: Color,
)

// لوحة «قاهرة النيل» 1.0.11: فيروزي مملوكي وكحلي ليلي وذهبي وعنابي،
// خلفيات منعشة مريحة بدل الكريمي، وورقة المصحف وحدها تبقى مقروءة كما هي.
val PAGE_STYLES = listOf(
  PageStyle(
    "emerald", "القاهرة الفيروزية", 0,
    listOf(Color(0xFFE7F6F1), Color(0xFFD8F0E9), Color(0xFFCBE9F2)),
    listOf(Color(0xFF06222B), Color(0xFF0A3038), Color(0xFF071A2E)),
    Color(0xFFFFFFFF), Color(0xFF0E3540),
    Color(0xFF0B7A67), Color(0xFFB8860B),
  ),
  PageStyle(
    "sand", "رمل النيل", 1,
    listOf(Color(0xFFFDF3DF), Color(0xFFF7E7C3), Color(0xFFDFF2EA)),
    listOf(Color(0xFF241A0E), Color(0xFF33240F), Color(0xFF10251F)),
    Color(0xFFFFFDF7), Color(0xFF3A2C16),
    Color(0xFF96690F), Color(0xFF0B7A67),
  ),
  PageStyle(
    "night", "ليل القاهرة", 3,
    listOf(Color(0xFFEAF1FC), Color(0xFFD9E7FA), Color(0xFFC9DDF5)),
    listOf(Color(0xFF081426), Color(0xFF10244A), Color(0xFF060F22)),
    Color(0xFFFBFDFF), Color(0xFF16294D),
    Color(0xFF1F4E9E), Color(0xFFC9A227),
  ),
  PageStyle(
    "rose", "وردي باب الخلق", 2,
    listOf(Color(0xFFFDEFF2), Color(0xFFFADFE6), Color(0xFFF3D9E8)),
    listOf(Color(0xFF2B1220), Color(0xFF3D1830), Color(0xFF1D0D18)),
    Color(0xFFFFFBFC), Color(0xFF42203A),
    Color(0xFFA62B4D), Color(0xFFB8860B),
  ),
  PageStyle(
    "blossom", "زهور بينك", 7,
    listOf(Color(0xFFFFF0F6), Color(0xFFFCE7F3), Color(0xFFF9D5E5)),
    listOf(Color(0xFF2D1020), Color(0xFF43182E), Color(0xFF1E0A16)),
    Color(0xFFFFFBFD), Color(0xFF47203A),
    Color(0xFFB8326B), Color(0xFF8A5A12),
  ),
  PageStyle(
    "ruby", "أحمر ياقوتي", 2,
    listOf(Color(0xFFFFF1F1), Color(0xFFFBE3E3), Color(0xFFF6D2D2)),
    listOf(Color(0xFF2B0D12), Color(0xFF47141D), Color(0xFF1D070B)),
    Color(0xFFFFFCFC), Color(0xFF4A1B24),
    Color(0xFFA61C2E), Color(0xFF8A5A12),
  ),
  PageStyle(
    "peach", "خوخي الشروق", 4,
    listOf(Color(0xFFFFF4E8), Color(0xFFFFE7D1), Color(0xFFFFDCC4)),
    listOf(Color(0xFF2E1A0E), Color(0xFF472713), Color(0xFF1F1108)),
    Color(0xFFFFFCF7), Color(0xFF4D2D18),
    Color(0xFFB45309), Color(0xFF9A3412),
  ),
  PageStyle(
    "mint", "نعناع النيل", 8,
    listOf(Color(0xFFECFDF5), Color(0xFFD7F7E8), Color(0xFFC5EFE3)),
    listOf(Color(0xFF0A2A20), Color(0xFF113E2F), Color(0xFF061D16)),
    Color(0xFFFBFFFD), Color(0xFF174A3A),
    Color(0xFF047857), Color(0xFF8A5A12),
  ),
  PageStyle(
    "lilac", "ليلك الربيع", 7,
    listOf(Color(0xFFF7F0FF), Color(0xFFEBDFFC), Color(0xFFDFCFF7)),
    listOf(Color(0xFF211233), Color(0xFF321B4E), Color(0xFF150A24)),
    Color(0xFFFDFAFF), Color(0xFF382257),
    Color(0xFF6D28A8), Color(0xFF8A5A12),
  ),
  PageStyle(
    "sky", "سماء النيل", 4,
    listOf(Color(0xFFE8F7FB), Color(0xFFD2EFF7), Color(0xFFC4E6F5)),
    listOf(Color(0xFF062733), Color(0xFF0A3A4A), Color(0xFF04202E)),
    Color(0xFFFBFEFF), Color(0xFF0E3E4D),
    Color(0xFF0B6E8C), Color(0xFFC9A227),
  ),
  PageStyle(
    "violet", "بنفسجي مملوكي", 5,
    listOf(Color(0xFFF3EEFC), Color(0xFFE6DBF8), Color(0xFFD8CCF2)),
    listOf(Color(0xFF1B1032), Color(0xFF2B1B4E), Color(0xFF120A26)),
    Color(0xFFFCFAFF), Color(0xFF2E1D54),
    Color(0xFF5E3396), Color(0xFFC9A227),
  ),
  PageStyle(
    "paper", "أبيض نقي", 6,
    listOf(Color(0xFFF7FAF9), Color(0xFFEDF4F1), Color(0xFFE2EDE9)),
    listOf(Color(0xFF10181A), Color(0xFF182326), Color(0xFF0B1214)),
    Color(0xFFFFFFFF), Color(0xFF1D2A2E),
    Color(0xFF0B7A67), Color(0xFFB8860B),
  ),
  PageStyle(
    "classic", "أخضر الجامع", 2,
    listOf(Color(0xFFEFF7E9), Color(0xFFDFEFCE), Color(0xFFCFE7D8)),
    listOf(Color(0xFF12240F), Color(0xFF1C3618), Color(0xFF0B1A0A)),
    Color(0xFFFCFEF8), Color(0xFF243D1E),
    Color(0xFF3F6B1F), Color(0xFFB8860B),
  ),
)

val EXTRA_STYLES = listOf(
  PageStyle(
    "gold", "ذهبي القلعة", 0,
    listOf(Color(0xFFFFF6DC), Color(0xFFF9E9B8), Color(0xFFDFF2EA)),
    listOf(Color(0xFF2A2110), Color(0xFF3D3013), Color(0xFF0A2A24)),
    Color(0xFFFFFDF4), Color(0xFF403412),
    Color(0xFF8F6D12), Color(0xFF0B7A67),
  ),
  PageStyle(
    "scheherazade", "خط شهرزاد", 0,
    listOf(Color(0xFFE7F6F1), Color(0xFFD8F0E9), Color(0xFFCBE9F2)),
    listOf(Color(0xFF06222B), Color(0xFF0A3038), Color(0xFF071A2E)),
    Color(0xFFFFFFFF), Color(0xFF0E3540),
    Color(0xFF0B7A67), Color(0xFFB8860B),
  ),
  PageStyle(
    "lateef", "خط لطيف", 6,
    listOf(Color(0xFFF7FAF9), Color(0xFFEDF4F1), Color(0xFFE2EDE9)),
    listOf(Color(0xFF10181A), Color(0xFF182326), Color(0xFF0B1214)),
    Color(0xFFFFFFFF), Color(0xFF1D2A2E),
    Color(0xFF0B7A67), Color(0xFFB8860B),
  ),
  PageStyle(
    "minimal", "البسيط", 6,
    listOf(Color(0xFFFFFFFF), Color(0xFFF2F7F5), Color(0xFFE6EFEC)),
    listOf(Color(0xFF0D1517), Color(0xFF162022), Color(0xFF080E10)),
    Color(0xFFFFFFFF), Color(0xFF1A272B),
    Color(0xFF0B7A67), Color(0xFFB8860B),
  ),
)

fun pageStyle(id: String): PageStyle = (PAGE_STYLES + EXTRA_STYLES).firstOrNull { it.id == id } ?: PAGE_STYLES[0]

@Composable
fun IqraTheme(dark: Boolean, style: PageStyle, content: @Composable () -> Unit) {
  // في الداكن: نرفع إضاءة ألوان الشكل حتى تبقى النصوص والأيقونات
  // واضحة على الخلفيات الداكنة (الألوان الأصلية مصممة للفاتح).
  val darkPrimary = lerp(style.accent2, Color.White, 0.38f)
  val darkSecondary = lerp(style.accent, Color.White, 0.48f)
  val colors = if (dark) darkColorScheme(
    primary = darkPrimary,
    onPrimary = Color(0xFF1A1405),
    primaryContainer = lerp(style.darkCard, style.accent2, 0.35f),
    onPrimaryContainer = Color(0xFFFFF6DC),
    secondary = darkSecondary,
    onSecondary = Color(0xFF101A14),
    secondaryContainer = lerp(style.darkCard, style.accent, 0.40f),
    onSecondaryContainer = Color(0xFFF2EDE0),
    tertiary = Color(0xFFE8A7B8),
    onTertiary = Color(0xFF2A0E16),
    background = style.darkBg[0],
    onBackground = Color(0xFFF2F7F4),
    surface = style.darkCard,
    onSurface = Color(0xFFF2F7F4),
    surfaceVariant = lerp(style.darkCard, Color.White, 0.10f),
    onSurfaceVariant = Color(0xFFC9DED6),
    surfaceContainerLowest = style.darkBg[2],
    surfaceContainerLow = style.darkBg[0],
    surfaceContainer = style.darkCard,
    surfaceContainerHigh = lerp(style.darkCard, Color.White, 0.08f),
    surfaceContainerHighest = lerp(style.darkCard, Color.White, 0.14f),
    outline = Color(0xFFA79B7D),
    outlineVariant = Color(0xFF6E6450),
    error = Color(0xFFFFB4A2),
    onError = Color(0xFF3A0D08),
  ) else lightColorScheme(
    primary = style.accent,
    onPrimary = Color.White,
    secondary = style.accent2,
    tertiary = Color(0xFF7B2231),
    background = style.lightBg[0],
    surface = style.lightCard,
    onBackground = Color(0xFF0C2B33),
    onSurface = Color(0xFF0C2B33),
    surfaceVariant = style.lightBg[1],
    onSurfaceVariant = Color(0xFF3F5A63),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = style.lightCard,
    surfaceContainer = style.lightBg[1],
    surfaceContainerHigh = style.lightBg[1],
    surfaceContainerHighest = style.lightBg[2],
    outline = Color(0xFF8A7C5C),
    outlineVariant = Color(0xFFC4B896),
    error = Color(0xFFB3261E),
  )
  val type = Typography(
    headlineLarge = TextStyle(fontFamily = PlexArabic, fontWeight = FontWeight.Bold, fontSize = 30.sp),
    headlineMedium = TextStyle(fontFamily = PlexArabic, fontWeight = FontWeight.Bold, fontSize = 24.sp),
    titleLarge = TextStyle(fontFamily = PlexArabic, fontWeight = FontWeight.Bold, fontSize = 20.sp),
    titleMedium = TextStyle(fontFamily = PlexArabic, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    bodyLarge = TextStyle(fontFamily = PlexArabic, fontSize = 16.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontFamily = PlexArabic, fontSize = 14.sp, lineHeight = 22.sp),
    labelLarge = TextStyle(fontFamily = PlexArabic, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
  )
  MaterialTheme(colorScheme = colors, typography = type) {
    // سبب اختفاء الكلام في الداكن: لم يكن هناك Surface، فبقي لون
    // المحتوى الافتراضي أسود على خلفية داكنة. السطح الشفاف هنا
    // يفرض لون محتوى الثيم على كل النصوص والأيقونات بلا لون صريح،
    // وتبقى خلفية الصفحة المزخرفة ظاهرة كما هي.
    Surface(
      modifier = Modifier.fillMaxSize(),
      color = Color.Transparent,
      contentColor = colors.onBackground,
      content = content,
    )
  }
}
