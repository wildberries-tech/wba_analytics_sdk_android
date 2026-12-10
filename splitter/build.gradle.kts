plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlinx.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.detekt)
    id("maven-publish")
}

detekt {
    buildUponDefaultConfig = true
    allRules = false
    config.setFrom("$rootDir/config/detekt/detekt.yml")
    baseline = file("detekt-baseline.xml")
    parallel = true
}

dependencies {
    detektPlugins(libs.detekt.formatting)

    api(libs.kotlinx.coroutines.core)
    api(libs.okhttp)
    implementation(libs.kotlin.coroutines.okhttp)
    implementation(libs.kotlinx.serialization.json)

    implementation(project(":deviceid"))

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.kotest.assertions.core)
    testImplementation(libs.mockwebserver)
    testRuntimeOnly(libs.junit.platform.launcher)
}

android {
    namespace = "ru.wildberries.pub.splitter"
    compileSdk = 35

    defaultConfig {
        minSdk = 23
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    testOptions {
        unitTests.all {
            it.useJUnitPlatform()
        }
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
        freeCompilerArgs.add("-Xexplicit-api=strict")
        // `enable`: real JVM default methods plus `$DefaultImpls` bridges for pre-compiled hosts.
        freeCompilerArgs.add("-jvm-default=enable")
    }
}

val schemaDir = File(projectDir, "schemas")

androidComponents {
    onVariants { variant ->
        variant.androidTest?.sources?.assets?.addStaticSourceDirectory(schemaDir.absolutePath)
    }
}

ksp {
    arg("room.schemaLocation", schemaDir.toString())
    arg("room.incremental", "true")
}

publishing {
    publications {
        register<MavenPublication>("release") {
            groupId = "ru.wildberries.pub"
            artifactId = "splitter"
            version = providers.gradleProperty("wb.splitter.version").get()

            afterEvaluate {
                from(components["release"])
            }
        }
    }

    repositories {
        maven {
            name = "public"
            url = uri("$rootDir/library/releases")
        }
    }
}
