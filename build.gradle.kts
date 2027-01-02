import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

plugins {
    id("com.android.application") version "8.13.0" apply false
    id("com.android.library") version "8.13.0" apply false
    id("org.jetbrains.kotlin.android") version "2.1.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.21" apply false
}

val tusiCompileSdk = 36
val tusiMinSdk = 26
val tusiTargetSdk = 34
val sharedResourceExcludes = setOf(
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

ext {
    set("tusiCompileSdk", tusiCompileSdk)
    set("tusiMinSdk", tusiMinSdk)
    set("tusiTargetSdk", tusiTargetSdk)
    set("orangeVersion", "0.5.0-alpha08")
    set("shizukuVersion", "13.1.5")
}

subprojects {
    plugins.withId("com.android.library") {
        extensions.configure<LibraryExtension> {
            compileSdk = tusiCompileSdk
            defaultConfig {
                minSdk = tusiMinSdk
            }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }
        }
    }

    plugins.withId("com.android.application") {
        extensions.configure<ApplicationExtension> {
            compileSdk = tusiCompileSdk
            defaultConfig {
                minSdk = tusiMinSdk
                targetSdk = tusiTargetSdk
            }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }
            dependenciesInfo {
                includeInApk = false
                includeInBundle = false
            }
            packaging {
                resources {
                    excludes += sharedResourceExcludes
                }
            }
        }
    }

    plugins.withId("org.jetbrains.kotlin.android") {
        extensions.configure<KotlinAndroidProjectExtension> {
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_17)
            }
        }
    }
}

tasks.register("verifyUnified") {
    group = "verification"
    description = "Run all unified unit tests and compile checks across online and assistant apps."
    dependsOn(
        ":core-iconkit:test",
        ":core-deploy:testDebugUnitTest",
        ":core-studio:testDebugUnitTest",
        ":app-assistant:testDebugUnitTest",
        ":app-online:compileDebugKotlin",
        ":app-assistant:compileDebugKotlin",
    )
}
