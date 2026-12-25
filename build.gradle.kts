plugins {
    java
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.preber"
version = "0.0.1-SNAPSHOT"
description = "erp-sales"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
    maven {
        url = uri("https://maven.pkg.github.com/team-preber/erp-common")
        credentials {
            username = providers.gradleProperty("gpr.user")
                .orElse(providers.environmentVariable("GPR_USER"))
                .orNull
            password = providers.gradleProperty("gpr.token")
                .orElse(providers.environmentVariable("GPR_TOKEN"))
                .orNull
        }
    }
}

val erpCommonVersion = "0.5.0"

val querydslAptVersion = "7.8"

extra["springCloudVersion"] = "2026.0.0"

dependencies {
    implementation("com.preber:erp-common-web:$erpCommonVersion")
    implementation("com.preber:erp-common-security:$erpCommonVersion")
    implementation("com.preber:erp-common-querydsl:$erpCommonVersion")
    implementation("com.preber:erp-common-outbox:$erpCommonVersion")
    implementation("com.preber:erp-common-inbox:$erpCommonVersion")
    implementation("com.preber:erp-common-saga:$erpCommonVersion")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-api:3.2.1")

    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation("org.springframework.cloud:spring-cloud-starter-netflix-eureka-client")
    implementation("org.springframework.cloud:spring-cloud-starter-openfeign")
    implementation("org.springframework.cloud:spring-cloud-starter-circuitbreaker-resilience4j")
    compileOnly("org.projectlombok:lombok")
    runtimeOnly("org.postgresql:postgresql")
    annotationProcessor("org.projectlombok:lombok")
    annotationProcessor("io.github.openfeign.querydsl:querydsl-apt:$querydslAptVersion:jpa")
    annotationProcessor("jakarta.persistence:jakarta.persistence-api")

    testImplementation("org.springframework.boot:spring-boot-starter-actuator-test")
    testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")
    testImplementation("org.springframework.boot:spring-boot-starter-flyway-test")
    testImplementation("org.springframework.boot:spring-boot-starter-validation-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("com.preber:erp-common-test-support:$erpCommonVersion")
    testImplementation(testFixtures("com.preber:erp-common-security:$erpCommonVersion"))
    testCompileOnly("org.projectlombok:lombok")
    testAnnotationProcessor("org.projectlombok:lombok")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

dependencyManagement {
    imports {
        mavenBom("org.springframework.cloud:spring-cloud-dependencies:${property("springCloudVersion")}")
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
}
