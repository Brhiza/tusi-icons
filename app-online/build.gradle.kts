import groovy.json.JsonSlurper

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

@Suppress("UNCHECKED_CAST")
val onlineMeta: Map<String, Any> = JsonSlurper().parse(rootProject.file("online/app.json")) as Map<String, Any>
val toastAppId = providers.gradleProperty("toastAppId").orElse(onlineMeta["package"] as String).get()
val toastVersionCode = providers.gradleProperty("toastVersionCode").orElse((onlineMeta["versionCode"] as Number).toInt().toString()).get().toInt()
val toastVersionName = providers.gradleProperty("toastVersionName").orElse(onlineMeta["versionName"] as String).get()

configurations.all {
    exclude(group = "androidx.profileinstaller")
}

val onlineAssetsDir = layout.buildDirectory.dir("online-assets")
val stageOnlineAssets = tasks.register<Sync>("stageOnlineAssets") {
    description = "Stage canonical shared assets plus online-exclusive assets."
    into(onlineAssetsDir)
    from(rootProject.file("assets")) {
        include("backdrops/**", "overlays/**", "masks/**", "brand-colors.tsv", "glass-icon-tuning.tsv")
    }
    from(rootProject.file("online/assets"))
}

tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(stageOnlineAssets)
}

android {
    namespace = "com.alice.tusi"

    defaultConfig {
        applicationId = toastAppId
        versionCode = toastVersionCode
        versionName = toastVersionName

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
        androidResources {
            localeFilters += listOf("zh", "zh-rCN", "en")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "../online/proguard-rules.pro",
            )
            isShrinkResources = true
            isCrunchPngs = true
            signingConfig = null
            vcsInfo {
                include = false
            }
        }
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile("../online/AndroidManifest.xml")
            java.setSrcDirs(listOf("src/main/kotlin"))
            res.setSrcDirs(listOf("../online/res"))
            assets.setSrcDirs(listOf(onlineAssetsDir.get().asFile))
        }
    }
}

dependencies {
    implementation(project(":core-studio"))
}
