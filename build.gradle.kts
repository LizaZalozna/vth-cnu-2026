plugins {
    id("io.micronaut.application") apply false
    id("io.micronaut.test-resources") apply false
    id("com.google.cloud.tools.jib") apply false
}

allprojects {
    group = "ua.cdu.edu.fotius.fspm.valorant"
    version = "1.0.0"

    repositories {
        mavenCentral()
    }
}

subprojects {
    apply(plugin = "io.micronaut.application")
    apply(plugin = "io.micronaut.test-resources")
    apply(plugin = "com.google.cloud.tools.jib")

    dependencies {
        "implementation"("io.micronaut:micronaut-http-server-netty")
        "runtimeOnly"("org.yaml:snakeyaml")
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
        "testResourcesService"("io.micronaut.testresources:micronaut-test-resources-jdbc-postgresql")
    }

    tasks.withType<Test> {
        useJUnitPlatform()
        maxHeapSize = "384m"
        // Force UTC so the PostgreSQL 18 test container accepts the JDBC session
        // TimeZone (legacy zones like Europe/Kiev are no longer valid there).
        systemProperty("user.timezone", "UTC")
    }

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(25))
        }
    }

    extensions.configure<JavaApplication> {
        applicationDefaultJvmArgs = listOf(
            "-Xms64m",
            "-Xmx128m",
            "-XX:+UseSerialGC"
        )
    }

    extensions.configure<com.google.cloud.tools.jib.gradle.JibExtension> {
        from {
            image = "eclipse-temurin:25-jre-alpine"
            platforms {
                platform {
                    architecture = "amd64"
                    os = "linux"
                }
            }
        }
        to {
            val awsAccount = System.getenv("AWS_ACCOUNT_ID") ?: "971290362469"
            val awsRegion = System.getenv("AWS_REGION") ?: "eu-north-1"
            image = "$awsAccount.dkr.ecr.$awsRegion.amazonaws.com/${project.name}:latest"
        }
        container {
            ports = listOf("8080")
            jvmFlags = listOf(
                "-Xms64m",
                "-Xmx256m",
                "-XX:+UseSerialGC"
            )
            environment = mapOf(
                "VTH_ENVIRONMENT" to "cloud"
            )
        }
    }
}