/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.script;

import org.flowable.common.engine.impl.scripting.FlowableScriptEngine;
import org.flowable.common.engine.impl.scripting.JSR223FlowableScriptEngine;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the FlowableScriptEngine ProcessEngineConfig pre-sets via config.setScriptEngine(...) so process scripts
 * (Groovy or JavaScript) can reference org.ntrloc.* classes by simple name -- see ImportingGroovyScriptEngineFactory
 * (Groovy) and ImportingFlowableScriptEngine (JavaScript) for the two, deliberately different, per-language mechanisms
 * this composes.
 */
public final class ProcessScriptEngineFactory {

    private ProcessScriptEngineFactory() {
    }

    /**
     * Builds the script engine.
     *
     * @param properties the packages scripts may name classes from
     * @return the engine
     */
    public static FlowableScriptEngine build(ProcessScriptProperties properties) {
        List<String> importPackages = properties.importPackages();
        failFastOnCollisions(importPackages);

        JSR223FlowableScriptEngine flowableScriptEngine = new JSR223FlowableScriptEngine();
        // Registered under "groovy", the name Flowable looks engines up by, so this factory is found instead of the
        // stock one.
        flowableScriptEngine.getScriptEngineManager()
                .registerEngineName("groovy", new ImportingGroovyScriptEngineFactory(importPackages));

        return new ImportingFlowableScriptEngine(flowableScriptEngine, importPackages);
    }

    /**
     * Fails at startup if two configured packages declare the same simple name: the two script languages would resolve
     * it differently.
     */
    private static void failFastOnCollisions(List<String> importPackages) {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter((_, _) -> true);

        Map<String, String> packageBySimpleName = new HashMap<>();
        for (String importPackage : importPackages) {
            var classes = scanner.findCandidateComponents(importPackage).stream()
                    .filter(candidate -> importPackage.equals(packageOf(candidate.getBeanClassName())))
                    .toList();
            // An entry naming no classes (a moved or misspelled package) would only fail when a script runs.
            if (classes.isEmpty()) {
                throw new IllegalStateException("graph.process.script.import-packages: '" + importPackage
                        + "' has no classes. Correct it, or remove it from the list.");
            }
            for (BeanDefinition beanDefinition : classes) {
                String className = beanDefinition.getBeanClassName();
                String simpleName = className.substring(className.lastIndexOf('.') + 1);
                String existingPackage = packageBySimpleName.putIfAbsent(simpleName, importPackage);
                if (existingPackage != null && !existingPackage.equals(importPackage)) {
                    throw new IllegalStateException(
                            "graph.process.script.import-packages: '" + simpleName + "' exists in both '"
                                    + existingPackage + "' and '" + importPackage
                                    + "' -- unqualified process-script resolution would be ambiguous. "
                                    + "Rename one of the classes, or remove one of the two packages from the list.");
                }
            }
        }
    }

    private static String packageOf(String className) {
        return className.substring(0, className.lastIndexOf('.'));
    }
}
