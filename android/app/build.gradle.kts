import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Секреты: локально из android/secrets.properties (не в git), в CI — из переменных окружения
// (GitHub Actions secrets). В репозиторий ключи не попадают.
val secrets = Properties().apply {
    rootProject.file("secrets.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun secret(prop: String, env: String): String = System.getenv(env) ?: secrets.getProperty(prop, "")

val ciVersionCode = System.getenv("VERSION_CODE")?.toIntOrNull()

android {
    namespace = "dev.goodmood"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.goodmood"
        minSdk = 26
        targetSdk = 36
        versionCode = ciVersionCode ?: 1
        versionName = "1.0.${ciVersionCode ?: 0}"
        buildConfigField("String", "SUPABASE_URL", "\"${secret("supabase.url", "SUPABASE_URL")}\"")
        buildConfigField("String", "SUPABASE_KEY", "\"${secret("supabase.key", "SUPABASE_ANON_KEY")}\"")
        // Технический домен для логинов (почта не используется). Должен совпадать с вебом.
        buildConfigField("String", "LOGIN_DOMAIN", "\"${secret("login.domain", "LOGIN_DOMAIN").ifBlank { "users.goodmood.invalid" }}\"")
        // Откуда приложение берёт обновления (GitHub Releases)
        buildConfigField("String", "UPDATE_REPO", "\"${secret("update.repo", "UPDATE_REPO").ifBlank { "BooperFlow/goodmood" }}\"")
    }

    signingConfigs {
        val storePath = secret("signing.storeFile", "SIGNING_STORE_FILE")
        if (storePath.isNotBlank() && rootProject.file(storePath).exists()) {
            create("release") {
                storeFile = rootProject.file(storePath)
                storePassword = secret("signing.storePassword", "SIGNING_STORE_PASSWORD")
                keyAlias = secret("signing.keyAlias", "SIGNING_KEY_ALIAS")
                keyPassword = secret("signing.keyPassword", "SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            resValue("string", "app_name", "GoodMood (dev)")
            buildConfigField("Boolean", "AUTO_UPDATE", "false")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
            resValue("string", "app_name", "GoodMood")
            buildConfigField("Boolean", "AUTO_UPDATE", "true")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
    // Общие с вебом данные (вопросы дня) — кладутся в APK как ресурсы
    sourceSets {
        getByName("main") { resources.srcDir(rootProject.file("../shared")) }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.glance.appwidget)
    implementation(libs.health.connect)
    implementation(libs.mlkit.genai.prompt) // Gemini Nano на устройстве (разбор сна)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517") // настоящий org.json для юнит-тестов
}
