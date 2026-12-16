plugins {
    `kotlin-dsl`
}

group = "id.co.alphanusa.perisaipilot.buildlogic"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    compileOnly(libs.android.gradle.plugin)
    compileOnly(libs.kotlin.gradle.plugin)
    compileOnly(libs.kotlin.compose.compiler.gradle.plugin)
    compileOnly(libs.ksp.gradle.plugin)
    compileOnly(libs.hilt.gradle.plugin)
    compileOnly(libs.spotless.gradle.plugin)
}

gradlePlugin {
    plugins {
        register("jvmLibrary") {
            id = "pilot.jvm.library"
            implementationClass = "pilot.JvmLibraryConventionPlugin"
        }
        register("androidLibrary") {
            id = "pilot.android.library"
            implementationClass = "pilot.AndroidLibraryConventionPlugin"
        }
        register("androidApplication") {
            id = "pilot.android.application"
            implementationClass = "pilot.AndroidApplicationConventionPlugin"
        }
        register("androidCompose") {
            id = "pilot.android.compose"
            implementationClass = "pilot.AndroidComposeConventionPlugin"
        }
        register("androidHilt") {
            id = "pilot.android.hilt"
            implementationClass = "pilot.AndroidHiltConventionPlugin"
        }
        register("androidFeature") {
            id = "pilot.android.feature"
            implementationClass = "pilot.AndroidFeatureConventionPlugin"
        }
    }
}
