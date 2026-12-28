import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore/keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.iqra.app"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.iqra.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 74
        versionName = "1.0.74"
        // 32 و64 في نفس التطبيق (أحمد 1.0.61): التليفون يختار اللي
        // تناسبه وقت التثبيت، وأندرويد 7 وطالع زي ما هو
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    signingConfigs {
        create("release") {
            if (keystoreProps.isNotEmpty()) {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    lint { checkReleaseBuilds = false }
    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/DEPENDENCIES")
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    // تفعيل Baseline Profile المدمج من المكتبات لبدء أسرع (دراسة 01)
    implementation("androidx.profileinstaller:profileinstaller:1.3.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("dev.tilawa:tilawa-android:2.5.1")
    // نفس ONNX Runtime اللي جاي مع Tilawa، لنموذجي القرآن الإضافيين
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    // Quran Engine (quran.ws, MIT): صفحة مصحف مدنية 15 سطرًا فيكتور
    // مطابقة للمطبوع، إبهات/تظليل كلمة وحرف. بيانات الصفحات من CDN
    // quran.ws بشروط مصدرها (مجمع الملك فهد) وتُكاش على الجهاز.
    implementation("ws.quran:qvp-android:0.11.0")
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    // بديل دخول جوجل القديم لما مزوّد Credential Manager مش متاح على الجهاز:
    // كلاساته جاية أصلًا تبعيًا مع مكتبات الدخول، وcompileOnly عشان ما
    // نسحبش تبعيات fragment/loader مش موجودة في المستودع المحلي
    compileOnly("com.google.android.gms:play-services-auth:21.1.1") { isTransitive = false }
    compileOnly("com.google.android.gms:play-services-base:18.3.0") { isTransitive = false }
    compileOnly("com.google.android.gms:play-services-basement:18.3.0") { isTransitive = false }
    compileOnly("com.google.android.gms:play-services-tasks:18.1.0") { isTransitive = false }
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
}
