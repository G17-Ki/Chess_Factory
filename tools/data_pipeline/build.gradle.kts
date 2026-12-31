import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core-training"))
    implementation(libs.sqlite.jdbc)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
}

application {
    mainClass.set("com.yijie.xiangqi.pipeline.MainKt")
    applicationDefaultJvmArgs = listOf("-Xmx6g")
}

val repoRoot: File = rootProject.projectDir

tasks.named<JavaExec>("run") {
    workingDir = repoRoot
    systemProperty("yijie.repoRoot", repoRoot.absolutePath)
    dependsOn(":engine-uci:buildHostPikafish")
}

/**
 * 构建只读知识库：
 *   ./gradlew :tools:data_pipeline:buildKnowledgeDb
 * 产物：core-data/src/main/assets/xiangqi_knowledge.db 与 docs/DATA_REPORT.md
 * 额外参数可通过 -Ppipeline.args="--quick --workers 8" 传入。
 */
val buildKnowledgeDb by tasks.registering(JavaExec::class) {
    group = "yijie"
    description = "Build xiangqi_knowledge.db (multi-source corpus + Pikafish verification)"
    mainClass.set("com.yijie.xiangqi.pipeline.MainKt")
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = repoRoot
    maxHeapSize = "6g"
    systemProperty("yijie.repoRoot", repoRoot.absolutePath)
    val extra = (findProperty("pipeline.args") as String?)?.split(' ')?.filter { it.isNotBlank() } ?: emptyList()
    args = extra
    dependsOn(":engine-uci:buildHostPikafish")
}

/**
 * 增量回灌《布局一点通》48 讲原声逐着精讲（零引擎重算、零 Schema 变更）：
 *   ./tools/dev/gw.sh :tools:data_pipeline:backfillCourseFromDocs
 * 三层链路：docs/courses/huangdanqing_48_lessons/ → content/huangdanqing-moves/ → core-data/src/main/assets/xiangqi_knowledge.db
 */
val backfillCourseFromDocs by tasks.registering(JavaExec::class) {
    group = "yijie"
    description = "Backfill 48-lesson Huang Danqing move-by-move notes from docs/courses into JSON & xiangqi_knowledge.db"
    mainClass.set("com.yijie.xiangqi.pipeline.CourseBackfillKt")
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = repoRoot
    maxHeapSize = "2g"
    systemProperty("yijie.repoRoot", repoRoot.absolutePath)
}

/**
 * Cycle 4C 原子同步已审计的 47 份课程 JSON（含 11,178 步单步 StepQuality 与消歧变例头）至 xiangqi_knowledge.db：
 *   ./tools/dev/gw.sh :tools:data_pipeline:syncCourseJsonToDb
 */
val syncCourseJsonToDb by tasks.registering(JavaExec::class) {
    group = "yijie"
    description = "Atomically sync audited huangdanqing-moves JSONs into xiangqi_knowledge.db and refresh meta.built_at"
    mainClass.set("com.yijie.xiangqi.pipeline.CourseBackfillKt")
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = repoRoot
    maxHeapSize = "2g"
    systemProperty("yijie.repoRoot", repoRoot.absolutePath)
    args("--json-to-db")
}

tasks.withType<Test>().configureEach {
    systemProperty("yijie.repoRoot", repoRoot.absolutePath)
    maxHeapSize = "2g"
    testLogging { events("passed", "failed"); showStandardStreams = true }
    dependsOn(":engine-uci:buildHostPikafish")
}
