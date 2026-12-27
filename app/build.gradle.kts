plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "id.onair.mobile"
    compileSdk = 36
    defaultConfig {
        applicationId = "id.onair.mobile"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "0.1.6"
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    val signingPath = System.getenv("ON_AIR_KEYSTORE_PATH")
    if (!signingPath.isNullOrBlank()) {
        signingConfigs { create("production") {
            storeFile = file(signingPath)
            storePassword = System.getenv("ON_AIR_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("ON_AIR_KEY_ALIAS")
            keyPassword = System.getenv("ON_AIR_KEY_PASSWORD")
        } }
    }
    buildTypes { release {
        isMinifyEnabled = false
        if (!signingPath.isNullOrBlank()) signingConfig = signingConfigs.getByName("production")
    } }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation("com.github.pedroSG94.RootEncoder:library:2.6.5")
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
}
