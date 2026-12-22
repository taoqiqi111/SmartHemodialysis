plugins {
    id("com.android.application") version "8.13.2"
    id("org.jetbrains.kotlin.android") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.0.21"
    id("com.google.devtools.ksp") version "2.0.21-1.0.28"
}
android {
    namespace = "cn.hemo.desk"
    compileSdk = 37
    defaultConfig {
        applicationId = "cn.hemo.desk.online"
        minSdk = 37
        targetSdk = 37
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        versionCode = System.getenv("ANDROID_VERSION_CODE")?.toIntOrNull() ?: 134
        versionName = "0.3.4-online-preview"
    }
    val ksPath = System.getenv("ANDROID_KEYSTORE_PATH")
    val ksPass = System.getenv("ANDROID_KEYSTORE_PASSWORD")
    val kAlias = System.getenv("ANDROID_KEY_ALIAS")
    val kPass = System.getenv("ANDROID_KEY_PASSWORD")
    val hasSigning = !ksPath.isNullOrBlank() && file(ksPath).exists() &&
        !ksPass.isNullOrBlank() && !kAlias.isNullOrBlank() && !kPass.isNullOrBlank()
    signingConfigs {
        if (hasSigning) {
            create("persistent") {
                storeFile = file(ksPath)
                storePassword = ksPass
                keyAlias = kAlias
                keyPassword = kPass
                if (ksPath.endsWith(".p12", ignoreCase = true) || ksPath.endsWith(".pfx", ignoreCase = true)) {
                    storeType = "PKCS12"
                }
            }
        }
    }
    buildTypes {
        getByName("debug") {
            if (hasSigning) {
                signingConfig = signingConfigs.getByName("persistent")
            }
        }
    }
    packaging { jniLibs { useLegacyPackaging = false } }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.room:room-runtime:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    implementation("org.opencv:opencv:4.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
}
