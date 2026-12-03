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

rootProject.name = "soscore"

include(":app")
include(":core:model")
include(":core:musicxml")
include(":core:layout")
include(":core:render")
include(":core:editing")
include(":core:playback")
include(":benchmark")
