plugins { alias(libs.plugins.android.library) }

android {
    namespace = "com.eyue.reader.mobi"
    compileSdk = 37
    ndkVersion = "27.1.12297006"
    defaultConfig {
        minSdk = 28
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86") }
        externalNativeBuild { cmake { arguments += "-DANDROID_STL=c++_static" } }
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(libs.org.jsoup.jsoup)
    coreLibraryDesugaring(libs.desugar)
}
