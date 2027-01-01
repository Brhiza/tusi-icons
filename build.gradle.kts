import groovy.json.JsonSlurper
import java.io.File

plugins {
    id("com.android.application") version "8.13.0"
    id("org.jetbrains.kotlin.android") version "2.1.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.21"
}

val toastMode = providers.gradleProperty("toastMode").orElse("offline").get()
if (toastMode != "offline" && toastMode != "online") {
    throw GradleException("Unsupported toastMode: $toastMode (expected offline or online)")
}
val isOnline = toastMode == "online"

val onlineMeta: Map<String, Any> = if (isOnline) {
    @Suppress("UNCHECKED_CAST")
    JsonSlurper().parse(file("online/app.json")) as Map<String, Any>
} else {
    emptyMap()
}
val defaultAppId = if (isOnline) onlineMeta["package"] as String else "com.alice.toast"
val defaultVersionCode = if (isOnline) (onlineMeta["versionCode"] as Number).toInt() else 1
val defaultVersionName = if (isOnline) onlineMeta["versionName"] as String else "1.0.0"

val stageDir = file(providers.gradleProperty("toastStageDir").orElse(".gradle-stage").get())
val toastAppId = providers.gradleProperty("toastAppId").orElse(defaultAppId).get()
val toastVersionCode = providers.gradleProperty("toastVersionCode").orElse(defaultVersionCode.toString()).get().toInt()
val toastVersionName = providers.gradleProperty("toastVersionName").orElse(defaultVersionName).get()
val orangeVersion = "0.5.0-alpha04"

if (isOnline) {
    configurations.all {
        exclude(group = "androidx.profileinstaller")
    }
}

val onlineAssetsDir = layout.buildDirectory.dir("online-assets")
val stageOnlineAssets = tasks.register<Sync>("stageOnlineAssets") {
    description = "Stage canonical shared assets plus online-exclusive assets."
    into(onlineAssetsDir)
    from("assets") {
        include("backdrops/**", "overlays/**", "masks/**", "brand-colors.tsv", "glass-icon-tuning.tsv")
    }
    from("online/assets")
}

if (isOnline) {
    tasks.matching { it.name == "preBuild" }.configureEach {
        dependsOn(stageOnlineAssets)
    }
}

android {
    namespace = if (isOnline) "com.alice.tusi" else "com.alice.toast"
    compileSdk = 36

    defaultConfig {
        applicationId = toastAppId
        minSdk = 26
        targetSdk = 34
        versionCode = toastVersionCode
        versionName = toastVersionName

        if (isOnline) {
            ndk {
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            }
            androidResources {
                localeFilters += listOf("zh", "zh-rCN", "en")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = isOnline
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                if (isOnline) "online/proguard-rules.pro" else "proguard-rules.pro",
            )
            isShrinkResources = isOnline
            isCrunchPngs = isOnline
            signingConfig = null
            if (isOnline) {
                vcsInfo {
                    include = false
                }
            }
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/*.kotlin_module",
                "META-INF/*.version",
                "META-INF/com/android/build/gradle/app-metadata.properties",
                "META-INF/version-control-info.textproto",
                "kotlin-tooling-metadata.json",
                "kotlin/**/*.kotlin_builtins",
                "DebugProbesKt.bin",
            )
        }
    }

    sourceSets {
        if (isOnline) {
            getByName("main") {
                manifest.srcFile("online/AndroidManifest.xml")
                java.setSrcDirs(listOf("framework/src", "shared/src", "online/src/main/java", "online/src/main/kotlin"))
                res.setSrcDirs(listOf("online/res"))
                assets.setSrcDirs(listOf(onlineAssetsDir.get().asFile))
            }
            getByName("test") {
                java.setSrcDirs(listOf("online/src/test/kotlin"))
            }
        } else {
            getByName("main") {
                manifest.srcFile(File(stageDir, "AndroidManifest.xml"))
                java.setSrcDirs(listOf("framework/src", "shared/src", "online/src/main/kotlin", "src", File(stageDir, "gen")))
                res.setSrcDirs(listOf(File(stageDir, "res")))
                assets.setSrcDirs(listOf(File(stageDir, "assets"), file("online/assets")))
            }
        }
    }
}

dependencies {
    implementation("io.github.brhiza:orange-core:$orangeVersion")
    implementation("io.github.brhiza:orange-glass:$orangeVersion")
    implementation("io.github.brhiza:orange-ui:$orangeVersion")
    implementation("io.github.brhiza:orange-preference:$orangeVersion")
    implementation("io.github.brhiza:orange-navigation:$orangeVersion")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    if (isOnline) {
        testImplementation("junit:junit:4.13.2")
        testImplementation("org.json:json:20240303")
        testImplementation("org.bouncycastle:bcpkix-jdk15to18:1.87")
    }
}
