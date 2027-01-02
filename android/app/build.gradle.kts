plugins {
    id("com.android.application") version "9.4.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
}
android {
    namespace = "net.ogatomo.crossbat"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "net.ogatomo.crossbat"
        minSdk = 28
        targetSdk = 37
        versionCode = providers.gradleProperty("crossbat.releaseVersionCode").map(String::toInt).orElse(1001).get()
        versionName = providers.gradleProperty("crossbat.releaseVersion").orElse("0.1.1").get()
    }
    buildFeatures { compose = true; aidl = true; buildConfig = true }
    buildTypes {
        debug { signingConfig = null }
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    // Match the already-resolved runtime Fragment version for ActivityResult APIs.
    implementation("androidx.fragment:fragment:1.5.7")
    implementation("androidx.work:work-runtime-ktx:2.11.1")
    implementation("androidx.credentials:credentials:1.5.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    testImplementation("junit:junit:4.13.2")
}
