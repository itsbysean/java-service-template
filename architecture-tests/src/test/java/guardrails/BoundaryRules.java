package guardrails;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

/** Framework-neutral rules applied only to explicitly imported production classes. */
final class BoundaryRules {
    private BoundaryRules() {}

    private enum Role {
        SERVER("ServiceImpl", "service", "service.impl"),
        CLIENT("ServiceClient", "client", "service.client"),
        ENTITY("Entity", "service", "repository.entity"),
        PRODUCER("Producer", "producer", "producer");
        final String suffix, module, path;

        Role(String suffix, String module, String path) {
            this.suffix = suffix;
            this.module = module;
            this.path = path;
        }
    }

    static boolean role(String packageName, String role) {
        return ("." + packageName + ".").contains("." + role + ".");
    }

    static ArchRule boundaries(String module) {
        return classes()
                .should(
                        new ArchCondition<JavaClass>(
                                "respect role placement and dependency boundaries") {
                            @Override
                            public void check(JavaClass type, ConditionEvents events) {
                                checkPlacement(module, type, events);
                                for (var dependency : type.getDirectDependenciesFromSelf()) {
                                    if (forbidden(
                                            module,
                                            type.getPackageName(),
                                            dependency.getTargetClass())) {
                                        violation(
                                                type,
                                                events,
                                                "forbidden dependency: "
                                                        + dependency.getDescription());
                                    }
                                }
                                var calls =
                                        java.util.stream.Stream.concat(
                                                type.getMethodCallsFromSelf().stream(),
                                                type.getMethodReferencesFromSelf().stream());
                                calls.forEach(call -> checkOutput(type, events, call));
                            }
                        })
                .allowEmptyShould(true);
    }

    private static void checkOutput(
            JavaClass type,
            ConditionEvents events,
            com.tngtech.archunit.core.domain.JavaAccess<?> call) {
        if (call.getTargetOwner().getName().equals("java.lang.IO")) {
            violation(type, events, "direct java.lang.IO access: " + call.getDescription());
        }
        if (call.getName().equals("printStackTrace")
                && call.getTargetOwner().isAssignableTo(Throwable.class)) {
            violation(type, events, "direct stack trace output: " + call.getDescription());
        }
    }

    private static void checkPlacement(String module, JavaClass type, ConditionEvents events) {
        if (!type.isTopLevelClass() || type.getSimpleName().equals("package-info")) return;
        for (Role role : Role.values()) {
            if (type.getSimpleName().endsWith(role.suffix)
                    && (!module.equals(role.module) || !role(type.getPackageName(), role.path))) {
                violation(type, events, "wrong role package: " + role.module + "/" + role.path);
            }
        }
        if (module.equals("service")
                && role(type.getPackageName(), "repository.entity")
                && !type.getSimpleName().endsWith("Entity")) {
            violation(type, events, "entity name must end with Entity");
        }
    }

    private static boolean forbidden(String module, String source, JavaClass dependency) {
        String target = dependency.getPackageName();
        if (module.equals("core")) {
            return infrastructure(target, dependency.getName())
                    || ((role(source, "model") || role(source, "exception"))
                            && role(target, "service"));
        }
        if (!module.equals("service")) return false;
        if (role(source, "service.impl") && role(target, "endpoint")) return true;
        if (role(source, "filter") && role(target, "repository")) return true;
        if (role(source, "repository") && role(target, "mapper")) return true;
        boolean entity = role(source, "repository.entity");
        if (entity && role(target, "model")) return true;
        if (!entity && !role(source, "mapper")) return false;
        return role(target, "endpoint")
                || role(target, "service.impl")
                || (role(target, "repository") && !role(target, "repository.entity"));
    }

    private static boolean infrastructure(String pkg, String type) {
        return type.equals("java.lang.System$Logger")
                || java.util.stream.Stream.of(
                                "java.util.logging",
                                "org.slf4j",
                                "org.apache.logging.log4j",
                                "ch.qos.logback",
                                "org.springframework",
                                "jakarta.persistence",
                                "jakarta.ws.rs",
                                "org.hibernate",
                                "io.quarkus",
                                "io.micronaut",
                                "org.apache.kafka")
                        .anyMatch(prefix -> pkg.equals(prefix) || pkg.startsWith(prefix + "."));
    }

    static ArchRule standardStreams() {
        return NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS.allowEmptyShould(true);
    }

    private static void violation(JavaClass type, ConditionEvents events, String reason) {
        events.add(SimpleConditionEvent.violated(type, type.getName() + ": " + reason));
    }
}
