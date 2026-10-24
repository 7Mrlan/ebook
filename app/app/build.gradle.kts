import java.util.Properties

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
    defaultConfig {
        applicationId = "com.eyue.reader"
        minSdk = 28
        targetSdk = 37
        versionCode = providers.gradleProperty("releaseVersionCode").orNull?.toInt() ?: 46
        versionName = providers.gradleProperty("releaseVersionName").orNull ?: "2.0.3"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
            signingConfig = signingConfigs.findByName("production")
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    sourceSets.getByName("test").kotlin.directories.add("src/testShared/java")
    sourceSets.getByName("androidTest").kotlin.directories.add("src/testShared/java")
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
            it.systemProperty("maven.repo.local", rootProject.file(".tools/robolectric-m2").absolutePath)
            it.jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED", "--add-opens=java.base/java.util=ALL-UNNAMED",
                "--add-opens=java.base/java.io=ALL-UNNAMED", "--add-opens=java.base/java.net=ALL-UNNAMED",
                "--add-opens=java.base/java.security=ALL-UNNAMED", "--add-opens=java.base/java.text=ALL-UNNAMED",
                "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED", "--add-opens=java.desktop/java.awt.font=ALL-UNNAMED",
                "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED")
        }
    }
    androidResources {
        // The UI is Chinese-only; the 87 locales come from androidx libraries and only
        // inflate resources.arsc. The app itself declares no values-<locale> dirs.
        localeFilters += listOf("zh")
        // Readium's navigator assets ship development source maps that no runtime path
        // reads. packaging.resources.excludes does not reach AAR assets, so this must
        // go through aapt's ignore pattern (verified against the merged asset list).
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
    testImplementation(libs.junit.junit)
    testImplementation(libs.org.robolectric.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.espresso.core)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
