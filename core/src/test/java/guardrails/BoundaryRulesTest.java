package guardrails;

import static org.junit.jupiter.api.Assertions.*;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Exercise the shared rules once across all module roles. */
final class BoundaryRulesTest {
    @TempDir Path temporary;

    JavaClasses compile(String... sources) throws Exception {
        Path output = Files.createTempDirectory(temporary, "classes");
        var args = new ArrayList<String>();
        args.addAll(java.util.List.of("-d", output.toString()));
        for (int i = 0; i < sources.length; i += 2) {
            Path file = temporary.resolve(sources[i]);
            Files.createDirectories(file.getParent());
            Files.writeString(file, sources[i + 1]);
            args.add(file.toString());
        }
        assertEquals(
                0,
                ToolProvider.getSystemJavaCompiler()
                        .run(null, null, null, args.toArray(String[]::new)));
        var classes = new ClassFileImporter().importPath(output);
        assertFalse(classes.isEmpty(), "Fixture must contain classes");
        return classes;
    }

    @Test
    void misplacedRoleFails() throws Exception {
        var classes =
                compile(
                        "UserServiceImpl.java",
                        "package sample.other; public class UserServiceImpl {}");
        var result = BoundaryRules.boundaries("service").evaluate(classes);
        assertTrue(result.hasViolation());
        assertTrue(result.getFailureReport().toString().contains("wrong role package"));
    }

    @Test
    void nestedEntityNameFails() throws Exception {
        var classes =
                compile(
                        "Wrong.java",
                        "package sample.repository.entity.user; public class Wrong {}");
        assertTrue(
                BoundaryRules.boundaries("service")
                        .evaluate(classes)
                        .getFailureReport()
                        .toString()
                        .contains("entity name must end with Entity"));
    }

    @Test
    void coreModelCannotReferToContractThroughGenericReturn() throws Exception {
        var classes =
                compile(
                        "UserService.java",
                        "package sample.service; public interface UserService {}",
                        "User.java",
                        "package sample.model; public class User { public java.util.List<sample.service.UserService> users() { return null; }}");
        assertTrue(
                BoundaryRules.boundaries("core")
                        .evaluate(classes)
                        .getFailureReport()
                        .toString()
                        .contains("forbidden dependency"));
    }

    @Test
    void entityCannotExtendRepositoryBehavior() throws Exception {
        var classes =
                compile(
                        "Store.java",
                        "package sample.repository; public class Store {}",
                        "UserEntity.java",
                        "package sample.repository.entity; public class UserEntity extends sample.repository.Store {}");
        assertTrue(BoundaryRules.boundaries("service").evaluate(classes).hasViolation());
    }

    @Test
    void mapperMayUseEntityAndModel() throws Exception {
        var classes =
                compile(
                        "UserEntity.java",
                        "package sample.repository.entity; public class UserEntity {}",
                        "User.java",
                        "package sample.model; public class User {}",
                        "Mapping.java",
                        "package sample.mapper; public class Mapping { public sample.model.User map(sample.repository.entity.UserEntity entity) { return null; }}");
        assertFalse(BoundaryRules.boundaries("service").evaluate(classes).hasViolation());
    }

    @Test
    void mapperCannotTakeRepositoryParameter() throws Exception {
        var classes =
                compile(
                        "Store.java",
                        "package sample.repository; public class Store {}",
                        "Mapping.java",
                        "package sample.mapper; public class Mapping { public void map(sample.repository.Store store) {} }");
        assertTrue(BoundaryRules.boundaries("service").evaluate(classes).hasViolation());
    }

    @Test
    void standardOutputFails() throws Exception {
        var classes =
                compile(
                        "Output.java",
                        "package sample; public class Output { void run() { System.out.println(1); }}");
        assertTrue(BoundaryRules.standardStreams().evaluate(classes).hasViolation());
    }

    @Test
    void java25OutputFails() throws Exception {
        var classes =
                compile(
                        "Output.java",
                        "package sample; public class Output { void run() { java.lang.IO.println(1); }}");
        assertTrue(
                BoundaryRules.boundaries("service")
                        .evaluate(classes)
                        .getFailureReport()
                        .toString()
                        .contains("direct java.lang.IO"));
    }

