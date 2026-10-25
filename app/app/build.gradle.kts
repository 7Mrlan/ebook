import java.util.Properties
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The upstream bridge waits for every chapter image before enabling navigation. Patch only its
// readiness trigger; the exact upstream digest makes a Toolkit update require a deliberate review.
abstract class PrepareReadiumFirstLayout : DefaultTask() {
    @get:InputFile
    abstract val upstreamArchive: RegularFileProperty
    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val assetPath: String = "readium/navigator/web/internals/generated/reflowable-injectable-script.js"
        val bytes: ByteArray = ZipFile(upstreamArchive.get().asFile).use { archive ->
            archive.getInputStream(requireNotNull(archive.getEntry("assets/$assetPath"))).use { it.readBytes() }
        }
        val digest: String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        check(digest == "ba763a4ecfb71d53a6ff2874e07d4076e6ff7360e32d8fe001023fa4090fc044") {
            "Readium first-layout bridge changed; review its readiness and position-restoration contracts before upgrading"
        }
        val original: String = bytes.toString(Charsets.UTF_8)
        val needle: String = "window.addEventListener(\"load\",(t=>{"
        check(original.windowed(needle.length).count { it == needle } == 1)
        val readiness: String = """
            document.addEventListener("DOMContentLoaded",(async t=>{
              await new Promise(requestAnimationFrame);
              await Promise.all([document.fonts.ready,...Array.from(document.images,i=>
                i.complete || i.hasAttribute('data-eread-intrinsic') ? Promise.resolve() :
                new Promise(r=>{i.addEventListener('load',r,{once:true});i.addEventListener('error',r,{once:true});}))]);
        """.trimIndent()
        val target: File = outputDirectory.get().file(assetPath).asFile
        check(target.parentFile.mkdirs() || target.parentFile.isDirectory)
        target.writeText(original.replace(needle, readiness))
    }
}
val readiumFirstLayout: Configuration = configurations.create("readiumFirstLayout") { isTransitive = false }
val prepareReadiumFirstLayout: TaskProvider<PrepareReadiumFirstLayout> = tasks.register<PrepareReadiumFirstLayout>("prepareReadiumFirstLayout") {
    upstreamArchive.set(layout.file(readiumFirstLayout.elements.map { it.single().asFile }))
    outputDirectory.set(layout.buildDirectory.dir("generated/first-layout-assets"))
}
androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(prepareReadiumFirstLayout, PrepareReadiumFirstLayout::outputDirectory)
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
        versionName = providers.gradleProperty("releaseVersionName").orNull ?: "2.0.3"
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
    add(readiumFirstLayout.name, "org.readium.kotlin-toolkit:readium-navigator-web-internals:${libs.versions.readium.get()}")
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
