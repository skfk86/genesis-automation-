plugins {
    id("com.android.application")
}

// "واتساب تجريبي": a look-alike of WhatsApp used only by the phone scenario tests on an emulator.
// It installs under WhatsApp's own package name (com.whatsapp) and uses WhatsApp's view ids, so
// GENESIS drives it exactly as it drives the real app: search, open chat, type, send (the send
// button turns into a microphone after sending, like WhatsApp), click-to-chat links, and
// notifications with a reply box. Never shipped; real WhatsApp needs a real phone number.
android {
    namespace = "com.genesis.fixture.whatsapp"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.whatsapp"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "test-1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = false
    }
}
