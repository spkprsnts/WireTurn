import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.text.SimpleDateFormat

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.wireturn.app"
    compileSdk = project.property("project.compileSdk").toString().toInt()
    compileSdkMinor = project.property("project.compileSdkMinor").toString().toInt()
    ndkVersion = "29.0.14206865"

    defaultConfig {
        applicationId = "com.wireturn.app"
        minSdk = project.property("project.minSdk").toString().toInt()
        targetSdk = project.property("project.targetSdk").toString().toInt()
        
        val date = Date()
        val sdf = SimpleDateFormat("yyMMddHH", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        val formattedDate = sdf.format(date)
        versionCode = formattedDate.toInt()
        versionName = project.property("project.versionName").toString()
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64", "armeabi-v7a", "x86")
            isUniversalApk = true
        }
    }

    packaging {
        resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += "**/libhevsocks5.so"
            keepDebugSymbols += "**/libturnable.so"
            keepDebugSymbols += "**/libolcrtc.so"
            keepDebugSymbols += "**/libxray.so"
            keepDebugSymbols += "**/libwebdav.so"
            keepDebugSymbols += "**/libfreeturn.so"
            keepDebugSymbols += "**/libqwdtt.so"
            keepDebugSymbols += "**/libopenflux.so"
        }
    }

    buildFeatures {
        compose = true
        resValues = true
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            manifestPlaceholders["appName"] = "${project.property("project.appName")} Debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            manifestPlaceholders["appName"] = project.property("project.appName").toString()
        }
    }

    lint {
        disable += "ExpiredTargetSdkVersion"
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    // Unit tests run on the JVM with Robolectric standing in for android.* (Uri, Base64 the
    // parsers use) - see app/src/test.
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

@Suppress("UnstableApiUsage")
androidComponents {
    onVariants { variant ->
        val branch = providers.exec {
            commandLine("git", "rev-parse", "--abbrev-ref", "HEAD")
        }.standardOutput.asText.get().trim()
        
        val gitHash = providers.exec {
            commandLine("git", "rev-parse", "--short", "HEAD")
        }.standardOutput.asText.get().trim()

        val isUnstable = branch == "unstable" || System.getenv("GITHUB_REF_NAME") == "unstable"
        val baseVersion = android.defaultConfig.versionName ?: "0.0"
        val vName = if (isUnstable) "$baseVersion-unstable-$gitHash" else baseVersion
        
        variant.outputs.forEach { output ->
            val abi = output.filters.find { it.filterType == com.android.build.api.variant.FilterConfiguration.FilterType.ABI }?.identifier ?: "universal"
            // Для unstable убираем суффикс из имени файла, чтобы GitHub перезаписывал ассеты
            val fileSuffix = "" 
            
            // Устанавливаем версию (с хешем для отображения в приложении)
            output.versionName.set(vName)
            // Имя файла (без хеша для стабильной ссылки в релизах)
            val fileNameBase = if (isUnstable) "$baseVersion-unstable" else vName
            output.outputFileName.set("WireTurn_v${fileNameBase}${fileSuffix}_${abi}.apk")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.gson)
    implementation(libs.zxing.core)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.bundles.compose)
    implementation(libs.androidx.lifecycle.process)

    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.guava)
    implementation(libs.coil.compose)
    // Document-start scripts for Turnable's manual VK captcha (TurnableCaptchaDialog).
    implementation(libs.androidx.webkit)

    debugImplementation(libs.androidx.compose.ui.tooling)
    // The ComponentActivity createComposeRule() hosts content in (Robolectric unit tests).
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
}

val androidComponents = project.extensions.findByType<com.android.build.api.variant.ApplicationAndroidComponentsExtension>()
val ndkDir: String? = try {
    androidComponents?.sdkComponents?.ndkDirectory?.orNull?.asFile?.absolutePath
} catch (_: Exception) { null }

fun Exec.configureNdk() {
    if (org.gradle.internal.os.OperatingSystem.current().isWindows) {
        // A Windows NDK is no use inside WSL (its toolchain is windows-x86_64, build.sh needs
        // linux-x86_64) - only the version goes over, and build.sh takes that one from WSL's own SDK.
        android.ndkVersion?.let { environment("NDK_VERSION", it) }
        val currentWslEnv = System.getenv("WSLENV") ?: ""
        if ("NDK_VERSION" !in currentWslEnv.split(':')) {
            environment("WSLENV", if (currentWslEnv.isEmpty()) "NDK_VERSION" else "$currentWslEnv:NDK_VERSION")
        }
    } else if (ndkDir != null) {
        environment("NDK_PATH", ndkDir)
    }
}

