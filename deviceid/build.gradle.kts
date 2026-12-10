plugins {
    alias(libs.plugins.android.library)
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

    // Annotation-only dependency: must not leak into the published POM.
    compileOnly(libs.androidx.annotation)

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

android {
    namespace = "ru.wildberries.pub.analytics.device"
    compileSdk = 35

    defaultConfig {
        minSdk = 23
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

publishing {
    publications {
        register<MavenPublication>("release") {
            groupId = "ru.wildberries.pub"
            artifactId = "analytics-deviceid"
            version = providers.gradleProperty("wb.deviceid.version").get()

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
