/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.script;

import groovy.lang.GroovyClassLoader;
import org.codehaus.groovy.control.CompilerConfiguration;
import org.codehaus.groovy.control.customizers.ImportCustomizer;
import org.codehaus.groovy.jsr223.GroovyScriptEngineFactory;
import org.codehaus.groovy.jsr223.GroovyScriptEngineImpl;

import javax.script.ScriptEngine;
import java.util.List;

/** A Groovy engine whose scripts import each configured package, as "import pkg.*" would. */
class ImportingGroovyScriptEngineFactory extends GroovyScriptEngineFactory {

    private final GroovyClassLoader classLoader;

    ImportingGroovyScriptEngineFactory(List<String> importPackages) {
        CompilerConfiguration compilerConfiguration = new CompilerConfiguration(CompilerConfiguration.DEFAULT);
        compilerConfiguration.addCompilationCustomizers(
                new ImportCustomizer().addStarImports(importPackages.toArray(new String[0])));
        this.classLoader = new GroovyClassLoader(Thread.currentThread().getContextClassLoader(), compilerConfiguration);
    }

    @Override
    public ScriptEngine getScriptEngine() {
        return new GroovyScriptEngineImpl(classLoader);
    }
}
