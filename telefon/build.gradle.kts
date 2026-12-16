plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

/** «Q07 Telefon»: telefondakı bildirişləri Bluetooth ilə Q07 Launcher-ə ötürən köməkçi */
android {
    namespace = "az.q07.telefon"
    compileSdk = 34
    defaultConfig {
        applicationId = "az.q07.telefon"
        minSdk = 29
        targetSdk = 34
        versionCode = 3
        versionName = "1.2"
    }
    sourceSets.getByName("main").java.srcDir("../link")

    val ksPath: String? = System.getenv("Q07_KEYSTORE")
    signingConfigs {
        if (ksPath != null) create("q07") {
            storeFile = file(ksPath)
            storePassword = System.getenv("Q07_KS_PASS")
            keyAlias = "q07"
            keyPassword = System.getenv("Q07_KS_PASS")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName(if (ksPath != null) "q07" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint { abortOnError = false; checkReleaseBuilds = false }
}
