plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val shizukuVersion = rootProject.extra["shizukuVersion"] as String

android {
    namespace = "com.alice.toast.assistant"

    defaultConfig {
        applicationId = "com.alice.toast.assistant"
        versionCode = 22
        versionName = "1.0.2"

        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }

    signingConfigs {
        create("release") {
            val storePath = (project.findProperty("RELEASE_STORE_FILE") as String?) ?: System.getenv("RELEASE_STORE_FILE")
            val storePwd = (project.findProperty("RELEASE_STORE_PASSWORD") as String?) ?: System.getenv("RELEASE_STORE_PASSWORD")
            val keyAliasValue = (project.findProperty("RELEASE_KEY_ALIAS") as String?) ?: System.getenv("RELEASE_KEY_ALIAS")
            val keyPwd = (project.findProperty("RELEASE_KEY_PASSWORD") as String?) ?: System.getenv("RELEASE_KEY_PASSWORD")
            if (!storePath.isNullOrBlank() && !storePwd.isNullOrBlank() && !keyAliasValue.isNullOrBlank() && !keyPwd.isNullOrBlank()) {
                val f = file(storePath)
                if (f.isFile) {
                    storeFile = f
                    storePassword = storePwd
                    keyAlias = keyAliasValue
                    keyPassword = keyPwd
                }
            }
        }
    }

    buildTypes {
        getByName("release") {
            val releaseSigning = signingConfigs.getByName("release")
            if (releaseSigning.storeFile != null) {
                signingConfig = releaseSigning
            }
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            isShrinkResources = true
        }
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
            )
        }
    }
}

dependencies {
    implementation(project(":core-iconkit"))
    implementation(project(":core-design"))
    implementation(project(":core-deploy"))

    // Shizuku official Binder UserService API
    implementation("dev.rikka.shizuku:api:$shizukuVersion")
    implementation("dev.rikka.shizuku:provider:$shizukuVersion")

    // Built-in Android 11+ wireless ADB pairing & SYNC client
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    implementation("org.bouncycastle:bcpkix-jdk15to18:1.87")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
