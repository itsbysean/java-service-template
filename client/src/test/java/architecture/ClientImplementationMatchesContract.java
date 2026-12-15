package architecture;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

/** Checks the name-derived core contract of a client implementation. */
final class ClientImplementationMatchesContract extends ArchCondition<JavaClass> {

    private static final String IMPLEMENTATION_PACKAGE_SUFFIX = ".client";
    private static final String IMPLEMENTATION_NAME_SUFFIX = "Client";
    private static final String SERVICE_NAME_SUFFIX = "ServiceClient";

    private final JavaClasses contractClasses;

    ClientImplementationMatchesContract(final JavaClasses contractClasses) {
        super("implement their derived core service contract");
        this.contractClasses = contractClasses;
    }

    @Override
    public void check(final JavaClass implementation, final ConditionEvents events) {
        final String implementationName = implementation.getName();
        final String simpleName = implementation.getSimpleName();
        if (!simpleName.endsWith(SERVICE_NAME_SUFFIX)) {
            events.add(
                    SimpleConditionEvent.violated(
                            implementation,
                            implementationName
                                    + " does not have a valid ServiceClient suffix, so its core contract cannot be derived"));
            return;
        }

        final String packageName = implementation.getPackageName();
        final String marker = ".service" + IMPLEMENTATION_PACKAGE_SUFFIX;
        final int markerIndex = packageName.lastIndexOf(marker);
        if (markerIndex < 0
                || !(packageName.endsWith(marker)
                        || packageName.startsWith(marker + ".", markerIndex))) {
            events.add(
                    SimpleConditionEvent.violated(
                            implementation,
                            implementationName
                                    + " is not in a direct service.client package, so its core contract cannot be derived"));
            return;
        }

        final String contractPackage =
                packageName.substring(0, markerIndex)
                        + ".service"
                        + packageName.substring(markerIndex + marker.length());
        final String contractSimpleName =
                simpleName.substring(0, simpleName.length() - IMPLEMENTATION_NAME_SUFFIX.length());
        final String contractName = contractPackage + "." + contractSimpleName;

        if (!contractClasses.contain(contractName)) {
            events.add(
                    SimpleConditionEvent.violated(
                            implementation,
                            implementationName
                                    + " has no core service contract named "
                                    + contractName));
            return;
        }

        final JavaClass contract = contractClasses.get(contractName);
        if (!contract.isInterface()
                || !contract.getModifiers()
                        .contains(com.tngtech.archunit.core.domain.JavaModifier.PUBLIC)) {
            events.add(
                    SimpleConditionEvent.violated(
                            implementation,
                            implementationName
                                    + " derives "
                                    + contractName
                                    + ", but that core contract is not a public interface"));
            return;
        }

        final boolean assignableToContract =
                implementation.getAllClassesSelfIsAssignableTo().stream()
                        .anyMatch(assignableType -> assignableType.getName().equals(contractName));
        if (!assignableToContract) {
            events.add(
                    SimpleConditionEvent.violated(
                            implementation,
                            implementationName
                                    + " is not assignable to its core service contract "
                                    + contractName));
        }
    }
}
