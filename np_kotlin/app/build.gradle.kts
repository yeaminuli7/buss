plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.kotlinAndroid)
    alias(libs.plugins.kotlinCompose)
}

// --- Release signing -------------------------------------------------------
// A real release keystore can be supplied either via a gitignored
// `keystore.properties` in the project root (storeFile may be absolute or
// relative to the root project) or via RELEASE_* environment variables
// (set from GitHub Actions secrets in CI). When neither is present the
// release build falls back to the included debug.keystore, so
// `assembleRelease` always produces a signed, installable APK.
val releaseProps = java.util.Properties().apply {
    val propsFile = rootProject.file("keystore.properties")
    if (propsFile.exists()) propsFile.inputStream().use { load(it) }
}
fun releaseProp(name: String, env: String): String? =
    System.getenv(env) ?: releaseProps.getProperty(name)

val releaseStoreFile = releaseProp("storeFile", "RELEASE_STORE_FILE")
val releaseStorePassword = releaseProp("storePassword", "RELEASE_STORE_PASSWORD")
val releaseKeyAlias = releaseProp("keyAlias", "RELEASE_KEY_ALIAS")
val releaseKeyPassword = releaseProp("keyPassword", "RELEASE_KEY_PASSWORD")
val hasReleaseSigning = !releaseStoreFile.isNullOrBlank()
val releaseStorePath: String? = releaseStoreFile?.let { configuredPath ->
    val configuredFile = java.io.File(configuredPath)
    if (configuredFile.isAbsolute) {
        configuredFile.absolutePath
    } else {
        rootProject.file(configuredPath).absolutePath
    }
}

android {
    namespace = "com.npreplica.manager"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.npreplica.manager"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0-stage1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }

        // Everything user-facing is pure Kotlin/JVM + JNI hash core; no per-ABI .so
        // bloat beyond our own small native library.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                cppFlags += listOf("-O2", "-std=c++17")
                arguments += listOf("-DANDROID_STL=c++_static")
            }
        }
    }

    signingConfigs {
        create("debugStore") {
            storeFile = file("../debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (hasReleaseSigning) {
            create("release") {
                storeFile = java.io.File(releaseStorePath ?: "")
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }
    buildTypes {
        release {
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debugStore")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            signingConfig = signingConfigs.getByName("debugStore")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }
    packaging {
        resources {
            excludes += listOf(
                // org.smali 2.5.2 and com.android.tools.smali (apktool-lib runtime dep)
                // both ship these root properties; class packages do not collide.
                "baksmali.properties",
                "smali.properties",
                "META-INF/*.version",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/INDEX.LIST",
                "META-INF/io.netty.versions.properties"
            )
        }
        jniLibs {
            useLegacyPackaging = true
        }
    }
    ndkVersion = "27.0.12077973"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    // Icons: only the 16 used Material glyphs are vendored in ui/AppIcons.kt
    // (path data from material-icons-extended 1.7.5, Apache-2.0) — the full
    // icons-extended library is not shipped.
    implementation(libs.kotlinx.coroutines.android)


    // Stage-gated libraries stay declared in gradle/libs.versions.toml and are
    // wired in with their modules: Room/KSP, Navigation, DataStore, OkHttp
    // (network stage), PdfBox + iText (document stage), ZXing (QR stage),
    // apktool-lib (AXML stage), FFmpeg engine (media stage).

    // DEX / Smali engine
    implementation(libs.dexlib2)
    implementation(libs.baksmali)
    implementation(libs.smali)

    // APK signing (V1/V2/V3/V4) and verification
    implementation(libs.apksig)


    // Archives: ZIP / TAR / 7Z via commons-compress, RAR via junrar
    implementation(libs.commons.compress)
    implementation(libs.junrar)



    // Shizuku privileged file access (/Android/data, /Android/obb)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)


    debugImplementation(libs.androidx.compose.ui.tooling)
}
