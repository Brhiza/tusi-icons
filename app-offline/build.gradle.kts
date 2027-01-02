import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val stageDirRaw = providers.gradleProperty("toastStageDir").orElse(".gradle-stage").get()
val stageDir = File(stageDirRaw).let { if (it.isAbsolute) it else rootProject.file(stageDirRaw) }
val toastAppId = providers.gradleProperty("toastAppId").orElse("com.alice.toast").get()
val toastVersionCode = providers.gradleProperty("toastVersionCode").orElse("1").get().toInt()
val toastVersionName = providers.gradleProperty("toastVersionName").orElse("1.0.0").get()
val stagedManifest = File(stageDir, "AndroidManifest.xml")

val offlineSrcDir = layout.buildDirectory.dir("offline-src")
val stageOfflineSrc = tasks.register<Sync>("stageOfflineSrc") {
    description = "Mirror offline host sources excluding PackWriter.java (provided by :core-studio)."
    into(offlineSrcDir)
    from(rootProject.file("src")) {
        exclude("com/alice/toast/PackWriter.java")
    }
}

tasks.matching { it.name == "preBuild" || it.name.startsWith("compile") }.configureEach {
    dependsOn(stageOfflineSrc)
}

android {
    namespace = "com.alice.toast"

    defaultConfig {
        applicationId = toastAppId
        versionCode = toastVersionCode
        versionName = toastVersionName
    }

    buildFeatures {
        compose = true
        buildConfig = false
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "../proguard-rules.pro",
            )
            isShrinkResources = false
            isCrunchPngs = false
            signingConfig = null
        }
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile(if (stagedManifest.isFile) stagedManifest else file("src/main/AndroidManifest.xml"))
            java.setSrcDirs(listOf(offlineSrcDir.get().asFile, File(stageDir, "gen")))
            res.setSrcDirs(listOf(File(stageDir, "res")))
            assets.setSrcDirs(listOf(File(stageDir, "assets"), rootProject.file("online/assets")))
        }
    }
}

dependencies {
    implementation(project(":core-studio"))
}
