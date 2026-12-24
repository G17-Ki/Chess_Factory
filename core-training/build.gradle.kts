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
    api(project(":engine-uci"))
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.withType<Test>().configureEach {
    systemProperty("yijie.repoRoot", rootProject.projectDir.absolutePath)
    maxHeapSize = "1g"
    testLogging { events("passed", "failed"); showStandardStreams = true }
}
// 引擎驱动的模型测试需要宿主机 Pikafish（由仓库内置源码构建）
tasks.named<Test>("test") { dependsOn(":engine-uci:buildHostPikafish") }
