plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.alice.tusi.studio.core"

    buildFeatures {
        compose = true
    }

    sourceSets {
        getByName("main") {
            java.setSrcDirs(listOf("../shared/src", "../online/src/main/java", "../online/src/main/kotlin"))
        }
        getByName("test") {
            java.setSrcDirs(listOf("../online/src/test/kotlin"))
        }
    }
}

dependencies {
    api(project(":core-iconkit"))
    api(project(":core-design"))
    api(project(":core-deploy"))

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.bouncycastle:bcpkix-jdk15to18:1.87")
}

tasks.withType<Test>().configureEach {
    workingDir = rootProject.projectDir
}
