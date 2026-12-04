plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "vn.sdevice.navscreen"
    compileSdk = 35

    defaultConfig {
        applicationId = "vn.sdevice.navscreen"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
    }
    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Bản đồ: SDK chính thức của VietMap (bản fork MapLibre, đọc được định dạng tile riêng của VietMap).
    // File AAR lấy từ github.com/vietmap-company/maps-sdk-android (bản 4.1.1), đặt trong app/libs. Route/Autocomplete/Place gọi REST trực tiếp.
    implementation(files("libs/VietmapGLAndroidSDK-4.1.1.aar"))
    // Thư viện mà AAR cần (AAR không tự khai báo phụ thuộc)
    implementation("com.mapbox.mapboxsdk:mapbox-sdk-geojson:5.8.0")
    implementation("com.mapbox.mapboxsdk:mapbox-sdk-turf:5.8.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("androidx.annotation:annotation:1.9.1")
    implementation("androidx.collection:collection:1.4.5")
    implementation("androidx.fragment:fragment:1.8.5")
    implementation("androidx.interpolator:interpolator:1.0.0")
}
