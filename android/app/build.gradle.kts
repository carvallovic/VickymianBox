import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

fun readRootPackageVersion(): String {
    val pkgFile = rootProject.file("../package.json")
    if (!pkgFile.exists()) return "1.0.0"
    val match = Regex(""""version"\s*:\s*"([^"]+)"""").find(pkgFile.readText(Charsets.UTF_8))
    return match?.groupValues?.getOrNull(1) ?: "1.0.0"
}

fun computeVersionCode(versionName: String): Int {
    val parts = versionName.split("-", limit = 2)[0].split(".").mapNotNull { it.toIntOrNull() }
    val major = parts.getOrElse(0) { 1 }
    val minor = parts.getOrElse(1) { 0 }
    val patch = parts.getOrElse(2) { 0 }
    return (major * 10000) + (minor * 100) + patch
}

val appVersionName = readRootPackageVersion()
val appVersionCode = computeVersionCode(appVersionName)
val includeX86ForEmulator = (project.findProperty("includeX86ForEmulator") as? String)?.toBoolean() == true

android {
    namespace = "com.vickymianbox.rommanager"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.vickymianbox.app"
        minSdk = 26
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName

        ndk {
            // Release siempre estrictamente arm64-v8a; x86_64 solo opcional en debug para AVD local
            abiFilters += listOf("arm64-v8a")
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        val ksPath = System.getenv("VICKYMIAN_KEYSTORE_PATH")
        val ksPass = System.getenv("VICKYMIAN_KEYSTORE_PASSWORD")
        val keyAliasEnv = System.getenv("VICKYMIAN_KEY_ALIAS")
        val keyPassEnv = System.getenv("VICKYMIAN_KEY_PASSWORD")
        if (!ksPath.isNullOrBlank() && File(ksPath).exists() && !ksPass.isNullOrBlank()) {
            create("release") {
                storeFile = File(ksPath)
                storePassword = ksPass
                keyAlias = keyAliasEnv ?: "vickymianbox_app"
                keyPassword = keyPassEnv ?: ksPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            if (includeX86ForEmulator) {
                ndk {
                    abiFilters += listOf("x86_64")
                }
            }
        }
    }

    androidResources {
        // Mantiene catalogs.vmb sin compresión ZIP para permitir acceso aleatorio instantáneo por consola
        noCompress += listOf("vmb")
    }

    sourceSets {
        getByName("main") {
            // Incluye config/systems-runtime.json compartido entre Android y Windows
            assets.srcDir(rootProject.file("../config"))
            java.srcDir(layout.buildDirectory.dir("generated/source/vaultFallback/main"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += listOf("/META-INF/{AL2.0,LGPL2.1}")
        }
        jniLibs {
            useLegacyPackaging = true
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.fragment:fragment:1.8.5")
    implementation("androidx.documentfile:documentfile:1.0.1")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.firebase:firebase-auth:23.2.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    implementation("com.nimbusds:nimbus-jose-jwt:9.40")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.brotli:dec:0.1.2")

    // Motor Libretro nativo parcheado localmente (aislamiento de estado OpenGL ES 3.0 para Flycast/Citra)
    implementation(project(":libretrodroid"))

    // Extractor .zip / .7z puro en JVM (LZMA/LZMA2 vía XZ) y .rar (RAR4/RAR5) nativo vía libarchive
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")
    implementation("me.zhanghai.android.libarchive:library:1.1.6")

    // BitTorrent nativo (libtorrent C++) exclusivamente para arm64-v8a (y x86_64 solo si includeX86ForEmulator=true)
    implementation("org.libtorrent4j:libtorrent4j:2.1.0-38")
    implementation("org.libtorrent4j:libtorrent4j-android-arm64:2.1.0-38")
    if (includeX86ForEmulator) {
        implementation("org.libtorrent4j:libtorrent4j-android-x86_64:2.1.0-38")
    }

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

val ensureDevVaultKeyMaterial = tasks.register("ensureDevVaultKeyMaterial") {
    val realFile = project.file("src/main/java/com/vickymianbox/rommanager/data/VaultKeyMaterial.kt")
    val fallbackDir = layout.buildDirectory.dir("generated/source/vaultFallback/main")
    inputs.property("realVaultKeyExists", realFile.exists())
    outputs.dir(fallbackDir)
    outputs.upToDateWhen { false }
    doLast {
        val target = fallbackDir.get().asFile.resolve("com/vickymianbox/rommanager/data/VaultKeyMaterial.kt")
        if (realFile.exists()) {
            if (target.exists()) target.delete()
        } else {
            target.parentFile.mkdirs()
            target.writeText(
                """
                package com.vickymianbox.rommanager.data

                // Fallback solo para compilación local/tests cuando no se ha ejecutado npm run build:catalogs.
                internal object VaultKeyMaterial {
                    fun getVaultSecret(): ByteArray = ByteArray(32)
                }
                """.trimIndent() + "\n",
                Charsets.UTF_8
            )
        }
    }
}

tasks.named("preBuild").configure {
    dependsOn(ensureDevVaultKeyMaterial)
}
