import net.ltgt.gradle.errorprone.errorprone
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.toolchain.JavaLanguageVersion

plugins {
    base
    id("com.diffplug.spotless") version "8.8.0"
    id("net.ltgt.errorprone") version "4.3.0" apply false
}

repositories { mavenCentral() }

spotless {
    java {
        target("*/src/**/*.java")
        googleJavaFormat("1.28.0").aosp()
    }
}

val javaVersion = providers.gradleProperty("javaVersion").get().toInt()
val archUnitVersion = providers.gradleProperty("archUnitVersion").get()
val junitVersion = providers.gradleProperty("junitVersion").get()

subprojects {
    val module = this

    module.pluginManager.withPlugin("java-library") {
        module.pluginManager.apply("checkstyle")
        module.pluginManager.apply("net.ltgt.errorprone")
        module.extensions.configure<CheckstyleExtension> {
            toolVersion = "10.21.4"
        }
        module.tasks.withType<JavaCompile>().configureEach {
            options.errorprone {
                isEnabled.set(this@configureEach.name == "compileJava")
                error("NullAway")
                option("NullAway:AnnotatedPackages", "dev.nexcraft")
                option("NullAway:JSpecifyMode", "true")
            }
        }
        module.extensions.configure<JavaPluginExtension> {
            toolchain {
                languageVersion = JavaLanguageVersion.of(javaVersion)
            }
        }

        module.repositories {
            mavenCentral()
        }

        module.dependencies {
            add("compileOnlyApi", "org.jspecify:jspecify:1.0.0")
            add("errorprone", "com.google.errorprone:error_prone_core:2.45.0")
            add("errorprone", "com.uber.nullaway:nullaway:0.13.1")
            add("testImplementation", platform("org.junit:junit-bom:$junitVersion"))
            add("testImplementation", "org.junit.jupiter:junit-jupiter")
            add("testImplementation", "com.tngtech.archunit:archunit-junit5:$archUnitVersion")
            add("testRuntimeOnly", "org.junit.platform:junit-platform-launcher")
        }

        val mainClassesDirs = module.extensions
            .getByType<SourceSetContainer>()
            .named("main")
            .get()
            .output
            .classesDirs

        module.extensions.getByType<SourceSetContainer>().named("test") {
            java.srcDir(rootProject.file("architecture-tests/src/test/java"))
        }

        module.tasks.withType<Test>().configureEach {
            useJUnitPlatform()
            systemProperty("architectureTest.module", module.name)
            systemProperty("architectureTest.sources", module.file("src/main/java").absolutePath)
            val compiled = module.tasks.named<JavaCompile>("compileJava").get().destinationDirectory
            systemProperty("architectureTest.compiled", compiled.get().asFile.absolutePath)
            systemProperty("architectureTest.mainClassesDirs", mainClassesDirs.asPath)
            if (module.path == ":service" || module.path == ":client") {
                val contractClassesDirs = project(":core")
                    .extensions
                    .getByType<SourceSetContainer>()
                    .named("main")
                    .get()
                    .output
                    .classesDirs

                dependsOn(project(":core").tasks.named("classes"))
                systemProperty("architectureTest.contractClassesDirs", contractClassesDirs.asPath)
                inputs.files(contractClassesDirs)
            }
        }
    }
}

val checkModuleDependencies by tasks.registering {
    doLast {
        subprojects.forEach { module ->
            val actual = module.configurations.getByName("compileClasspath")
                .allDependencies.withType<ProjectDependency>().map { it.path }.toSet() +
                module.configurations.getByName("runtimeClasspath")
                    .allDependencies.withType<ProjectDependency>().map { it.path }
            val expected = if (module.path == ":core") emptySet() else setOf(":core")
            check(actual == expected) { "${module.path} must depend on $expected, found $actual" }
        }
    }
}
tasks.check { dependsOn(checkModuleDependencies) }
