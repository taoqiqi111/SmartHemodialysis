import java.io.File
import java.net.URI
import java.net.HttpURLConnection
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption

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
        versionCode = System.getenv("ANDROID_VERSION_CODE")?.toIntOrNull() ?: 127
        versionName = "0.2.7-online-preview"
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
    buildFeatures { compose = true }
    sourceSets.getByName("main").assets.srcDir(project.layout.buildDirectory.dir("generated/paddleOcrAssets"))
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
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
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.21.1")
    implementation("org.opencv:opencv:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.mlkit:translate:17.0.3")
    testImplementation("junit:junit:4.13.2")
}


// Fetch public, pinned model files on a future build; no patient data leaves the phone.
val paddleAssets = layout.buildDirectory.dir("generated/paddleOcrAssets")
val preparePaddleOcrModels by tasks.registering {
    val models = listOf(
        Triple("models/det/inference.onnx",
            "https://huggingface.co/PaddlePaddle/PP-OCRv6_small_det_onnx/resolve/5994b4f1a827310b6d38f6b13716af6381847be0/inference.onnx",
            "d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e"),
        Triple("models/rec/inference.onnx",
            "https://huggingface.co/PaddlePaddle/PP-OCRv6_small_rec_onnx/resolve/3d2d345e6a299891174f1397a72cdd81331359c7/inference.onnx",
            "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634"),
        Triple("models/rec/inference.yml",
            "https://huggingface.co/PaddlePaddle/PP-OCRv6_small_rec_onnx/resolve/35200ec2acf6562260fa500e3262f5ea11f33642/inference.yml","")
    )
    inputs.property("modelSources",models.map{it.toString()})
    outputs.dir(paddleAssets)
    doLast {
        fun valid(file:File,expected:String):Boolean{
            if(!file.isFile)return false
            if(expected.isEmpty())return file.length() in 1000L..2_000_000L&&file.readText().contains("character_dict:")&&file.readText().contains("PP-OCRv6_small_rec")
            if(file.length() !in 1_000_000L..60_000_000L)return false
            val digest=MessageDigest.getInstance("SHA-256")
            file.inputStream().use{input->val b=ByteArray(65536);while(true){val n=input.read(b);if(n<0)break;digest.update(b,0,n)}}
            return digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}==expected
        }
        for((name,url,hash) in models){
            val target=paddleAssets.get().file(name).asFile
            if(valid(target,hash))continue
            target.parentFile.mkdirs()
            val temp=File(target.parentFile,target.name+".part")
            try{
                val c=URI(url).toURL().openConnection() as HttpURLConnection
                try{
                    c.connectTimeout=30000;c.readTimeout=60000;c.instanceFollowRedirects=true
                    require(c.responseCode==200&&c.url.protocol=="https"){"Failed to obtain official OCR model: "+name}
                    c.inputStream.use{input->temp.outputStream().use{output->
                        val b=ByteArray(65536);var total=0L
                        while(true){val n=input.read(b);if(n<0)break;total+=n;require(total<=60_000_000L);output.write(b,0,n)}
                    }}
                }finally{c.disconnect()}
                require(valid(temp,hash)){"OCR model verification failed: "+name}
                Files.move(temp.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING)
            }finally{temp.delete()}
        }
    }
}
tasks.named("preBuild").configure{dependsOn(preparePaddleOcrModels)}
