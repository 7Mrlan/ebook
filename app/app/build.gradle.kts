import java.util.Properties
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Signing identity is explicit and lives outside the checkout. A build must never
// silently generate a new key, since future updates must retain this certificate.
val productionSigning = Properties().apply {
    providers.environmentVariable("EREAD_SIGNING_PROPERTIES").orNull?.let { path ->
        file(path).inputStream().use { load(it) }
    }
}

android {
    namespace = "com.eyue.reader"
    compileSdk = 37
    ndkVersion = "27.1.12297006"
    defaultConfig {
        applicationId = "com.eyue.reader"
        minSdk = 28
        targetSdk = 37
        versionCode = providers.gradleProperty("releaseVersionCode").orNull?.toInt() ?: 46
        versionName = providers.gradleProperty("releaseVersionName").orNull ?: "2.0.5"
    }
    signingConfigs {
        if (productionSigning.isNotEmpty()) create("production") {
            storeFile = file(requireNotNull(productionSigning.getProperty("storeFile")))
            storePassword = requireNotNull(productionSigning.getProperty("storePassword"))
            keyAlias = requireNotNull(productionSigning.getProperty("keyAlias"))
            keyPassword = requireNotNull(productionSigning.getProperty("keyPassword"))
        }
    }
    buildTypes {
        release {
            // Unshrunk release dex carried ~36MB of debug info plus thousands of unused
            // icon classes; R8 with the conservative keeps in proguard-rules.pro removes
            // them without touching reflection-driven library surfaces.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            isDebuggable = false
            // Without production signing material, fall back to the debug key: an unsigned APK
            // (signingConfig = null) fails to install on-device with "packageInfo is null".
            signingConfig = signingConfigs.findByName("production") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    androidResources {
        // The UI is Chinese-only; the 87 locales come from androidx libraries and only
        // inflate resources.arsc. The app itself declares no values-<locale> dirs.
        localeFilters += listOf("zh")
        // foliate-js 以源码形式随 assets 打包，只需要剔掉开发期的 source map。
        ignoreAssetsPattern = "!.svn:!.git:*.map"
    }
    packaging {
        resources.excludes += setOf(
            "META-INF/DEPENDENCIES", "META-INF/LICENSE", "META-INF/LICENSE.txt", "META-INF/NOTICE", "META-INF/NOTICE.txt",
            // Post-quantum lookup tables (picnic/sike) that bcprov carries as classpath
            // resources. PDF decryption resolves classic JCE ciphers only, and the pqc
            // classes themselves stay in the dex — only this ~4MB of table data drops.
            "org/bouncycastle/pqc/**",
        )
    }
}

dependencies {
    implementation(project(":reader-engine"))
    implementation(project(":reader-mobi"))
    coreLibraryDesugaring(libs.desugar)
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.activity.activity.compose)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation(libs.androidx.lifecycle.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.lifecycle.viewmodel.compose)
    implementation(libs.androidx.exifinterface.exifinterface)
    implementation(libs.org.jetbrains.kotlinx.kotlinx.coroutines.android)
    implementation(libs.androidx.work.work.runtime.ktx)
    implementation(libs.com.squareup.okhttp3.okhttp)
    implementation(libs.com.tom.roush.pdfbox.android)
    debugImplementation("androidx.compose.ui:ui-tooling")
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
