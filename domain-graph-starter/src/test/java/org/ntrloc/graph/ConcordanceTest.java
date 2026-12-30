/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.importer.ClassFileImporter;

/**
 * Every entry in the concordance names a class or member that still exists, and sits under its own class's section; so
 * a rename or removal fails here until the entry is moved or deleted.
 */
class ConcordanceTest {

    private static final Path REPO = Path.of("..");
    private static final Path CONCORDANCE = REPO.resolve("docs").resolve("concordance");
    private static final Pattern SECTION = Pattern.compile("^## ([\\w.-]+)\\s*$");
    private static final Pattern UI_ANCHOR = Pattern.compile("([\\w.-]+\\.(?:jsx?|css))(?:#(\\w+))?");
    private static final List<String> UI_MODULES = List.of("ntrloc-admin-ui", "ntrloc-default-ui", "ntrloc-ui-controls", "runtimes");
    private static final Pattern ENTRY = Pattern.compile("^### `([^`]+)`\\s*$");
    private static final Pattern ANCHOR = Pattern.compile("([\\w.]+)(?:#(\\w+)(?:\\(([^)]*)\\))?)?");

    private final JavaClasses classes = new ClassFileImporter().importPackages("org.ntrloc");

    @Test
    void everyEntryNamesSomethingThatExists() throws IOException {
        List<String> broken = new ArrayList<>();
        try (Stream<Path> files = Files.walk(CONCORDANCE)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".md") && !f.getFileName().toString().equals("README.md")).toList()) {
                broken.addAll(brokenEntries(file));
            }
        }
        assertThat(broken).as("concordance entries naming nothing that exists").isEmpty();
    }

    private List<String> brokenEntries(Path file) throws IOException {
        String relative = CONCORDANCE.relativize(file).toString().replace(file.getFileSystem().getSeparator(), "/");
        boolean ui = UI_MODULES.stream().anyMatch(module -> relative.startsWith(module + "/"));
        // Test packages' files are under test/, the same paths below it.
        String path = relative.substring(0, relative.length() - ".md".length()).replace("/", ".");
        String pkg = path.startsWith("test.") ? path.substring("test.".length()) : path;
        String uiDirectory = relative.substring(0, relative.length() - ".md".length());
        List<String> broken = new ArrayList<>();
        List<String> lines = Files.readAllLines(file);
        String section = null;
        for (int i = 0; i < lines.size(); i++) {
            Matcher heading = SECTION.matcher(lines.get(i));
            Matcher entry = ENTRY.matcher(lines.get(i));
            if (heading.matches()) {
                section = heading.group(1);
            } else if (entry.matches()) {
                String anchor = entry.group(1);
                String where = relative + ":" + (i + 1) + " " + anchor;
                if (section == null || !(anchor.equals(section) || anchor.startsWith(section + ".") || anchor.startsWith(section + "#"))) {
                    broken.add(where + " (not under its class's section)");
                } else if (ui ? !uiExists(uiDirectory, anchor) : !exists(pkg, anchor)) {
                    broken.add(where);
                }
            }
        }
        return broken;
    }

    // A UI file in that directory, and, if named, a top-level function, class or variable declared in it.
    private static boolean uiExists(String directory, String anchor) {
        Matcher m = UI_ANCHOR.matcher(anchor);
        if (!m.matches()) return false;
        Path source = REPO.resolve(directory).resolve(m.group(1));
        if (!Files.isRegularFile(source)) return false;
        if (m.group(2) == null) return true;
        try {
            String name = Pattern.quote(m.group(2));
            return Pattern.compile("(?m)^(?:export\\s+)?(?:default\\s+)?(?:async\\s+)?(?:function\\*?\\s+" + name + "\\b|class\\s+" + name
                    + "\\b|(?:const|let|var)\\s+" + name + "\\b)").matcher(Files.readString(source)).find();
        } catch (IOException e) {
            return false;
        }
    }

    private boolean exists(String pkg, String anchor) {
        Matcher m = ANCHOR.matcher(anchor);
        if (!m.matches()) return false;
        String className = pkg + "." + m.group(1).replace('.', '$');
        if (!classes.contain(className)) return false;
        JavaClass type = classes.get(className);
        String member = m.group(2);
        if (member == null) return true;
        if (m.group(3) == null) return type.tryGetField(member).isPresent();
        List<String> params = m.group(3).isBlank() ? List.of() : List.of(m.group(3).split("\\s*,\\s*"));
        Stream<? extends JavaCodeUnit> candidates = member.equals(type.getSimpleName()) ? type.getConstructors().stream()
                : type.getMethods().stream().filter(method -> method.getName().equals(member));
        return candidates.anyMatch(unit -> matches(unit, type, params));
    }

    /** A parameter is named by its type's simple name, or, for a type variable, by the variable's own name (T). */
    private static boolean matches(JavaCodeUnit unit, JavaClass type, List<String> params) {
        List<JavaClass> raw = unit.getRawParameterTypes();
        if (raw.size() != params.size()) return false;
        Set<String> typeVariables = new HashSet<>();
        unit.getTypeParameters().forEach(variable -> typeVariables.add(variable.getName()));
        type.getTypeParameters().forEach(variable -> typeVariables.add(variable.getName()));
        for (int i = 0; i < raw.size(); i++) {
            String named = params.get(i);
            if (!raw.get(i).getSimpleName().equals(named) && !typeVariables.contains(named)) return false;
        }
        return true;
    }
}
