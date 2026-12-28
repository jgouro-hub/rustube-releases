pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
        // NewPipeExtractor n'est publié que là.
        maven("https://jitpack.io") {
            content { includeGroupByRegex("com\\.github\\.(teamnewpipe|TeamNewPipe)") }
        }
    }
}
rootProject.name = "rustube-android"
include(":core", ":net", ":app")
