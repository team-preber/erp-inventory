plugins {
    java
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.preber"
version = "0.0.1-SNAPSHOT"
description = "erp-inventory"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
    // github packages에 배포된 erp-common 공통 라이브러리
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

extra["springCloudVersion"] = "2026.0.0"

// querydsl-jpa 버전과 JPAQueryFactory 빈은 erp-common-querydsl이 관리한다.
// annotationProcessor는 전이되지 않으므로 apt만 erp-common-querydsl 주석에 적힌 버전으로 직접 선언한다.
val querydslAptVersion = "7.8"

val erpCommonVersion = "0.6.0"

dependencies {
    implementation("com.preber:erp-common-web:$erpCommonVersion")
    implementation("com.preber:erp-common-querydsl:$erpCommonVersion")
    implementation("com.preber:erp-common-security:$erpCommonVersion")
    implementation("com.preber:erp-common-outbox:$erpCommonVersion")
    implementation("com.preber:erp-common-inbox:$erpCommonVersion")
    implementation("com.preber:erp-common-redis:$erpCommonVersion")
    implementation("com.preber:erp-common-kafka:$erpCommonVersion")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation("org.springframework.cloud:spring-cloud-starter-openfeign")
    implementation("org.springframework.cloud:spring-cloud-starter-circuitbreaker-resilience4j")
    implementation("org.springframework.cloud:spring-cloud-starter-netflix-eureka-client")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.2.1") // TODO(박현제, 26.12.11): 공통 모듈에서 스웨거 api를 설정해주면 삭제 가능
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
    testImplementation("com.preber:erp-common-test-support:$erpCommonVersion")
    // 테스트 키쌍으로 실제 서명한 JWT를 만드는 TestTokenFactory
    testImplementation(testFixtures("com.preber:erp-common-security:$erpCommonVersion"))
    testCompileOnly("org.projectlombok:lombok")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testAnnotationProcessor("org.projectlombok:lombok")
}

dependencyManagement {
    imports {
        mavenBom("org.springframework.cloud:spring-cloud-dependencies:${property("springCloudVersion")}")
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
}
