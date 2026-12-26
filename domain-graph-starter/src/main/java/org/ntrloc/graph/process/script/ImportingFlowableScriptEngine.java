/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.script;

import org.flowable.common.engine.api.variable.VariableContainer;
import org.flowable.common.engine.impl.scripting.FlowableScriptEngine;
import org.flowable.common.engine.impl.scripting.FlowableScriptEvaluationRequest;
import org.flowable.common.engine.impl.scripting.FlowableScriptException;
import org.flowable.common.engine.impl.scripting.Resolver;
import org.flowable.common.engine.impl.scripting.ScriptEvaluation;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A script engine that lets JavaScript process scripts name classes in the configured packages without qualifying them,
 * by wrapping each script in a JavaImporter "with" block. Names already in scope are unaffected.
 */
class ImportingFlowableScriptEngine implements FlowableScriptEngine {

    private static final Set<String> JAVASCRIPT_LANGUAGES =
            Set.of("javascript", "js", "nashorn", "ecmascript");

    private final FlowableScriptEngine delegate;
    private final String javaImporterExpression;

    ImportingFlowableScriptEngine(FlowableScriptEngine delegate, List<String> importPackages) {
        this.delegate = delegate;
        this.javaImporterExpression = importPackages.isEmpty() ? null : importPackages.stream()
                .map(pkg -> "Packages." + pkg)
                .collect(Collectors.joining(", ", "new JavaImporter(", ")"));
    }

    @Override
    public FlowableScriptEvaluationRequest createEvaluationRequest() {
        return new ImportingEvaluationRequest(delegate.createEvaluationRequest());
    }

    private class ImportingEvaluationRequest implements FlowableScriptEvaluationRequest {

        private final FlowableScriptEvaluationRequest delegateRequest;
        private String language;

        ImportingEvaluationRequest(FlowableScriptEvaluationRequest delegateRequest) {
            this.delegateRequest = delegateRequest;
        }

        @Override
        public FlowableScriptEvaluationRequest language(String language) {
            // ScriptingEngines.evaluate() always calls .language(...) before .script(...) on the
            // same request -- relied on here so the wrapping decision below has the language
            // already available.
            this.language = language;
            delegateRequest.language(language);
            return this;
        }

        @Override
        public FlowableScriptEvaluationRequest script(String script) {
            boolean shouldWrap = javaImporterExpression != null && isJavaScriptFamily(language);
            delegateRequest.script(shouldWrap ? wrap(script) : script);
            return this;
        }

        private String wrap(String script) {
            return "with (" + javaImporterExpression + ") {\n" + script + "\n}";
        }

        private boolean isJavaScriptFamily(String language) {
            return language != null && JAVASCRIPT_LANGUAGES.contains(language.toLowerCase(Locale.ROOT));
        }

        @Override
        public FlowableScriptEvaluationRequest resolver(Resolver resolver) {
            delegateRequest.resolver(resolver);
            return this;
        }

        @Override
        public FlowableScriptEvaluationRequest scopeContainer(VariableContainer scopeContainer) {
            delegateRequest.scopeContainer(scopeContainer);
            return this;
        }

        @Override
        public FlowableScriptEvaluationRequest inputVariableContainer(VariableContainer inputVariableContainer) {
            delegateRequest.inputVariableContainer(inputVariableContainer);
            return this;
        }

        @Override
        public FlowableScriptEvaluationRequest storeScriptVariables() {
            delegateRequest.storeScriptVariables();
            return this;
        }

        @Override
        public ScriptEvaluation evaluate() throws FlowableScriptException {
            return delegateRequest.evaluate();
        }
    }
}
