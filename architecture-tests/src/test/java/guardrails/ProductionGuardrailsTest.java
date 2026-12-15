package guardrails;

import static org.junit.jupiter.api.Assertions.*;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Checks the owning module output and guards against silently empty imports. */
final class ProductionGuardrailsTest {
    @Test
    void productionBoundariesAndOutput() throws Exception {
        String configured = System.getProperty("architectureTest.mainClassesDirs");
        assertNotNull(configured, "Missing main output configuration");
        var paths =
                Arrays.stream(configured.split(Pattern.quote(File.pathSeparator)))
                        .map(Path::of)
                        .toList();
        assertFalse(paths.isEmpty());
        Path compiled = Path.of(System.getProperty("architectureTest.compiled"));
        assertEquals(java.util.List.of(compiled), paths, "Unexpected Java output paths");
        Set<String> expected = new HashSet<>();
        if (Files.isDirectory(compiled)) {
            try (var files = Files.walk(compiled)) {
                files.filter(p -> p.toString().endsWith(".class"))
                        .forEach(
                                p -> {
                                    String name =
                                            compiled.relativize(p)
                                                    .toString()
                                                    .replace(File.separatorChar, '.');
                                    if (!name.equals("module-info.class"))
                                        expected.add(name.substring(0, name.length() - 6));
                                });
            }
        }
        Path sources = Path.of(System.getProperty("architectureTest.sources"));
        if (Files.isDirectory(sources)) {
            try (var files = Files.walk(sources)) {
                boolean hasTypes =
                        files.map(p -> p.getFileName().toString())
                                .anyMatch(
                                        n ->
                                                n.endsWith(".java")
                                                        && !n.equals("package-info.java")
                                                        && !n.equals("module-info.java"));
                if (hasTypes) {
                    assertTrue(
                            expected.stream().anyMatch(n -> !n.endsWith("package-info")),
                            "Missing compiled types");
                }
            }
        }
        JavaClasses classes = new ClassFileImporter().importPaths(paths);
        Set<String> actual = new HashSet<>();
        classes.forEach(type -> actual.add(type.getName()));
        assertEquals(expected, actual, "Imported classes must equal the owning main output");
        BoundaryRules.boundaries(System.getProperty("architectureTest.module")).check(classes);
        BoundaryRules.standardStreams().check(classes);
    }
}
