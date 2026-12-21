// SPDX-License-Identifier: GPL-3.0-or-later
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// Signing of the published version (D34): settings read from a file OUTSIDE the repository.
// Path: environment variable JUSTESON_KEYSTORE_PROPERTIES, otherwise ~/.justeson/keystore.properties.
// Keys: storeFile, storePassword, keyAlias, keyPassword. Without the file, the release is built unsigned,
// then signed by hand by Mathias with apksigner; F-Droid publishes this signed APK after checking
// that it is identical to its own build (D43). See docs/signature.md.
val keystorePropertiesFile: File = System.getenv("JUSTESON_KEYSTORE_PROPERTIES")?.takeIf { it.isNotBlank() }?.let(::File)
    ?: File(System.getProperty("user.home"), ".justeson/keystore.properties")
val keystoreProperties: Properties? = keystorePropertiesFile.takeIf { it.isFile }?.let { f ->
    Properties().also { p -> f.inputStream().use(p::load) }
}

android {
    namespace = "io.github.mpastilles.justeson"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "io.github.mpastilles.justeson"
        minSdk = 28
        targetSdk = 37
        versionCode = 100
        versionName = "1.0.0"
    }

    buildFeatures {
        buildConfig = true
    }

    // Reproducible build: no dependency metadata (signing block) in the APK or the bundle.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    signingConfigs {
        if (keystoreProperties != null) {
            create("release") {
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
            // Signed only if the properties file exists; never with the debug key.
            if (keystoreProperties != null) signingConfig = signingConfigs.getByName("release")
            vcsInfo {
                include = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources {
        // One entry per res/values-* folder (see AppLanguage.TAGS and D46).
        localeFilters += listOf(
            "en", "fr", "bg", "cs", "da", "de", "el", "es", "et", "fi", "ga", "hr", "hu", "it", "lt", "lv", "mt", "nl", "pl",
            "pt", "pt-rPT", "ro", "sk", "sl", "sv", "zh-rCN", "hi", "ar", "bn", "ru", "in", "ur", "ja", "mr", "vi", "te", "tr", "ta",
        )
        generateLocaleConfig = true
    }
}

dependencies {
    implementation(project(":dsp"))
    testImplementation(libs.junit)
}
