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

rootProject.name = "map-app"

include(
    ":app",
    ":core:model",
    ":core:data",
    ":core:designsystem",
    ":core:map",
    ":feature:routes",
    ":feature:map",
    ":feature:settings",
)

project(":app").projectDir = file("apps/android/app")
project(":core:model").projectDir = file("apps/android/core/model")
project(":core:data").projectDir = file("apps/android/core/data")
project(":core:designsystem").projectDir = file("apps/android/core/designsystem")
project(":core:map").projectDir = file("apps/android/core/map")
project(":feature:routes").projectDir = file("apps/android/feature/routes")
project(":feature:map").projectDir = file("apps/android/feature/map")
project(":feature:settings").projectDir = file("apps/android/feature/settings")
