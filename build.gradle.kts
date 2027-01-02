import org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.concurrent.TimeUnit

plugins {
    kotlin("jvm") version "2.5.0"
    kotlin("plugin.spring") version "2.5.0"
    id("org.springframework.boot") version "4.2.1"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.example"
version = "0.0.1-SNAPSHOT"
description = "IMAP Mail Viewer Web Application"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.security:spring-security-oauth2-jose")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("tools.jackson.module:jackson-module-kotlin")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-data-redis")
    implementation("org.springframework.session:spring-session-data-redis")
    implementation("org.springframework.boot:spring-boot-starter-mail")
    implementation("org.eclipse.angus:angus-mail")
    implementation("org.jsoup:jsoup:1.24.1")
    implementation("com.google.auth:google-auth-library-oauth2-http:1.61.0")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.3.1")

    developmentOnly("org.springframework.boot:spring-boot-devtools")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
    compilerOptions {
        allWarningsAsErrors.set(true)
        jvmTarget.set(JvmTarget.JVM_25)
        jvmDefault.set(JvmDefaultMode.NO_COMPATIBILITY)
        freeCompilerArgs.addAll("-Xjsr305=strict")
    }
}

fun resolveGitCommit(): String {
    val fromEnv = sequenceOf("GIT_COMMIT", "GITHUB_SHA")
        .mapNotNull { System.getenv(it)?.trim()?.takeIf(String::isNotEmpty) }
        .firstOrNull()
    if (fromEnv != null) {
        return fromEnv.take(7)
    }
    return runCatching {
        val process = ProcessBuilder("git", "rev-parse", "--short=7", "HEAD")
            .directory(projectDir)
            .redirectErrorStream(true)
            .start()
        val finished = process.waitFor(5, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            return@runCatching ""
        }
        if (process.exitValue() == 0) {
            process.inputStream.bufferedReader().use { it.readText() }.trim().take(7)
        } else {
            ""
        }
    }.getOrDefault("")
}

val gitCommit = resolveGitCommit()

springBoot {
    buildInfo {
        properties {
            additional.set(
                if (gitCommit.isNotEmpty()) mapOf("commit" to gitCommit) else emptyMap()
            )
        }
    }
}

tasks.withType<JavaCompile> {
    options.release.set(25)
}

tasks.withType<Test> {
    useJUnitPlatform()
}

tasks.register<Test>("generateOpenApiSpec") {
    group = "documentation"
    description = "Generates OpenAPI 3 specification JSON to frontend/openapi.json"
    useJUnitPlatform {
        includeTags("openapi-export")
    }
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    systemProperty("openapi.output", layout.projectDirectory.file("frontend/openapi.json").asFile.absolutePath)
    outputs.file(layout.projectDirectory.file("frontend/openapi.json"))
    outputs.upToDateWhen { false }
}
