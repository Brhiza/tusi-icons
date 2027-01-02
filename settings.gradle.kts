pluginManagement {
    val useChinaMirror = System.getenv("CI") == null
    repositories {
        if (useChinaMirror) {
            maven { url = uri("https://maven.aliyun.com/repository/google") }
            maven { url = uri("https://maven.aliyun.com/repository/public") }
            maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
        }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    val useChinaMirror = System.getenv("CI") == null
    repositories {
        if (useChinaMirror) {
            maven { url = uri("https://maven.aliyun.com/repository/google") }
            maven { url = uri("https://maven.aliyun.com/repository/public") }
        }
        google()
        mavenCentral()
        maven { url = uri("https://brhiza.github.io/orange-ui/maven") }
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "tusi-icons"
include(
    ":core-iconkit",
    ":core-design",
    ":core-deploy",
    ":core-studio",
    ":app-online",
    ":app-offline",
    ":app-assistant",
)