fun Exec.wslOrBash(script: String) {
    if (org.gradle.internal.os.OperatingSystem.current().isWindows) {
        commandLine("wsl", "bash", "-l", "-c",
            $$"cd $(wslpath '$${rootDir.absolutePath}') && $${script}"
        )
    } else {
        commandLine("bash", "-c", "chmod +x build.sh && $script")
    }
}

// C/CMake binaries (hev-socks5-tunnel) — doNotTrackState to avoid symlink issues on Windows
tasks.register<Exec>("buildCBinaries") {
    group = "build"
    description = "Compiles hev-socks5-tunnel and ByeDPI (C) for Android"
    workingDir = rootDir
    doNotTrackState("hev-socks5-tunnel contains symlinks that Gradle cannot snapshot on Windows")
    listOf("arm64-v8a", "x86_64", "armeabi-v7a", "x86").forEach { abi ->
        outputs.file(file("${projectDir}/src/main/jniLibs/$abi/libhevsocks5.so"))
        outputs.file(file("${projectDir}/src/main/jniLibs/$abi/libbyedpi.so"))
    }
    configureNdk()
    wslOrBash("./build.sh cmake")
}

// Go binaries — proper incremental tracking (no symlinks in Go submodules)
tasks.register<Exec>("buildGoBinaries") {
    group = "build"
    description = "Compiles Go binaries for Android"
    workingDir = rootDir
    inputs.files(file("${rootDir}/external/olcrtc"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .optional()
    inputs.files(file("${rootDir}/external/vless-client"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .optional()
    inputs.files(file("${rootDir}/external/turnable"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .optional()
    inputs.files(file("${rootDir}/external/webdav-tunnel"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .optional()
    inputs.files(file("${rootDir}/external/free-turn-proxy"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .optional()
    // Only go_client, not the whole submodule - it also carries the (much larger, irrelevant)
    // official Android app and server sources that build.sh never touches.
    inputs.files(file("${rootDir}/external/proxy-turn-vk-android/go_client"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .optional()
    inputs.files(file("${rootDir}/external/openflux"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .optional()
    inputs.files(file("${rootDir}/external/socks2tun"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .optional()
    inputs.file(file("${rootDir}/build.sh")).withPathSensitivity(PathSensitivity.RELATIVE)

    listOf("arm64-v8a", "x86_64", "armeabi-v7a", "x86").forEach { abi ->
        outputs.file(file("${projectDir}/src/main/jniLibs/$abi/libolcrtc.so"))
        outputs.file(file("${projectDir}/src/main/jniLibs/$abi/libxray.so"))
        outputs.file(file("${projectDir}/src/main/jniLibs/$abi/libturnable.so"))
        outputs.file(file("${projectDir}/src/main/jniLibs/$abi/libwebdav.so"))
        outputs.file(file("${projectDir}/src/main/jniLibs/$abi/libfreeturn.so"))
        outputs.file(file("${projectDir}/src/main/jniLibs/$abi/libqwdtt.so"))
        outputs.file(file("${projectDir}/src/main/jniLibs/$abi/libopenflux.so"))
        outputs.file(file("${projectDir}/src/main/jniLibs/$abi/libsocks2tun.so"))
    }
    configureNdk()
    wslOrBash("./build.sh go")
}

// Rust binaries (CSQTT client) via cargo-ndk - no x86, see build.sh's RUST_ABIS
tasks.register<Exec>("buildRustBinaries") {
    group = "build"
    description = "Compiles Rust binaries for Android"
    workingDir = rootDir
    // Only rust-client, not the whole submodule - it also carries the official Android app and
    // the server sources that build.sh never touches.
    inputs.files(file("${rootDir}/external/csqtt/rust-client"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .optional()
    inputs.file(file("${rootDir}/build.sh")).withPathSensitivity(PathSensitivity.RELATIVE)

    listOf("arm64-v8a", "x86_64", "armeabi-v7a").forEach { abi ->
        outputs.file(file("${projectDir}/src/main/jniLibs/$abi/libcsqtt.so"))
    }
    configureNdk()
    wslOrBash("./build.sh rust")
}

tasks.named("preBuild") {
    dependsOn("buildCBinaries", "buildGoBinaries", "buildRustBinaries")
}
