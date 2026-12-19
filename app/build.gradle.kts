// SPDX-License-Identifier: GPL-3.0-or-later
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// Signature de la version publiée (D34) : paramètres lus dans un fichier HORS du dépôt.
// Chemin : variable d'environnement JUSTESON_KEYSTORE_PROPERTIES, sinon ~/.justeson/keystore.properties.
// Clés : storeFile, storePassword, keyAlias, keyPassword. Sans fichier, la release est construite non signée
// (F-Droid la signe lui-même). Voir docs/signature.md.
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

    // Construction reproductible : pas de métadonnées de dépendances (bloc de signature) dans l'APK ni le bundle.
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
        // V1.1 en développement : identifiant distinct, pour s’installer à côté de la V1 publiée (D38).
        debug {
            applicationIdSuffix = ".v11dev"
        }
        release {
            optimization {
                enable = true
            }
            // Signée seulement si le fichier de propriétés existe ; jamais avec la clé de debug.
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
        localeFilters += listOf("fr", "en")
    }
}

dependencies {
    implementation(project(":dsp"))
    testImplementation(libs.junit)
}
