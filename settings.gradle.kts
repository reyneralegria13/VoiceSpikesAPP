pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Se realmente precisar de outro repositório, adicione aqui.
        // maven("https://jitpack.io")
    }
}

rootProject.name = "VoiceSpikesRefactored_PT"
include(":app")
