# AGENTS.md — ابدأ من هنا (لأي AI أو مبرمج هيبني «إقرأ»)

الإصدار الحالي 1.0.72 (مبني على 1.0.70، تجربة 1.0.71 اترفضت). المشروع كامل وجاهز: تطبيق Android (`android/`) + خادم FastAPI (`backend/`).
اقرأ `README.md` ثم `SPEC.md` قبل أي تعديل. الهدف: يشتغل من أول مرة.

## خطوات البناء بالترتيب
0. استرجع الملفات الثنائية الأول: `python3 tools/restore_binaries.py`
   (خطوط وصور وبيانات محفوظة Base64 في `binary-pack/` مع بصمات تحقق).
1. الخادم: `cd backend && pip install -r requirements.txt`، انسخ `.env.example`
   إلى `.env` واملأ `MONGODB_URI` و`JWT_SECRET` و`ADMIN_EMAIL` على الأقل،
   ثم `uvicorn app:app --port 7860`. اتأكد: `GET /health` يرجع version.
2. التطبيق: بدّل `https://your-server.example.com` بعنوان خادمك في
   `Api.kt` و`MainActivity.kt` و`RecaptchaPool.kt`.
3. دخول جوجل محتاج OAuth Web Client ID بتاعك في `GoogleSignIn.kt`
   (`YOUR_WEB_CLIENT_ID`) و`GOOGLE_WEB_CLIENT_ID` في بيئة الخادم، وAndroid
   Client ببصمة SHA-1 لمفتاح توقيعك وحزمة `com.iqra.app`.
4. ابنِ تجريبي: `cd android && ./gradlew assembleDebug`. للإصدار: اعمل
   keystore بتاعك (`android/keystore/README.md`) ثم `assembleRelease`.
5. قفل التوقيع اختياري: بصمة SHA-256 لشهادتك في `Integrity.kt`
   (`ORIGINAL_CERT_SHA256`) و`APP_CERT_SHA256` في الخادم. فاضية = مفتوح.

## قواعد ما تتكسرش
- ممنوع WebP داخل الـAPK نهائيًا (PNG فقط)، والتوقيع v1+v2+v3.
- نص القرآن ما يتعدلش: لا حذف تشكيل ولا استبدال رسم عثماني.
- بوابة كلمة كلمة: لا تقدم ولا جواهر إلا بقول الكلمة الحالية صحيحة بالترتيب،
  والجواهر بعد إتمام الآية فورًا، والتقدم ما يرجعش لورا بسبب دوشة.
- ممنوع رسائل منبثقة/طايرة أو اهتزاز. الميكروفون أحمر دائمًا والسماع أخضر.
- الأسرار متغيرات بيئة فقط. ما ترفعش keystore ولا `.env` ولا APK على Git.
- 32 و64-bit في نفس APK من 1.0.61، والمايك خيط واحد على الأجهزة الضعيفة (M31).
- رقم إصدار التطبيق والخادم لازم يطابقوا بعض (تحديث إجباري: الحالي بس يدخل).
- الجواهر منفصلة تمامًا عن الإعلانات: ممنوع مكافأة مقابل مشاهدة أو نقر إعلان.

## خريطة سريعة
- قراءة ومصحف: `ui/ReadingScreen.kt`، `ui/QuranPageView.kt`، `audio/`
- حالة ومزامنة: `AppState.kt`، `data/Api.kt` — أدمن: `ui/AdminScreen.kt`
- خادم كله في `backend/app.py`، بيانات قرآن/تجويد في `backend/data/`
