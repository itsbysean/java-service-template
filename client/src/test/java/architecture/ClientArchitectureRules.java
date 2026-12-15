package architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.lang.ArchRule;

/** Defines the architecture rules for remote service implementations. */
final class ClientArchitectureRules {
    private static final DescribedPredicate<JavaClass> IMPLEMENTATION =
            DescribedPredicate.describe(
                    "implementation or named role",
                    type ->
                            type.getSimpleName().endsWith("ServiceClient")
                                    || type.isInterface()
                                    || !type.getModifiers().contains(JavaModifier.ABSTRACT));

    private ClientArchitectureRules() {}

    /** Requires direct client service implementations to use the ServiceClient suffix. */
    static ArchRule serviceClientsMustUseServiceClientSuffix() {
        return classes()
                .that()
                .resideInAnyPackage("..service.client..")
                .and()
                .areTopLevelClasses()
                .and(IMPLEMENTATION)
                .should()
                .haveSimpleNameEndingWith("ServiceClient")
                .allowEmptyShould(true);
    }

    /** Requires direct client service implementation roles to be classes. */
    static ArchRule serviceClientsMustBeClasses() {
        return classes()
                .that()
                .resideInAnyPackage("..service.client..")
                .and()
                .areTopLevelClasses()
                .and(IMPLEMENTATION)
                .should()
                .notBeInterfaces()
                .allowEmptyShould(true);
    }

    /** Requires client implementations to match and implement their core service contracts. */
    static ArchRule serviceClientsMustMatchCoreContracts(final JavaClasses contractClasses) {
        return classes()
                .that()
                .resideInAnyPackage("..service.client..")
                .and()
                .areTopLevelClasses()
                .and(IMPLEMENTATION)
                .should(new ClientImplementationMatchesContract(contractClasses))
                .allowEmptyShould(true);
    }
}
