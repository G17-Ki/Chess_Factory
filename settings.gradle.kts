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

rootProject.name = "YiJie"

include(":core-xiangqi")
include(":engine-uci")
include(":core-training")
include(":engine-pikafish")
include(":core-data")
include(":app")
include(":tools:data_pipeline")
