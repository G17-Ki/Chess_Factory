import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val sdkDir: String = run {
    val p = Properties()
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { p.load(it) }
    p.getProperty("sdk.dir") ?: System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
        ?: error("Android SDK not found: set sdk.dir in local.properties")
}
val ocrNdkVer = "27.2.12479018"
val ocrCmakeVer = "3.22.1"
val ocrAbis = listOf("arm64-v8a", "x86_64")
val ocrCppDir = file("src/main/cpp/board_ocr")
val ocrJniOut = layout.buildDirectory.dir("generated/boardocr/jniLibs")
val ocrHostLibFile = layout.buildDirectory.file("generated/boardocr-host/libboardocr_host.so")

val releaseSigningProps = Properties().apply {
    val propsFile = File(System.getProperty("user.home"), ".yijie_signing/signing.properties")
    if (propsFile.isFile) propsFile.inputStream().use { load(it) }
}
val releaseStorePath = System.getenv("YIJIE_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
    ?: releaseSigningProps.getProperty("storeFile")?.takeIf { it.isNotBlank() }
val releaseStorePassword = System.getenv("YIJIE_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
    ?: releaseSigningProps.getProperty("storePassword")?.takeIf { it.isNotBlank() }
val releaseKeyAlias = System.getenv("YIJIE_KEY_ALIAS")?.takeIf { it.isNotBlank() }
    ?: releaseSigningProps.getProperty("keyAlias")?.takeIf { it.isNotBlank() }
val releaseKeyPassword = System.getenv("YIJIE_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
    ?: releaseSigningProps.getProperty("keyPassword")?.takeIf { it.isNotBlank() }
val releaseStoreFile = releaseStorePath?.let { File(it) }?.takeIf { it.isFile }
val hasReleaseSigning = releaseStoreFile != null &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

android {
    namespace = "com.yijie.xiangqi"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.yijie.xiangqi"
        minSdk = 29
        targetSdk = 35
        versionCode = 6
        versionName = "0.1.0-beta.6"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
        create("release") {
            if (hasReleaseSigning) {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    // Pikafish 以 lib*.so 形式随 APK 发布，需解压到 nativeLibraryDir 才能以子进程启动（W^X 合规）。
    packaging {
        jniLibs { useLegacyPackaging = true }
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    sourceSets["main"].jniLibs.srcDir(ocrJniOut)
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

// Cycle 2C：零依赖自研 C++17 INT8 识盘微核（复用 NDK 27 + CMake 3.22 + Ninja，无外部 ML 依赖）
val buildBoardOcrTasks = ocrAbis.map { abi ->
    tasks.register<Exec>("buildBoardOcr_${abi.replace('-', '_')}") {
        val cmake = "$sdkDir/cmake/$ocrCmakeVer/bin/cmake"
        val buildDir = layout.buildDirectory.dir("boardocr-cmake/$abi").get().asFile
        val outFile = ocrJniOut.get().file("$abi/libboardocr.so").asFile
        inputs.dir(ocrCppDir)
        outputs.file(outFile)
        environment("PATH", "$sdkDir/cmake/$ocrCmakeVer/bin:" + System.getenv("PATH"))
        commandLine(
            "bash", "-c",
            listOf(
                "set -e",
                "'$cmake' -S '${ocrCppDir.absolutePath}' -B '${buildDir.absolutePath}' -G Ninja " +
                    "-DCMAKE_BUILD_TYPE=Release -DCMAKE_MAKE_PROGRAM='$sdkDir/cmake/$ocrCmakeVer/bin/ninja' " +
                    "-DCMAKE_TOOLCHAIN_FILE='$sdkDir/ndk/$ocrNdkVer/build/cmake/android.toolchain.cmake' " +
                    "-DANDROID_ABI=$abi -DANDROID_PLATFORM=android-29 -DANDROID_STL=none > /dev/null",
                "'$cmake' --build '${buildDir.absolutePath}' -j4 > /dev/null",
                "mkdir -p '${outFile.parentFile.absolutePath}'",
                "cp '${buildDir.absolutePath}/libboardocr.so' '${outFile.absolutePath}'",
            ).joinToString(" && "),
        )
    }
}
tasks.named("preBuild") { dependsOn(buildBoardOcrTasks) }

// 宿主机同源 C++17 动态库（供 JVM 单测直接验证 Python .xqocr 导出与 C++ 推理数值误差 < 1e-2）
val buildHostBoardOcr by tasks.registering(Exec::class) {
    val outFile = ocrHostLibFile.get().asFile
    val javaHome = System.getProperty("java.home")
    inputs.dir(ocrCppDir)
    outputs.file(outFile)
    commandLine(
        "bash", "-c",
        listOf(
            "set -e",
            "mkdir -p '${outFile.parentFile.absolutePath}'",
            "g++ -O3 -std=c++17 -shared -fPIC -fno-exceptions -fno-rtti " +
                "-I'$javaHome/include' -I'$javaHome/include/linux' " +
                "'${ocrCppDir.absolutePath}/board_ocr_jni.cpp' -o '${outFile.absolutePath}' -lpthread -lm",
        ).joinToString(" && "),
    )
}

tasks.withType<Test>().configureEach {
    dependsOn(buildHostBoardOcr)
    maxHeapSize = "512m"
    systemProperty("yijie.boardOcrHostLib", ocrHostLibFile.get().asFile.absolutePath)
    systemProperty("yijie.repoRoot", rootProject.projectDir.absolutePath)
    testLogging { events("passed", "failed"); showStandardStreams = false }
}

dependencies {
    implementation(project(":core-data"))
    implementation(project(":engine-pikafish"))
    implementation(project(":core-training"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.splashscreen)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.sqlite.jdbc)
}
