import com.vanniktech.maven.publish.SonatypeHost

plugins {
    kotlin("multiplatform")
    id("com.android.library")
    id("com.vanniktech.maven.publish")
}

val mavenVersion: String = findProperty("mavenVersion") as? String
    ?: findProperty("MAVEN_VERSION") as? String
    ?: "1.0.0-2.31.0"
val groupId: String = findProperty("groupId") as? String
    ?: findProperty("GROUP_ID") as? String
    ?: "io.github.sofarnobug"

group = groupId
version = mavenVersion

kotlin {
    androidTarget {
        compilations.all {
            kotlinOptions {
                jvmTarget = "1.8"
            }
        }
        publishLibraryVariants("release")
    }

    js(IR) {
        browser()
    }

    iosX64()
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        val commonMain by getting {
            dependencies {
                api(project(":holm-core"))
            }
        }
        val androidMain by getting {
            dependencies {
                api("io.github.sofarnobug:kmp-wgpu:0.1.0")
                api("io.github.sofarnobug:kmp-wgpu-surface:0.1.0")
            }
        }
        val jsMain by getting {
            dependencies {
                api("io.github.sofarnobug:kmp-wgpu:0.1.0")
                api("io.github.sofarnobug:kmp-wgpu-surface:0.1.0")
                implementation("com.tencent.kuikly-open.core-render-web:base:${Version.getKuiklyVersion()}")
            }
        }
        val iosX64Main by getting
        val iosArm64Main by getting
        val iosSimulatorArm64Main by getting
        val iosMain by creating {
            dependsOn(commonMain)
            dependencies {
                api("io.github.sofarnobug:kmp-wgpu:0.1.0")
                api("io.github.sofarnobug:kmp-wgpu-surface:0.1.0")
            }
            iosX64Main.dependsOn(this)
            iosArm64Main.dependsOn(this)
            iosSimulatorArm64Main.dependsOn(this)
        }
    }
}

android {
    namespace = "com.jlj.kuiklybase.holm.renderer.wgpu"
    compileSdk {
        version = release(37) {
            minorApiLevel = 0
        }
    }
    buildToolsVersion = "36.0.0"
    defaultConfig {
        minSdk = 21
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}

mavenPublishing {
    coordinates(groupId, "holm-renderer-wgpu", project.version.toString())
    publishToMavenCentral(SonatypeHost.CENTRAL_PORTAL, automaticRelease = true)
    if (findProperty("skipSign") != "true" && System.getenv("SKIP_SIGN") != "1") {
        signAllPublications()
    }
    pom {
        name.set("holm-renderer-wgpu")
        description.set("Holm wgpu Provider / island Present thin adapter (depends on kmp-wgpu)")
        url.set("https://github.com/SoFarNoBug/KuiklyHolm")
        licenses {
            license {
                name.set("MIT")
                url.set("https://opensource.org/licenses/MIT")
            }
        }
        developers {
            developer {
                id.set("sofarnobug")
                name.set("SoFarNoBug")
            }
        }
        scm {
            url.set("https://github.com/SoFarNoBug/KuiklyHolm")
            connection.set("scm:git:git://github.com/SoFarNoBug/KuiklyHolm.git")
            developerConnection.set("scm:git:ssh://git@github.com/SoFarNoBug/KuiklyHolm.git")
        }
    }
}
