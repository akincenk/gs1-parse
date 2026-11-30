import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.4.21"
    application
}

group = "io.github.akincenk"
version = "0.1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(kotlin("test"))
}

kotlin {
    // Build and test JDK; CI passes -PjavaToolchain=21 to really test on 21.
    jvmToolchain(providers.gradleProperty("javaToolchain").orElse("17").get().toInt())
    compilerOptions {
        // The jar stays Java 17 bytecode and JDK 17 API, whatever the toolchain.
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.add("-Xjdk-release=17")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
}

application {
    mainClass.set("io.github.akincenk.gs1.CliKt")
    applicationName = "gs1-parse"
}

tasks.test {
    useJUnitPlatform()
    doFirst { logger.lifecycle("Tests run on Java ${javaLauncher.get().metadata.javaRuntimeVersion}") }
}
