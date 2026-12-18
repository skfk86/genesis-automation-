plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.genesis.app"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.genesis.app"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 46
        versionName = "0.30.0-calm"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // One stable signature for every build, so a new version installs over the old one
    // (keeping the accessibility permission) instead of needing an uninstall. The key comes
    // from CI secrets; without them the build falls back to the machine's debug key.
    val keystorePath = System.getenv("GENESIS_KEYSTORE_FILE")
    val stableSigning = keystorePath != null && file(keystorePath).exists()
    signingConfigs {
        if (stableSigning) {
            create("genesis") {
                storeFile = file(keystorePath!!)
                storePassword = System.getenv("GENESIS_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("GENESIS_KEY_ALIAS")
                keyPassword = System.getenv("GENESIS_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            if (stableSigning) signingConfig = signingConfigs.getByName("genesis")
        }
        // What people install: not debuggable (a computer on USB cannot read the app's files), signed with
        // the stable key. Shrinking stays off for now: the emulator tests run the debug build, and R8 could
        // strip classes found by reflection (serialization) in ways only a phone would reveal.
        release {
            signingConfig = if (stableSigning) signingConfigs.getByName("genesis") else signingConfigs.getByName("debug")
            isDebuggable = false
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/INDEX.LIST",
                "/META-INF/*.kotlin_module",
                "/META-INF/versions/**",
            )
        }
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(project(":automation:ui"))
    implementation(project(":extensions"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.anthropic.java)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.kotlin.test)
}
