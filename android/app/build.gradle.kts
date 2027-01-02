import groovy.json.JsonSlurper

plugins {
    id("com.android.application") version "9.4.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
}
// Default OSS builds have neither Firebase resources nor Firebase SDK dependencies.
val fcmEnabled = providers.gradleProperty("crossbat.fcm").orElse("false").map { it == "true" }.get()
val firebaseResources: Map<String,String> = if(fcmEnabled) {
    val configPath = providers.environmentVariable("CROSSBAT_FIREBASE_CONFIG").orNull
        ?: error("FCM configuration file is required for official builds")
    val config = JsonSlurper().parse(file(configPath)) as Map<*,*>
    val project = config["project_info"] as Map<*,*>
    val clients = config["client"] as List<*>
    val client = clients.map { it as Map<*,*> }.singleOrNull {
        val info=it["client_info"] as Map<*,*>
        (info["android_client_info"] as Map<*,*>)["package_name"] == "net.ogatomo.crossbat"
    } ?: error("FCM config must contain exactly one CrossBat Android client")
    val info=client["client_info"] as Map<*,*>
    val keys=client["api_key"] as List<*>
    val apiKey=(keys.firstOrNull() as? Map<*,*>)?.get("current_key") as? String
    val values=mapOf("google_app_id" to info["mobilesdk_app_id"], "gcm_defaultSenderId" to project["project_number"],
        "google_api_key" to apiKey, "project_id" to project["project_id"])
    require(values.values.all { it is String && it.isNotBlank() && it.length < 256 }) { "Invalid Firebase configuration" }
    values.mapValues { it.value as String }
} else emptyMap()
android {
    namespace = "net.ogatomo.crossbat"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "net.ogatomo.crossbat"
        minSdk = 28
        targetSdk = 37
        versionCode = providers.gradleProperty("crossbat.releaseVersionCode").map(String::toInt).orElse(1003).get()
        versionName = providers.gradleProperty("crossbat.releaseVersion").orElse("0.1.3").get()
        firebaseResources.forEach { (name, value) -> resValue("string", name, value) }
    }
    buildFeatures { compose = true; aidl = true; buildConfig = true; resValues = fcmEnabled }
    sourceSets.getByName("main").kotlin.srcDir(if(fcmEnabled) "src/fcm/java" else "src/oss/java")
    if(fcmEnabled) {
        sourceSets.getByName("release").manifest.srcFile("src/fcm/AndroidManifest.xml")
        sourceSets.getByName("debug").manifest.srcFile("src/fcm/AndroidManifest.xml")
    }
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
    if(fcmEnabled) implementation("com.google.firebase:firebase-messaging:26.0.3")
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
    testImplementation("org.json:json:20240303")
}
