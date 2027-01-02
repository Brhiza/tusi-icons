plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val orangeVersion = rootProject.extra["orangeVersion"] as String

android {
    namespace = "com.alice.tusi.design"

    buildFeatures {
        compose = true
    }
}

dependencies {
    api("io.github.brhiza:orange-core:$orangeVersion")
    api("io.github.brhiza:orange-glass:$orangeVersion")
    api("io.github.brhiza:orange-ui:$orangeVersion")
    api("io.github.brhiza:orange-preference:$orangeVersion")
    api("io.github.brhiza:orange-navigation:$orangeVersion")
    api("androidx.activity:activity-compose:1.10.1")
    api("androidx.core:core-ktx:1.15.0")
    api(platform("androidx.compose:compose-bom:2025.02.00"))
    api("androidx.compose.ui:ui")
    api("androidx.compose.foundation:foundation")
    api("androidx.compose.animation:animation")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
