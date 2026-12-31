import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// La clé de signature vit hors du dépôt : ~/.rustube-android/keystore.properties
val keyFile = File(System.getProperty("user.home"), ".rustube-android/keystore.properties")
val key = Properties().apply { if (keyFile.isFile) keyFile.inputStream().use { load(it) } }

android {
    namespace = "com.rustube.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "com.rustube.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "0.3.7"
    }

    signingConfigs {
        if (keyFile.isFile) {
            create("rustube") {
                storeFile = File(keyFile.parentFile, key.getProperty("storeFile"))
                storePassword = key.getProperty("storePassword")
                keyAlias = key.getProperty("keyAlias")
                keyPassword = key.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // Même clé pour les deux : Google reconnaît l'appli à l'empreinte de sa signature.
        val sign = signingConfigs.findByName("rustube")
        debug { if (sign != null) signingConfig = sign }
        release {
            isMinifyEnabled = false
            if (sign != null) signingConfig = sign
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures { compose = true }

    testOptions { unitTests.isIncludeAndroidResources = true }

    // Personne ne peut lancer lint ici avant la première vraie compilation : il ne doit pas bloquer l'APK.
    lint { checkReleaseBuilds = false }

    packaging {
        resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/INDEX.LIST", "META-INF/DEPENDENCIES")
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":net"))
    coreLibraryDesugaring(libs.desugar)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.core.ktx)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.work.runtime)
    implementation(libs.play.auth)
    implementation(libs.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)

    // dessine les écrans sans téléphone
    testImplementation(platform(libs.compose.bom))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("org.robolectric:robolectric:4.16")
}
