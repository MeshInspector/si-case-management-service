plugins {
    id("org.jetbrains.kotlin.jvm") version "1.9.25"
    id("org.jetbrains.kotlin.plugin.allopen") version "1.9.25"
    id("com.google.devtools.ksp") version "1.9.25-1.0.20"
    id("io.micronaut.application") version "4.5.3"
    id("com.gradleup.shadow") version "8.3.6"
    id("io.micronaut.test-resources") version "4.5.3"
    id("io.micronaut.aot") version "4.5.3"
    id("org.flywaydb.flyway") version "10.10.0"
}

version = "1.0.0"
group = "io.smileinspector.cms"

val micronautVersion = project.properties.get("micronautVersion")
val kotlinVersion = project.properties.get("kotlinVersion")
val kotestVersion = project.properties.get("kotest.version")
val testcontainersVersion = project.properties.get("kotest.testcontainers.version")
val kotestPropArbsVersion = project.properties.get("kotest.property-arbs.version")
val kotest5Version = project.properties.get("micronaut.kotest5.version")
val awsSdkVersion = project.properties.get("aws.sdk.version")
val coroutinesVersion = project.properties.get("coroutines.version")
val caffeineVersion = project.properties.get("caffeine.version")

repositories {
    mavenCentral()
}

dependencies {
    ksp("io.micronaut.data:micronaut-data-processor")
    ksp("io.micronaut:micronaut-http-validation")
    ksp("io.micronaut.guice:micronaut-guice-processor")
    ksp("io.micronaut.openapi:micronaut-openapi")
    ksp("io.micronaut.security:micronaut-security-annotations")
    ksp("io.micronaut.serde:micronaut-serde-processor")
    ksp("io.micronaut.validation:micronaut-validation-processor")
    implementation("software.amazon.awssdk:apache-client")
    implementation("software.amazon.awssdk:netty-nio-client")
    implementation("com.newrelic.agent.java:newrelic-api:8.14.0")
    implementation("io.micronaut:micronaut-discovery-core")
    implementation("io.micronaut:micronaut-retry")
    implementation("io.micronaut:micronaut-http-client")
    implementation("io.micronaut:micronaut-management")
    implementation("io.micronaut.data:micronaut-data-jdbc")
    implementation("io.micronaut.flyway:micronaut-flyway")
    implementation("io.micronaut.guice:micronaut-guice")
    implementation("io.micronaut.kotlin:micronaut-kotlin-extension-functions")
    implementation("io.micronaut.kotlin:micronaut-kotlin-runtime")
    implementation("io.micronaut.micrometer:micronaut-micrometer-core")
    implementation("io.micronaut.micrometer:micronaut-micrometer-registry-cloudwatch")
    implementation("io.micronaut.objectstorage:micronaut-object-storage-local")
    implementation("io.micronaut.security:micronaut-security")
    implementation("io.micronaut.security:micronaut-security-jwt")
    implementation("io.micronaut.security:micronaut-security-oauth2")
    implementation("io.micronaut.serde:micronaut-serde-jackson")
    implementation("io.micronaut.sql:micronaut-jdbc-hikari")
    implementation("io.micronaut.validation:micronaut-validation")
    implementation("jakarta.annotation:jakarta.annotation-api")
    implementation("jakarta.validation:jakarta.validation-api")
    implementation("org.jetbrains.kotlin:kotlin-reflect:${kotlinVersion}")
    implementation("org.jetbrains.kotlin:kotlin-stdlib-jdk8:${kotlinVersion}")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:${coroutinesVersion}")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactive:${coroutinesVersion}")
    implementation("net.logstash.logback:logstash-logback-encoder:9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-slf4j:${coroutinesVersion}")
    implementation("io.micronaut:micronaut-context-propagation")
    implementation("io.github.oshai:kotlin-logging-jvm:7.0.3")
    implementation("software.amazon.awssdk:s3:${awsSdkVersion}")
    implementation("software.amazon.awssdk:dynamodb:${awsSdkVersion}")
    implementation("software.amazon.awssdk:lambda:${awsSdkVersion}")
    implementation("software.amazon.awssdk:eventbridge:${awsSdkVersion}")
    implementation("com.github.ben-manes.caffeine:caffeine:${caffeineVersion}")
    compileOnly("io.micronaut.openapi:micronaut-openapi-annotations")
    runtimeOnly("ch.qos.logback:logback-classic")
    runtimeOnly("com.fasterxml.jackson.module:jackson-module-kotlin")
    runtimeOnly("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.flywaydb:flyway-core")
    runtimeOnly("org.postgresql:postgresql")
    runtimeOnly("org.yaml:snakeyaml")
    testImplementation("ch.qos.logback:logback-classic")
    testImplementation("org.testcontainers:testcontainers")
    testImplementation("org.testcontainers:postgresql")
    testImplementation("io.kotest:kotest-runner-junit5:${kotestVersion}")
    testImplementation("io.kotest:kotest-assertions-core:${kotestVersion}")
    testImplementation("io.kotest:kotest-property:${kotestVersion}")
    testImplementation("io.kotest.extensions:kotest-extensions-testcontainers:${testcontainersVersion}")
    testImplementation("io.micronaut.test:micronaut-test-kotest5:${kotest5Version}")
    testImplementation("io.kotest.extensions:kotest-property-arbs:${kotestPropArbsVersion}")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:${coroutinesVersion}")
    testImplementation("io.mockk:mockk:1.13.12")
    aotPlugins(platform("io.micronaut.platform:micronaut-platform:${micronautVersion}"))
    aotPlugins("io.micronaut.security:micronaut-security-aot")
}


application {
    mainClass = "io.smileinspector.cms.ApplicationKt"
}
java {
    sourceCompatibility = JavaVersion.toVersion("21")
}


graalvmNative.toolchainDetection = false

micronaut {
    runtime("netty")
    testRuntime("kotest5")
    processing {
        incremental(true)
        annotations("io.smileinspector.cms.*")
    }
    aot {
        // Please review carefully the optimizations enabled below
        // Check https://micronaut-projects.github.io/micronaut-aot/latest/guide/ for more details
        optimizeServiceLoading = false
        convertYamlToJava = false
        precomputeOperations = true
        cacheEnvironment = true
        optimizeClassLoading = true
        deduceEnvironment = true
        optimizeNetty = true
        replaceLogbackXml = false
        configurationProperties.put("micronaut.security.jwks.enabled", "false")
        configurationProperties.put("micronaut.security.openid-configuration.enabled", "false")
    }
}


tasks.named<io.micronaut.gradle.docker.NativeImageDockerfile>("dockerfileNative") {
    jdkVersion = "21"
}


tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
    }

    // https://github.com/kotest/kotest/issues/3126
    // this resolves https://github.com/kotest/kotest/issues/2765 when running tests from the command line
    // available from KoTest 5.1
    systemProperty("kotest.framework.classpath.scanning.config.disable", true)
    systemProperty("kotest.framework.classpath.scanning.autoscan.disable", true)
    systemProperty("kotest.framework.config.fqn", "io.kotest.provided.ProjectConfig")

    // allows us to run the tests repeatedly without any compilation.
    // Without this, Gradle decides that no inputs have changed therefore does not run the tests.
    outputs.upToDateWhen { false }
}
