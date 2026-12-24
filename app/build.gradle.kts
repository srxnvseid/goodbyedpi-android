plugins {
    alias(libs.plugins.android.application)
}

// Versioning: CI passes -PversionName=0.2.0 (from the git tag) and optionally
// -PversionCode. When versionCode is not given it is derived from the name so
// every release gets a strictly larger code (required for in-place updates):
//   major * 1_000_000 + minor * 10_000 + patch * 100 + channel
// channel = 99 for stable; alpha 0..29, beta 30..59, rc 60..89 for pre-releases.
// Keep in sync with update/SemVer.kt.
fun versionCodeFor(name: String): Int {
    val m = Regex("^(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?(?:-([0-9A-Za-z.-]+))?").find(name.removePrefix("v"))
        ?: return 1
    val major = m.groupValues[1].toInt()
    val minor = m.groupValues[2].ifEmpty { "0" }.toInt()
    val patch = m.groupValues[3].ifEmpty { "0" }.toInt()
    val pre = m.groupValues[4].lowercase()
    val channel = if (pre.isEmpty()) {
        99
    } else {
        val base = when {
            pre.startsWith("alpha") || pre.startsWith("a") -> 0
            pre.startsWith("beta") || pre.startsWith("b") -> 30
            pre.startsWith("rc") || pre.startsWith("pre") -> 60
            else -> 0
        }
        val num = Regex("(\\d+)").findAll(pre).lastOrNull()?.value?.toIntOrNull() ?: 0
        base + num.coerceIn(0, 29)
    }
    return major * 1_000_000 + minor * 10_000 + patch * 100 + channel
}

val appVersionName: String = (findProperty("versionName") as String?)?.removePrefix("v") ?: "0.7.0"
val appVersionCode: Int = (findProperty("versionCode") as String?)?.toIntOrNull() ?: versionCodeFor(appVersionName)

android {
    namespace = "io.github.srxnvseid.goodbyedpi"
    compileSdk = 35
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "io.github.srxnvseid.goodbyedpi"
        minSdk = 24
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
    }

    androidResources {
        // Libraries bring ~80 languages; the app has three.
        localeFilters += listOf("az", "en", "ru")
    }

    signingConfigs {
        // Shared development key (public, committed on purpose) so debug builds
        // and fallback CI builds keep one stable signature. Real releases use
        // the KEYSTORE_* secrets; see docs/OTA_SETUP.md.
        getByName("debug") {
            storeFile = rootProject.file("keystore/dev.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("release") {
            val keystorePath = System.getenv("KEYSTORE_FILE")
            if (!keystorePath.isNullOrBlank()) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (!System.getenv("KEYSTORE_FILE").isNullOrBlank()) {
                signingConfigs.getByName("release")
            } else {
                // No release key available: sign with the shared development key
                // so the APK still installs and can update in place.
                signingConfigs.getByName("debug")
            }
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.preference.ktx)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
