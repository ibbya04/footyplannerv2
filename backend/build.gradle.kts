plugins {
    java
    id("org.springframework.boot") version "3.4.5"
    id("io.spring.dependency-management") version "1.1.7"
    id("com.diffplug.spotless") version "7.0.2"
}

group = "com.footyplanner"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("io.github.resilience4j:resilience4j-spring-boot3:2.3.0")
    implementation("org.flywaydb:flyway-core")
    implementation("org.flywaydb:flyway-database-postgresql")

    implementation(platform("software.amazon.awssdk:bom:2.31.26"))
    implementation("software.amazon.awssdk:s3") {
        exclude(group = "software.amazon.awssdk", module = "apache-client")
        exclude(group = "software.amazon.awssdk", module = "netty-nio-client")
    }
    implementation("software.amazon.awssdk:url-connection-client")

    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:postgresql")
    testImplementation("org.testcontainers:minio")
    testImplementation("com.tngtech.archunit:archunit-junit5:1.4.0")
    testImplementation("org.wiremock:wiremock-standalone:3.12.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test>().configureEach {
    systemProperty("ingest.scheduling.enabled", "false")
}

tasks.named<Test>("test") {
    useJUnitPlatform {
        excludeTags("integration")
    }
}

val integrationTest =
    tasks.register<Test>("integrationTest") {
        description = "Runs Docker-backed integration tests."
        group = "verification"
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        useJUnitPlatform {
            includeTags("integration")
        }
        shouldRunAfter(tasks.named("test"))
    }

val verifyAdrImmutability =
    tasks.register<Exec>("verifyAdrImmutability") {
        description = "Verifies that Accepted ADRs in docs/adr/ have not been modified or deleted."
        group = "verification"
        workingDir = rootProject.projectDir.parentFile
        commandLine("bash", "scripts/check-adr-immutability.sh")
    }

val verifyFlywayImmutability =
    tasks.register<Exec>("verifyFlywayImmutability") {
        description = "Verifies that committed Flyway V*.sql migrations have not been modified, renamed, or deleted."
        group = "verification"
        workingDir = rootProject.projectDir.parentFile
        commandLine("bash", "scripts/check-flyway-immutability.sh")
    }

tasks.named("check") {
    dependsOn(integrationTest, verifyAdrImmutability, verifyFlywayImmutability)
}

spotless {
    java {
        palantirJavaFormat("2.50.0")
        removeUnusedImports()
        trimTrailingWhitespace()
        endWithNewline()
    }
}
