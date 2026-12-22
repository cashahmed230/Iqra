# دراسة مشاريع أندرويد قرآن كاملة لصالح تطبيق «اقراء»

> تاريخ الفحص: 2026-12-21. الهدف: تطبيق Kotlin Compose، صفحة مصحف مدنية، تتبّع تلاوة Tilawa كلمة كلمة صارم، جواهر/ليفل، سرعة لحظية، مقاسات تلقائية على أي جهاز.

## منهج الفحص وحدوده (مهم)

- فُحص كل مشروع فعليًا عبر **GitHub API** (بيانات المستودع، اللغات، شجرة الملفات الكاملة `git/trees?recursive=1`، أحدث Release) + قراءة ملفات خام محددة (`raw.githubusercontent.com`): README/FEATURES، ملفات Gradle والنسخ، وملفات كود العرض/ASR الأساسية المذكورة بالاسم في كل قسم.
- **لم يُبنَ ولم يُشغَّل أي تطبيق** هنا، ولم يُنزَّل أي APK. أرقام الحجم من أصول الـ Release الرسمية أو من شجرة الملفات، وأداء «السرعة» مستنتج من البنية (Baseline Profile، كاش، تحميل عند الطلب) لا من قياس على جهاز — وده مكتوب صراحة في كل موضع.
- «آخر تحديث» = `pushed_at` من GitHub API وقت الفحص. النجوم/الفوركس لقطة وقت الفحص.

## جدول مقارن سريع

