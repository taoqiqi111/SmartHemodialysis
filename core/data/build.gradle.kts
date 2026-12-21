plugins {
    id("com.android.library")
    kotlin("android")
    alias(libs.plugins.serialization)
    id("com.google.devtools.ksp")
}

android {
    namespace = "cn.smarthemodialysis.data"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
    sourceSets["test"].assets.srcDir("schemas")
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    api(project(":core:domain"))
    implementation(libs.room.runtime)
    implementation(libs.sqlcipher)
    implementation(libs.serialization.json)
    ksp(libs.room.compiler)
    testImplementation(libs.room.testing)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
