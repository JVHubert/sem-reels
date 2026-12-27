pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "sem-reels"
include(":app")

// Banco de mentira para o teste no emulador (emulador.yml). Nunca entra no APK publicado.
if (System.getenv("TESTE_EMULADOR") != null) include(":bancofalso")
