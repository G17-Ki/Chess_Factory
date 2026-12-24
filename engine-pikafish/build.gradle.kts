import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

val sdkDir: String = run {
    val p = Properties()
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { p.load(it) }
    p.getProperty("sdk.dir") ?: System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
        ?: error("Android SDK not found: set sdk.dir in local.properties")
}
val ndkVer = "27.2.12479018"
val cmakeVer = "3.22.1"
val engineAbis = listOf("arm64-v8a", "x86_64")
val cppDir = file("src/main/cpp")
val jniOut = layout.buildDirectory.dir("generated/pikafish/jniLibs")

android {
    namespace = "com.yijie.xiangqi.engine.android"
    compileSdk = 35
    ndkVersion = ndkVer
    defaultConfig {
        minSdk = 29
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["main"].jniLibs.srcDir(jniOut)
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

/*
 * Pikafish 以 NDK + CMake 编译为独立可执行文件，命名为 libpikafish.so 打入 jniLibs/<abi>/。
 * 应用安装后系统将其解压到只读可执行的 nativeLibraryDir（需 useLegacyPackaging = true），
 * 从那里以子进程启动——不在应用数据目录 chmod/exec，符合 Android 10+ W^X。
 */
val pikafishTasks = engineAbis.map { abi ->
    tasks.register<Exec>("buildPikafish_${abi.replace('-', '_')}") {
        val cmake = "$sdkDir/cmake/$cmakeVer/bin/cmake"
        val buildDir = layout.buildDirectory.dir("pikafish-cmake/$abi").get().asFile
        val outFile = jniOut.get().file("$abi/libpikafish.so").asFile
        inputs.dir(cppDir)
        outputs.file(outFile)
        environment("PATH", "$sdkDir/cmake/$cmakeVer/bin:" + System.getenv("PATH"))
        commandLine(
            "bash", "-c",
            listOf(
                "set -e",
                "'$cmake' -S '${cppDir.absolutePath}' -B '${buildDir.absolutePath}' -G Ninja " +
                    "-DCMAKE_BUILD_TYPE=Release -DCMAKE_MAKE_PROGRAM='$sdkDir/cmake/$cmakeVer/bin/ninja' " +
                    "-DCMAKE_TOOLCHAIN_FILE='$sdkDir/ndk/$ndkVer/build/cmake/android.toolchain.cmake' " +
                    "-DANDROID_ABI=$abi -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_static > /dev/null",
                "'$cmake' --build '${buildDir.absolutePath}' -j${minOf(6, Runtime.getRuntime().availableProcessors())} > /dev/null",
                "mkdir -p '${outFile.parentFile.absolutePath}'",
                "cp '${buildDir.absolutePath}/pikafish' '${outFile.absolutePath}'",
            ).joinToString(" && ")
        )
    }
}
tasks.named("preBuild") { dependsOn(pikafishTasks) }

dependencies {
    api(project(":engine-uci"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.kotlinx.coroutines.android)
}
