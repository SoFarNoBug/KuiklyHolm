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

    // 与 kmp-draco 对齐：无 iosX64（Intel Mac 模拟器非本波）
    iosArm64()
    iosSimulatorArm64()

    js(IR) {
        browser()
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
            }
        }
        val androidMain by getting {
            dependencies {
                // ADR 0017：KHR_draco → kmp-draco（local includeBuild 或 Maven）
                implementation("io.github.sofarnobug:kmp-draco:0.1.0")
            }
        }
        val iosArm64Main by getting
        val iosSimulatorArm64Main by getting
        val iosMain by creating {
            dependsOn(commonMain)
            iosArm64Main.dependsOn(this)
            iosSimulatorArm64Main.dependsOn(this)
            dependencies {
                // ADR 0017 / iOS Model：与 androidMain 同坐标
                implementation("io.github.sofarnobug:kmp-draco:0.1.0")
            }
        }
        val jsMain by getting {
            dependencies {
                // ADR 0020：H5 Draco → window.__kmpDraco
                implementation("io.github.sofarnobug:kmp-draco:0.1.0")
            }
        }
    }
}

android {
    namespace = "com.jlj.kuiklybase.holm.gltf"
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
    coordinates(groupId, "holm-gltf", project.version.toString())
    publishToMavenCentral(SonatypeHost.CENTRAL_PORTAL, automaticRelease = true)
    if (findProperty("skipSign") != "true" && System.getenv("SKIP_SIGN") != "1") {
        signAllPublications()
    }
    pom {
        name.set("holm-gltf")
        description.set("Optional minimal glTF/glb CPU parse for HolmModelContent (KHR_draco via kmp-draco)")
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
