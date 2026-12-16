import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    // Messagerie Internet (liaison UniChat) : réveil par Firebase Cloud Messaging.
    alias(libs.plugins.google.services)
}

// Identifiant client web Google du serveur UniChat (public) : la connexion Google l'exige comme audience du jeton.
val google = Properties().apply { rootProject.file("google.properties").inputStream().use { load(it) } }

android {
    namespace = "com.finday.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.finday.app"
        minSdk = 26
        targetSdk = 36
        // Numéro de construction de la CI : chaque version publiée est plus
        // récente que la précédente, ce qui permet la mise à jour intégrée.
        val construction = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = construction
        versionName = "1.0.$construction"
        vectorDrawables.useSupportLibrary = true
        // Nom affiché par Android (écran d'accueil, choix de l'application par défaut).
        manifestPlaceholders["appLabel"] = "Finday"
        buildConfigField("String", "GOOGLE_CLIENT_WEB", "\"" + google.getProperty("clientWeb") + "\"")
        // Seulement les architectures des téléphones : la bibliothèque de lecture
        // de texte embarque du code natif, inutile pour les émulateurs x86 (CDC 19).
        // Tests sur émulateur (CI) : -PfindayEmulateur ajoute x86_64, fournie par la
        // bibliothèque de lecture de texte. Sans ce drapeau, l'APK publiée reste
        // limitée aux téléphones et ne grossit pas.
        val abis = mutableListOf("arm64-v8a", "armeabi-v7a")
        if (providers.gradleProperty("findayEmulateur").isPresent) abis += "x86_64"
        ndk { abiFilters += abis }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Deux distributions : « direct » (APK de GitHub, mise à jour intégrée) et
    // « play » (Google Play, qui met lui-même l'application à jour et interdit
    // l'installation d'APK par l'application : REQUEST_INSTALL_PACKAGES retirée).
    flavorDimensions += "distribution"
    productFlavors {
        create("direct") {
            dimension = "distribution"
            buildConfigField("boolean", "MISE_A_JOUR_INTEGREE", "true")
            // Fenêtre système « Autoriser » pour le fonctionnement en arrière-plan (core/system/ArrierePlan.kt).
            buildConfigField("boolean", "DEMANDE_ARRIERE_PLAN", "true")
        }
        create("play") {
            dimension = "distribution"
            buildConfigField("boolean", "MISE_A_JOUR_INTEGREE", "false")
            buildConfigField("boolean", "DEMANDE_ARRIERE_PLAN", "false")
        }
    }

    signingConfigs {
        // Clé de test versionnée, donc publique : réservée aux constructions locales et
        // aux tests sur émulateur. Les APK distribués portent la clé de publication
        // (la CI échoue sans elle), sinon n'importe qui pourrait signer une fausse mise à jour.
        create("test") {
            storeFile = file("test.p12")
            storeType = "pkcs12"
            storePassword = "android"
            keyAlias = "finday"
            keyPassword = "android"
        }
        // Clé de publication : fournie par les secrets de la CI, jamais versionnée.
        val fichier = System.getenv("FINDAY_KEYSTORE_FILE")
        if (!fichier.isNullOrBlank()) {
            create("publication") {
                storeFile = file(fichier)
                storePassword = System.getenv("FINDAY_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("FINDAY_KEY_ALIAS")
                keyPassword = System.getenv("FINDAY_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".test"
            // Nom distinct : installées ensemble, les deux versions ne se confondent
            // plus dans le choix de l'application SMS ou Téléphone par défaut.
            manifestPlaceholders["appLabel"] = "Finday Test"
            versionNameSuffix = "-test"
            signingConfig = signingConfigs.findByName("publication") ?: signingConfigs.getByName("test")
            // Volontairement non débogable : en mode débogage, Compose
            // désactive des optimisations et le défilement saccade sur les
            // téléphones d'entrée de gamme (CDC 19), ce qui fausse les essais.
            isDebuggable = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("publication") ?: signingConfigs.getByName("test")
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
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

ksp {
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.coil.compose)
    implementation(libs.lottie.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.zxing.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.texte)

    // Messagerie Internet partagée avec UniChat : réseau, chiffrement de bout en bout, réveil.
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    // Connexion avec un compte Google (Credential Manager), comme dans UniChat.
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    // AuthorizationClient (Google Identity) : accès au dossier privé de Finday sur Drive pour la sauvegarde en ligne.
    implementation(libs.play.services.auth)
    implementation(libs.play.services.auth.api.phone)
    // Block Store : la clé de la sauvegarde en ligne suit le compte Google (transfert de téléphone, sauvegarde Google).
    implementation(libs.play.services.auth.blockstore)
    implementation(libs.googleid)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.bouncycastle)
    // Appels voix par Internet : libwebrtc précompilée (Apache-2.0), voix Opus en pair à pair.
    implementation(libs.stream.webrtc)
    // Sonnerie application fermée : appel autogéré déclaré à Android (Core-Telecom 1.0.1, stable ; la 1.1.0 dépend de Kotlin 2.2, ce projet est en 2.1).
    implementation(libs.androidx.core.telecom)

    testImplementation(libs.junit)

    // Tests instrumentés (émulateur, CI) : parcours clés de l'interface.
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
