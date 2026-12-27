plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Só para o emulador: usa o nome de pacote do Nubank para o Sem Reels reagir a ele.
android {
    namespace = "bancofalso"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.nu.production"
        minSdk = 26
        targetSdk = 35
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
