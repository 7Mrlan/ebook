import java.util.Properties
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

abstract class CompileOpenCcTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceDirectory: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val compilerScript: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:javax.inject.Inject
    abstract val execOperations: org.gradle.process.ExecOperations

    @TaskAction
    fun compile() {
        execOperations.exec {
            commandLine("python3", compilerScript.get().asFile.absolutePath,
                "--source-dir", sourceDirectory.get().asFile.absolutePath,
                "--output-dir", outputDirectory.get().asFile.absolutePath)
        }
    }
}

val compileOpenCc = tasks.register<CompileOpenCcTask>("compileOpenCc") {
    sourceDirectory.set(layout.projectDirectory.dir("src/main/assets/opencc"))
    compilerScript.set(rootProject.layout.projectDirectory.file("../scripts/compile-opencc.py"))
    outputDirectory.set(layout.buildDirectory.dir("generated/openccAssets"))
}

androidComponents {
    onVariants { variant ->
        // Generated-source registration makes every variant's asset merge depend on compilation.
        // Raw source tables stay in Git; only compiled dictionaries and NOTICE ship in the APK.
        variant.sources.assets?.addGeneratedSourceDirectory(compileOpenCc) { it.outputDirectory }
    }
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
        applicationId = "com.luoshu.reader"
        minSdk = 28
        targetSdk = 37
        versionCode = providers.gradleProperty("releaseVersionCode").orNull?.toInt() ?: 46
        versionName = providers.gradleProperty("releaseVersionName").orNull ?: "4.2.0"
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
        // Keep foliate sources, omit source maps and raw OpenCC tables replaced by generated JSON.
        ignoreAssetsPattern = "!.svn:!.git:*.map:STCharacters.txt:STPhrases.txt:TSCharacters.txt:TSPhrases.txt"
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
    // Shizuku lets an update install silently through the ADB shell identity the user granted;
    // without it the app falls back to the system installer confirmation.
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