| المشروع | نجوم/فوركس | ترخيص | آخر دفع | أحدث إصدار وحجمه | لغة/بنية | عرض المصحف |
|---|---|---|---|---|---|---|
| [quran/quran_android](https://github.com/quran/quran_android) | 2,466 / 1,036 | GPL-3.0 | 2026-12-21 | v3.6.5 (2026-10-25) — APK ‏9.25MB (‏8.38MB بلا Google) | Kotlin ‏(917 ملف kt) + Java قليل، متعدد الوحدات feature/common/pages، minSdk 24 | صور مدنية + إحداثيات آيات، وخط سطر-بسطر LineByLine بـ Compose، ومزوّد تجويد Tajweed |
| [AlfaazPlus/QuranApp](https://github.com/AlfaazPlus/QuranApp) | 417 / 68 | GPL-3.0 | 2026-12-21 | 2026.12.15.1 — APK ‏30.87MB | Kotlin Multiplatform + Compose Multiplatform (`shared` + `androidApp`)، minSdk 24 | Mushaf بـ HorizontalPager، أسطر/صفحة قابلة للضبط، رسم Glyph Atlas على Canvas بتلوين |
| [dzikirqu/dzikirqu-android](https://github.com/dzikirqu/dzikirqu-android) | 138 / 35 | GPL-3.0 | **2022-12-26 (متوقف)** | v2.6.10 (2022-08-03) — APK ‏96.39MB | Kotlin + Views/XML، وحدات app/pagedquran/hadith/libraries | خط لكل صفحة `p1.ttf..p604.ttf` مضمّن، TextView لكل سطر |
| [MahmoudMabrok/QuranyApp](https://github.com/MahmoudMabrok/QuranyApp) | 227 / 53 | **Apache-2.0** | 2026-12-05 | v3.0.5 (2026-11-06) — بلا أصول على GitHub (حجم APK غير معروف من المصدر) | Kotlin+Java مختلط، Compose جزئي فوق Legacy، minSdk 21 | مكتبة `mushaf-text` (فورك MIT): نص KFGQPC حفص، 15 سطرًا بالضبط، 604 صفحات |
| [mirfatif/NoorUlHuda](https://github.com/mirfatif/NoorUlHuda) | 105 / 16 | AGPL-3.0 | 2026-10-18 | v1.07 (2026-10-18) — APK ‏3.24MB | Java خالص تقريبًا (57 ملف Java، ملف Kotlin واحد)، Views/RecyclerView | نص آيات في RecyclerView لكل صفحة، خط عثماني واحد |
| [Mostaqem/mostaqem_android](https://github.com/Mostaqem/mostaqem_android) | 31 / 3 | **رخصة مخصصة MCL (غير تجارية)** | 2026-01-08 | 0.4.0 (2025-03-01) — APK ‏5.06MB | Kotlin + Compose كامل، Clean/feature، minSdk 26 | قراءة ثانوية: `quran.json` + خط عثماني، HorizontalPager + AnnotatedString |

---

## 1) quran/quran_android — «Quran for Android» (الأصل المدني)

| البند | ما وُجد فعليًا |
|---|---|
| الوصف | «a quran reading application for android» — تطبيق قراءة بسيط قائم على المصحف المدني، من 2010، 469 قضية مفتوحة (مشروع ضخم حي). |
| بنية | Kotlin أساسًا (‏2.94MB كود Kotlin مقابل 237KB Java)، وحدات كثيرة: `app` + `feature/*` (audiobar, qarilist, downloadmanager, linebyline, pagetheme, ayahbookmark...) + `common/*` (audio, bookmark, data, recitation, download) + `pages/*` (madani/warsh/tajweed/shemerly/newmadani). Compose موجود في الوحدات الجديدة، وقلب القارئ القديم ViewPager (`NonRestoringViewPager` مورّث + `QuranViewPager.kt`). Media3 ExoPlayer، Coil 3، SQLDelight، WorkManager. |
| عرض الصفحة | **صور صفحات مدنية** (من مشروع quran.com-images بحسب README) تُنزَّل عند الحاجة — لا توجد صور صفحات في المستودع (كل الـ blobs ‏13.23MB فقط وAPK ‏9.25MB). التظليل فوق الصورة بإحداثيات: `AyahBounds/AyahCoordinates/GlyphCoords` + `HighlightingImageView` + `HighlightsDrawer`. وبالتوازي وضع **LineByLine** حديث بـ Compose (`QuranPage/QuranLine/HighlightPainting`) ومزوّدات صفحات متعددة منها `TajweedPageProvider` و`Madani1441LinePageProvider`. خطوط مضمّنة: `uthmanic_hafs_ver12.otf` و`UthmanTN1Ver10.otf`. |
| أداء/حجم/كاش/أوفلاين | APK صغير لأن البيانات (صور/صوت/ترجمات) تُنزَّل عند الطلب عبر `QuranDownloadService` واستراتيجيات تنزيل متعددة (`Gapless/Gapped/SingleFileDownloadStrategy`) + كاش صوت (`AudioCacheInvalidator/QariDownloadInfoManager`). لا Baseline Profile ظاهر في الشجرة. |
| صوت القرّاء | الأقوى هنا: كتالوج قرّاء مولّد وقت البناء (`QariCatalogPlugin` + `common/audio/catalogs/hafs.json`)، توقيتات سورة وكلمة (`SuraTimings/WordTiming/TimingRepository`)، وقاعدة `word_alignment.db` مضمّنة (3.46MB) لمحاذاة الكلمات — أساس تظليل الكلمة أثناء التلاوة. |
| تتبّع/حفظ | لا ASR للمستخدم (يوجد اعتماد Google Cloud Speech في كتالوج النسخ لكن لا وحدة تتبّع تلاوة ظاهرة)؛ يوجد `common/recitation` بـ `RecitedWord` (بنية بيانات). حفظ/علامات متقدم: `common/bookmark` بـ SQLDelight + مزامنة (`feature/sync`). |
| مقاسات الشاشات | `DefaultPageSizeCalculator`: يختار عرض صورة الصفحة من سلّم ثابت حسب أكبر بُعد للشاشة (320/480/800/1024/1260، وتابلت 1024/1920) — مقاس تلقائي لكنه منطق عصر الصور، لا قياس نص حي. |
| حفظ الموضع | `RecentPagesDao` + `LastPage.sq` + `LatestPageTracker/RecentPagePresenter` مع اختبارات وحدة — حفظ آخر صفحة وصفحات أخيرة في قاعدة، لا في تفضيلات هشّة. |

**ينفعنا:** نموذج «APK صغير + تنزيل عند الطلب + كاش»؛ فكرة قاعدة محاذاة/توقيت كلمات جاهزة لتزامن صوت العفاسي مع الكلمة؛ حفظ موضع في قاعدة مع اختبارات؛ تعدد مزوّدات الصفحات (مدني/تجويد) خلف واجهة واحدة.
**لا ينفعنا:** قلب ViewPager والصور لا يخدمان «كلمة باهتة تتلون» ولا تلوين تجويد حرفي؛ المشروع أضخم من أن يُقلَّد بنيويًا لفريق صغير؛ لا تتبّع تلاوة.
**ترخيص النسخ:** GPL-3.0 — **استلهام فقط** لاقراء ما لم يُفتح مصدر التطبيق كله بنفس الرخصة. لا نسخ كود/أصول منه.

## 2) AlfaazPlus/QuranApp — الأحدث بنيويًا (KMP + Compose)

| البند | ما وُجد فعليًا |
|---|---|
| الوصف | «ad-free and privacy-focused app for exploring the Holy Qur'an» — خصوصية، بلا إعلانات/تتبّع، 60 ترجمة/29 لغة، 22 تلاوة، 17 تفسيرًا (FEATURES.md). نشط جدًا (دفع يوم الفحص، 6 قضايا مفتوحة فقط). |
| بنية | Kotlin Multiplatform: `shared` (commonMain/androidMain) + `androidApp` رفيع، Compose Multiplatform + Material3، Room 3، DataStore، Paging، Coil 3، Media3، WorkManager، minSdk 24. |
| عرض الصفحة | `Mushaf.kt`: **HorizontalPager** مع `beyondViewportPageCount = 1` (تحميل مسبق صفحة قبل/بعد = قلب فوري)، `BoxWithConstraints` لقياس العرض الحي، وعدد أسطر الصفحة قابل للضبط (FEATURES: «Mushaf layout with adjustable lines per page»). النص نفسه يُرسم بطريقتين: `QuranWordText` (كلمات) و**`QuranAtlasText`: رسم Glyphs من أطلس Bitmap على Canvas مع `ColorFilter.tint` لكل لون** — أي تلوين الكلمة/الحرف بتغيير الـ tint فقط، مع جداول `AtlasWordShapeEntity/AtlasWordShapeDao` و`RecitationWordBounds`. خطوط KFQPC v1/v2/v4 وعثماني وإندوباك؛ مستودع `inventory/fonts` فيه خط صفحة لكل صفحة (604 ملفات TTF + zips ‏~54MB) كمصدر تنزيل/حزم لا كله داخل APK. |
| أداء/حجم/كاش/أوفلاين | APK ‏30.87MB (الأكبر بين الحيّين) رغم أن الترجمات/التفاسير/الصوت تُنزَّل وتعمل أوفلاين بعد التنزيل؛ `AdaptiveBulkDownloader` + اختباراته، و`ConcurrentCache`. حجم المستودع ضخم (blobs ‏324MB) بسبب inventory. |
| صوت القرّاء | 22 تلاوة + 17 ترجمة صوتية، ExoPlayer (`RecitationExoPlayers`)، صوت كلمة-بكلمة WBW مع توقيتات (`WbwAudioTimingEntity/WbwTimingImporter/AdaptiveTimingCalculator`)، وضع Spotlight وتكرار مخصص وسرعة تشغيل وتمرير تلقائي يتبع الآية. |
| تتبّع/حفظ | لا ASR/تسميع. علامات بملاحظات ونطاقات آيات، Collections، تصدير/استيراد علامات. |
| مقاسات الشاشات | قياس حي بـ `BoxWithConstraints` + `rememberTextMeasurer` (`QuranTextMeasurer`) + Material3 WindowSizeClass/Adaptive في الاعتمادات — أقرب نموذج لطلب «مقاسات تلقائية». |
| حفظ الموضع | `ReadHistoryDao` + ترحيلات بيانات مستخدم (`ReadHistoryMigration/UserDataMigrationManager`) + DataStore للتفضيلات + `VerseScrollPosition/VisibleVerseTracking`. |

**ينفعنا:** قلب الصفحة الفوري (`beyondViewportPageCount=1`)، القياس الحي للعرض، وفكرة **أطلس Glyph بتلوين tint** كحل نظيف لـ«باهت ← ملوّن» من غير إعادة تشكيل نص كل مرة؛ توقيتات WBW التكيفية؛ سجل قراءة في قاعدة.
**لا ينفعنا:** KMP و60 ترجمة وتفاسير عبء لا تحتاجه اقراء؛ APK ‏31MB ضد «سرعة/خفة»؛ لا جواهر/تسميع.
**ترخيص النسخ:** GPL-3.0 — **استلهام فقط**، لا نسخ كود. (الخطوط KFQPC نفسها لها رخصتها الخاصة من المجمع — تُتحقق من مصدرها لا من هذا المستودع.)

## 3) dzikirqu/dzikirqu-android — DzikirQu (شامل لكنه متوقف وثقيل)

| البند | ما وُجد فعليًا |
|---|---|
| الوصف | تطبيق «الكل في واحد»: مواقيت وأذان وأذكار وحديث وقرآن وقبلة وملاحظات. آخر دفع **2022-12-26** وآخر إصدار 2022-08 — عمليًا متوقف منذ ~4 سنوات وقت الفحص. |
| بنية | Kotlin + Views/XML (Compose هامشي في شاشات جانبية)، وحدات `app` + `pagedquran` + `hadith` + `libraries/*`، Room بعدة قواعد (App/Bookmark/General). |
| عرض الصفحة | وحدة `pagedquran` لا تحتوي كودًا تقريبًا: **604 خطوط صفحة مضمّنة `assets/fonts/quran/p1.ttf..p604.ttf`** فقط. العرض في `QuranPagedFragment`: `Typeface.createFromAsset(..., "fonts/quran/p$page.ttf")` لكل صفحة + TextView لكل سطر + `AUTO_SIZE_TEXT_TYPE_UNIFORM` لملاءمة العرض، داخل ViewPager بفراغمنت لكل صفحة. توجد أيضًا قراءة مدرجة/WBW (`QuranWbwAdapter/AyahLineWord`). |
| أداء/حجم/كاش/أوفلاين | APK ‏**96.39MB** — الثمن المباشر لتضمين كل شيء (خطوط الصفحات + JSON حديث/أدعية + mp3 أذان مضمّنة ~15MB). أوفلاين كامل لكنه ضد الخفة تمامًا. |
| صوت القرّاء | لا منظومة قرّاء ظاهرة في الشجرة (الصوت المضمّن أذان/أدعية)؛ الاعتماد على نص/WBW من QuranWBW بحسب Credits. |
| تتبّع/حفظ | `QuranTracker` وKhatam (ختمة) وعلامات Room — تتبّع إنجاز لا تسميع. |
| مقاسات الشاشات | AutoSize للـ TextView سطرًا بسطر — ملاءمة تلقائية بدائية قد تكسر تساوي الأسطر. |
| حفظ الموضع | `QuranLastReadDao/QuranLastRead` في Room + قائمة «آخر قراءة». |

**ينفعنا:** كدليل عملي فقط: خط-لكل-صفحة يعطي شكل مدني دقيق، وفكرة وحدة صفحات منفصلة؛ وKhatam/آخر-قراءة كأفكار منتج.
**لا ينفعنا:** متوقف، 96MB، Views قديمة، إنشاء Typeface من assets لكل صفحة، لا Compose ولا تسميع ولا صوت قرّاء — أبعد نموذج عن اقراء.
**ترخيص النسخ:** GPL-3.0 — **استلهام فقط**، ومع توقفه لا يُبنى عليه أصلًا.

## 4) MahmoudMabrok/QuranyApp — الأقرب لاقراء (مصحف نصي + ASR + نقاط)

| البند | ما وُجد فعليًا |
|---|---|
| الوصف | «read in a mushaf layout, listen, tafseer, memorization, and tajweed tracking. The text and tafseer stay inside the app. The recitation model downloads only when you use it.» نشط (دفع 2026-12-05). |
| بنية | Kotlin+Java، Compose جزئي فوق Legacy ثقيل (ButterKnife/EventBus/RxJava باقية في `app/build.gradle`)، Room 2.7.2، Koin، Media3 1.5.1، minSdk 21، R8 `minify+shrinkResources`، و**Baseline Profile + ProfileInstaller** ووحدة `baselineprofile`. |
| عرض الصفحة | الأهم: مكتبة **`com.github.MahmoudMabrok:mushaf-text-customizable`** — فورك من `sherifshabans/mushaf-text` (**MIT**؛ الخط برخصة KFGQPC) يرسم المصحف المدني **نصًا بخط KFGQPC حفص بأسطر 15 بالضبط**، ويحمل نصه وتخطيطه وخطه ويعتمد على Compose فقط. الاستخدام في `MushafView.kt`: `MushafPager` لـ 604 صفحات، قلب RTL انزلاق/تجعيد (curl)، انتشار صفحتين للشاشات الواسعة، `highlightedAyahs: Map<Int, Color>` لتظليل آيات، ألوان ورق قابلة للضبط، و`snapshotFlow { pagerState.settledPage }` للإبلاغ عن الصفحة المستقرة. بجانبه عرض سور نصي من `quran.json` (3.85MB) + `quran_clean.json` للبحث + `tafseer.json` (4.99MB) مضمّنة. |
| أداء/حجم/كاش/أوفلاين | نص/تفسير داخل التطبيق (أوفلاين)، الصوت يُنزَّل آية-آية (`AudioDownloader/AudioStorage` + اختبار تخزين)، نموذج ASR يُنزَّل عند الاستخدام فقط. Baseline Profile لبدء سريع. حجم APK غير منشور على GitHub. |
| صوت القرّاء | استماع بقرّاء (`Reciter.kt`) وتكرار آية/نطاق وسرعات (`PlaybackSpeed/PlaybackQueue/QuranPlaybackService` بـ Media3). |
| تتبّع/حفظ | **الأقرب لقلب اقراء:** وحدة `quran_asr` بـ **sherpa-onnx** (`com.github.k2-fsa.sherpa-onnx:v1.13.5`) ونموذج **Zipformer CTC عربي int8** يُنزَّل عند الطلب (`ModelDownloader`: النموذج من Google Drive، و`tokens.txt` وقاموس فونيمات من مشروع **yazinsai/tilawa**)؛ `RecitationEngine` يُبقي الـ recognizer حيًا كـ singleton بخيطين و`enableEndpoint=false` حتى لا يُقطع الكلام عند سكتة قصيرة؛ `PhonemeCompare` يقارن رموز التجويد (شدة/مد/قلقلة/غنة/إقلاب) بالمتوقع كلمة كلمة بحالات OK/MISSING/SHORT/WAIT. **تحذير مؤكد من الكود:** سطر `dynamicFeatures = [':quran_asr']` **معلّق** في `app/build.gradle` («excluded from builds for now») — أي ASR موجود في المستودع لكنه **ليس في البناء الحالي**. أيضًا: نقاط تسميع وليفلات جاهزة (`ScoreLevels`: عتبات 1/50/150/400/1000 ونسبة داخل الليفل) واختبار حفظ وReadLog للصفحات المقروءة. |
| مقاسات الشاشات | مكتبة المصحف تتولى التخطيط والانتشار الواسع؛ في التطبيق `SafeInsets` وsdp/ssp قديمًا. لا قياس حي موثّق كـ AlfaazPlus. |
| حفظ الموضع | «Continue reading when open app» + آخر موضع + `ReadLogRecorder`؛ تاريخيًا حفظ ScrollY في SharedPreferences (README) ثم Room. |

**ينفعنا:** **مكتبة mushaf-text نفسها مرشح مباشر لمحرك الصفحة** (MIT، Compose، 15 سطرًا، تظليل آيات، ورق كريمي قابل للضبط)؛ نمط ASR على الجهاز (sherpa-onnx + Zipformer int8 + تنزيل عند الطلب + recognizer دافئ + endpoint مقفول) وهو نفس عائلة Tilawa؛ عتبات ليفل/نقاط وReadLog كأفكار جاهزة للجواهر؛ Baseline Profile.
**لا ينفعنا:** Legacy الثقيل حوله؛ مقارنة فونيمات التجويد أصرم من قاعدة اقراء (حروف صحيحة بلا تجويد) فتحتاج تخفيفًا لا نسخًا؛ تنزيل النموذج من Drive حل هش للإنتاج؛ ASR غير مفعّل في البناء فلا دليل ميداني على دقته من هذا المشروع.
**ترخيص النسخ:** **Apache-2.0** — الوحيد القابل للنسخ/التكييف فعليًا مع الإسناد وإشعار الرخصة. مكتبة المصحف MIT (الخط KFGQPC برخصته). نموذج/قاموس Tilawa يُتحقق من رخصتهما من مصدرهما قبل أي استخدام تجاري.

## 5) mirfatif/NoorUlHuda — الخفيف البسيط (Java)

| البند | ما وُجد فعليًا |
|---|---|
| الوصف | قارئ قرآن أوفلاين بسيط + مواقيت وأدعية، «completely free forever»، على F-Droid وPlay. |
| بنية | Java خالص عمليًا (57 ملف Java)، Views + RecyclerView + Room، وحدة واحدة. ملحوظة صريحة في README: البناء من المستودع **لن ينجح كما هو** لاعتماده وحدات/إضافات داخلية ما لم تُصلح ملفات Gradle. |
| عرض الصفحة | لا صفحة مدنية مرسومة: كل صفحة Fragment فيه RecyclerView بعناصر آيات (`QuranPageFragment/AayahAdapter`)، نص من `quran-simple.xml` (1.5MB) + `quran-data.xml` في assets، خط واحد `uthmanic_hafs1_ver17.ttf`، وضع صفحة أو قراءة متصلة، ضبط حجم/تباين الخط ولون الخلفية والسطوع، إملائي أو عثماني. |
| أداء/حجم/كاش/أوفلاين | APK ‏**3.24MB** — الأخف. موارد (نصوص/ترجمات/خطوط/أذان) تُنزَّل بموافقة المستخدم ثم أوفلاين كامل؛ إنترنت فقط للتحديث/التنزيل/الموقع. |
| صوت القرّاء | لا تلاوة قرّاء؛ الصوت أذان مواقيت فقط. |
| تتبّع/حفظ | Tags بعناوين ووصف على الآيات + علامات + بحث + نسخ احتياطي/استعادة للعلامات والتفضيلات. لا تسميع. |
| مقاسات الشاشات | حجم خط قابل للضبط يدويًا؛ لا تخطيط صفحة ثابت الأسطر. |
| حفظ الموضع | استعادة موضع تمرير RecyclerView داخل الصفحة (`ScrollPos` في `QuranPageFragment`) + علامات. |

**ينفعنا:** درس الخفة (3.2MB) والخصوصية/الأوفلاين الصارم، وضبط تباين/خلفية/سطوع كإعدادات قراءة، ونسخ احتياطي للعلامات.
**لا ينفعنا:** Java/Views، لا صفحة مدنية ولا كلمة-بكلمة ولا صوت ولا تسميع، والمستودع غير قابل للبناء كما هو.
**ترخيص النسخ:** AGPL-3.0 — **استلهام فقط** (أشد من GPL مع الاستخدام الشبكي).

## 6) Mostaqem/mostaqem_android — صوتيات أولًا، قراءة ثانوية

| البند | ما وُجد فعليًا |
|---|---|
| الوصف | «Islamic media like quran and podcasts without ads and subscriptions» — مشغّل تلاوات/بودكاست بقرّاء وتوصيات ووضع نوم، والقراءة ميزة جانبية. آخر دفع 2026-01-08 وآخر إصدار 2025-03. |
| بنية | Kotlin + Compose كامل وحديث نسبيًا: feature modules (player/reciters/reading/offline/download_all...) + Hilt + Room + DataStore + Media3 Session + Paging + Coil، minSdk 26، R8 `minify+shrinkResources`، ووحدتا **baselineprofile وbenchmark** + ProfileInstaller. |
| عرض الصفحة | `ReadingScreen.kt`: HorizontalPager + نص `AnnotatedString` بمساحات لونية من `quran.json` مضمّن (1.77MB) وخط `uthmani.otf` (+ amiri/surah_names) — قراءة نصية لا صفحة مدنية 15 سطرًا. |
| أداء/حجم/كاش/أوفلاين | APK ‏5.06MB (وملف APK/AAB مضمّنان في المستودع نفسه 5.78/11.38MB — عادة سيئة). أوفلاين حقيقي للصوت: `AppDownloadService/DownloadUtils/DownloadedEntity` + تنزيل الكل + WorkManager. Benchmark لقياس بدء التشغيل. |
| صوت القرّاء | قلب المنتج: قرّاء وتلاوات وقائمة تشغيل ومفضلة وسجل وتوصيات ونوم — لكن بلا توقيت كلمات/تظليل متزامن ظاهر. |
| تتبّع/حفظ | مفضلة وسجل استماع؛ لا تسميع/نقاط. |
| مقاسات الشاشات | Compose + Material3 Adaptive/WindowSizeClass في الاعتمادات. |
| حفظ الموضع | سجل/مفضلة في Room؛ لا «آخر موضع قراءة» بارز. |

**ينفعنا:** هيكل Compose feature نظيف صغير الحجم، Baseline+Benchmark معًا، وخدمة تنزيل أوفلاين بـ WorkManager كنمط.
**لا ينفعنا:** القراءة ثانوية بلا مصحف مدني ولا تتبّع؛ minSdk 26 أضيق؛ نشاطه أبطأ.
**ترخيص النسخ:** رخصة مخصصة MCL v1.2: **تمنع الاستخدام التجاري وإعادة التوزيع مغلق المصدر** دون إذن كتابي — واقراء فيها جواهر تتحول لفلوس، فهي **استلهام فقط قطعًا** ولا يُنسخ منها شيء.

---

## ملخص الترخيص (قاعدة عملية لاقراء)

| المشروع | الحكم |
|---|---|
| QuranyApp | Apache-2.0: نسخ/تكييف مسموح مع الإسناد والإشعار. مكتبة mushaf-text: MIT (خط KFGQPC برخصة المجمع). |
| quran_android / AlfaazPlus / dzikirqu | GPL-3.0: استلهام فقط ما لم يُفتح مصدر اقراء كله GPL. |
| NoorUlHuda | AGPL-3.0: استلهام فقط. |
| Mostaqem | MCL غير تجارية: استلهام فقط، وخطر خاص مع نموذج الجواهر/الفلوس. |
| خطوط/نماذج/بيانات | رخصتها مستقلة عن رخصة التطبيق الحامل لها (KFGQPC، نموذج Tilawa وقاموسه، صور quran.com) — تُفحص من مصدرها قبل الدمج. |

## أهم 5 أفكار قابلة للتطبيق الآن (مرتبة)

1. **محرك صفحة نصي 15 سطرًا جاهز بدل الصور:** تجربة مكتبة `mushaf-text` (MIT، فورك QuranyApp القابل للضبط) كمرشح أول لصفحة اقراء: Compose فقط، 604 صفحات، قلب RTL/تجعيد، انتشار واسع، `highlightedAyahs` وألوان ورق — مع فحص: هل تلوين **كلمة** (لا آية فقط) وإبهات غير المقروء ممكنان عبر واجهتها أو يحتاجان فوركًا خاصًا بنا (مسموح MIT). البديل المستلهم من AlfaazPlus إن تعذّر: رسم Glyph Atlas على Canvas بتلوين tint لكل كلمة.
2. **نمط Tilawa على الجهاز كما في QuranyApp — مع تخفيف الصرامة:** sherpa-onnx + Zipformer CTC int8، النموذج يُنزَّل مرة عند أول استخدام (لا داخل APK)، recognizer singleton دافئ يُجهَّز في الخلفية، `enableEndpoint=false`، ومقارنة تدريجية كلمة كلمة — لكن على **الحروف** وفق قاعدة اقراء، لا على فونيمات التجويد كما يفعل `PhonemeCompare`. ونقل مصدر النموذج من Drive إلى استضافتنا مع تحقق سلامة (حجم/بصمة) قبل التفعيل.
3. **قلب صفحة لحظي وقياس حي:** `HorizontalPager(beyondViewportPageCount = 1)` + `BoxWithConstraints`/قياس نص حي لحساب مقاس الصفحة من العرض والارتفاع الفعليين (AlfaazPlus) بدل سلّم عروض ثابت (quran_android) أو AutoSize سطرًا بسطر (dzikirqu) — يخدم «مقاسات تلقائية بلا قص» و«قلب تلقائي» معًا.
4. **بدء بلا شاشات تحميل:** Baseline Profile + ProfileInstaller + R8 (minify/shrink) كما في QuranyApp وMostaqem (الأخير يضيف وحدة benchmark للقياس) + إبقاء APK صغيرًا بتنزيل الصوت/النموذج عند الطلب (نموذج quran_android: ‏9.25MB) بدل تضمين كل شيء (درس dzikirqu: ‏96MB).
5. **حفظ موضع وسجل قراءة في قاعدة لا تفضيلات:** `settledPage` عبر `snapshotFlow` (QuranyApp) يكتب في Room فور استقرار الصفحة، مع حارس «لا رجوع للخلف» الخاص باقراء، وسجل قراءة/ختمات (ReadLog عند QuranyApp وReadHistory عند AlfaazPlus وRecentPages عند quran_android) يغذي الليفل والجواهر؛ وعتبات ليفل متدرجة كنقطة بداية للمعايرة (`ScoreLevels`) لا كنسخ أعمى.

## مصادر

- المستودعات الستة وReleasesها على GitHub (روابطها في الجدول المقارن) — بيانات API وشجرة ملفات وملفات خام فُحصت 2026-12-21.
- ملفات كود مذكورة بالاسم داخل كل قسم (Mushaf.kt وQuranAtlasText.kt عند AlfaazPlus؛ MushafView.kt وRecitationEngine.kt وPhonemeCompare.kt وModelDownloader.kt عند QuranyApp؛ QuranPagedFragment.kt عند dzikirqu؛ QuranPageFragment.java عند NoorUlHuda؛ ReadingScreen.kt عند Mostaqem؛ DefaultPageSizeCalculator.kt عند quran_android).
