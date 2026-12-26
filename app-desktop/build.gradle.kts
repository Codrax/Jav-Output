plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":core"))
    runtimeOnly("org.slf4j:slf4j-nop:2.0.17")
}

application {
    mainClass = "jav.output.desktop.MainKt"
}
tasks.named<JavaExec>("run") { args("--models", rootProject.file("models/kokoro-int8-multi-lang-v1_0").absolutePath) }

tasks.register("printClasspath") {
    val cp = sourceSets.main.get().runtimeClasspath
    doLast { println(cp.asPath) }
}