    @Test
    void stackTraceOverloadFails() throws Exception {
        var classes =
                compile(
                        "Output.java",
                        "package sample; public class Output { void run(Throwable t, java.io.PrintWriter w) { t.printStackTrace(w); }}");
        assertTrue(
                BoundaryRules.boundaries("service")
                        .evaluate(classes)
                        .getFailureReport()
                        .toString()
                        .contains("direct stack trace"));
    }

    @Test
    void ordinaryCodePasses() throws Exception {
        var classes = compile("Helper.java", "package sample; public class Helper {}");
        assertFalse(BoundaryRules.boundaries("service").evaluate(classes).hasViolation());
        assertFalse(BoundaryRules.standardStreams().evaluate(classes).hasViolation());
    }

    @Test
    void exceptionCannotHoldServiceField() throws Exception {
        var classes =
                compile(
                        "UserService.java",
                        "package sample.service; public interface UserService {}",
                        "Failure.java",
                        "package sample.exception; public class Failure extends RuntimeException { sample.service.UserService service; }");
        assertTrue(BoundaryRules.boundaries("core").evaluate(classes).hasViolation());
    }

    @Test
    void entityCannotReturnEndpoint() throws Exception {
        var classes =
                compile(
                        "Endpoint.java",
                        "package sample.endpoint; public class Endpoint {}",
                        "UserEntity.java",
                        "package sample.repository.entity; public class UserEntity { public sample.endpoint.Endpoint get() { return null; }}");
        assertTrue(BoundaryRules.boundaries("service").evaluate(classes).hasViolation());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "service, repository.entity.user, UserEntity",
        "service, service.impl.user, UserServiceImpl",
        "client, service.client.user, UserServiceClient",
        "producer, producer.events, EventProducer"
    })
    void roleRequiresOwningModuleAndPackage(String owner, String pkg, String name)
            throws Exception {
        var classes =
                compile(name + ".java", "package sample." + pkg + "; public class " + name + " {}");
        BoundaryRules.boundaries(owner).check(classes);
        assertViolation("core", classes, "wrong role package");
        assertViolation(
                owner,
                compile(name + ".java", "package sample.other; public class " + name + " {}"),
                "wrong role package");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "service.impl, endpoint, HandlerServiceImpl",
        "repository, mapper, Store",
        "filter, repository, AuthFilter",
        "repository.entity, model, UserEntity"
    })
    void reverseDependenciesFail(String source, String target, String name) throws Exception {
        var classes =
                compile(
                        "Target.java",
                        "package sample." + target + "; public class Target {}",
                        name + ".java",
                        "package sample."
                                + source
                                + "; public class "
                                + name
                                + " { sample."
                                + target
                                + ".Target field; }");
        assertViolation("service", classes, "forbidden dependency");
    }

    @Test
    void coreRejectsLoggingAndFrameworks() throws Exception {
        assertViolation(
                "core",
                compile(
                        "Model.java",
                        "package sample.model; class Model { java.util.logging.Logger logger; }"),
                "forbidden dependency");
        assertViolation(
                "core",
                compile(
                        "Component.java",
                        "package org.springframework.stereotype; public @interface Component {}",
                        "Model.java",
                        "package sample.model; @org.springframework.stereotype.Component class Model {}"),
                "forbidden dependency");
    }

    @Test
    void consoleMethodReferencesFail() throws Exception {
        assertViolation(
                "service",
                compile(
                        "Output.java",
                        "class Output { java.util.function.Consumer<String> f = java.lang.IO::println; }"),
                "direct java.lang.IO");
        assertViolation(
                "service",
                compile(
                        "Output.java",
                        "class Output { java.util.function.Consumer<Throwable> f = Throwable::printStackTrace; }"),
                "direct stack trace");
    }

    private static void assertViolation(String module, JavaClasses classes, String reason) {
        var result = BoundaryRules.boundaries(module).evaluate(classes);
        assertTrue(result.hasViolation());
        assertTrue(result.getFailureReport().toString().contains(reason));
    }
}
