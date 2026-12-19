// SPDX-License-Identifier: GPL-3.0-or-later
plugins {
    alias(libs.plugins.android.application)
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
        versionCode = 3
        versionName = "0.3.0-sprint3"
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
            // APK de test : signé avec la clé de debug tant qu'il n'y a pas de clé de publication (sprint 6).
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources {
        localeFilters += listOf("fr", "en")
    }
}

dependencies {
    implementation(project(":dsp"))
    testImplementation(libs.junit)
}
