import net.ltgt.gradle.errorprone.errorprone
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.toolchain.JavaLanguageVersion

plugins {
    base
    alias(libs.plugins.spotless)
    alias(libs.plugins.errorprone) apply false
}

repositories { mavenCentral() }

spotless {
    java {
        target("*/src/**/*.java")
        googleJavaFormat(libs.versions.googleJavaFormat.get()).aosp()
    }
}

val javaVersion = providers.gradleProperty("javaVersion").get().toInt()
val catalog = libs

subprojects {
    val module = this

    module.pluginManager.withPlugin("java-library") {
        module.pluginManager.apply("checkstyle")
        module.pluginManager.apply("net.ltgt.errorprone")
        module.extensions.configure<CheckstyleExtension> {
            toolVersion = catalog.versions.checkstyle.get()
        }
        module.tasks.withType<JavaCompile>().configureEach {
            options.errorprone {
                enabled.set(this@configureEach.name == "compileJava")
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
            add("compileOnlyApi", catalog.jspecify)
            add("errorprone", catalog.errorprone)
            add("errorprone", catalog.nullaway)
            add("testImplementation", platform(catalog.junit.bom))
            add("testImplementation", catalog.junit.jupiter)
            add("testImplementation", catalog.archunit)
            add("testRuntimeOnly", catalog.junit.launcher)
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

val checkModuleDependencies = tasks.register("checkModuleDependencies") {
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
