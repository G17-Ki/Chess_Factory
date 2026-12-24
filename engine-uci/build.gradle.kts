import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api(project(":core-xiangqi"))
    api(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

// Host Pikafish integration tests run only when the native host binary exists.
tasks.withType<Test>().configureEach {
    val repoRoot = rootProject.projectDir
    systemProperty("yijie.repoRoot", repoRoot.absolutePath)
}

// 测试前确保宿主机 Pikafish 已从仓库内置源码构建（增量构建，已是最新时秒级完成）
val buildHostPikafish by tasks.registering(Exec::class) {
    val root = rootProject.projectDir
    workingDir = root
    commandLine("bash", "tools/engine/build_host.sh")
    inputs.dir(File(root, "engine-pikafish/src/main/cpp"))
    outputs.file(File(root, "tools/engine/bin/pikafish"))
}
tasks.named<Test>("test") { dependsOn(buildHostPikafish) }
