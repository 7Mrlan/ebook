plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose)
}
android {
    namespace = "com.eyue.reader.engine"
    compileSdk = 37
    ndkVersion = "27.1.12297006"
    defaultConfig {
        minSdk = 28
        externalNativeBuild { cmake { arguments += "-DANDROID_STL=c++_static" } }
    }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    coreLibraryDesugaring(libs.desugar)
    api(platform(libs.compose.bom))
    api("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    api(libs.org.jetbrains.kotlinx.kotlinx.coroutines.android)
    implementation(libs.readium.shared)
    implementation(libs.readium.streamer)
    implementation(libs.readium.reflowable)
    implementation(libs.readium.fixed)
    implementation(libs.org.jsoup.jsoup)
    implementation(libs.androidx.exifinterface.exifinterface)
    implementation(libs.pdf.compose)
    implementation(libs.pdf.service)
}
