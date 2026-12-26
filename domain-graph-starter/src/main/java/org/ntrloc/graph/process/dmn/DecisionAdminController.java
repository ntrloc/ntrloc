/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.dmn;

import org.flowable.common.engine.api.FlowableException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.flowable.dmn.api.DmnDecision;
import org.flowable.dmn.api.DmnDeployment;
import org.flowable.dmn.api.DmnRepositoryService;
import org.ntrloc.graph.process.ShortIdGenerator;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Deploys, lists and deletes DMN decisions, for admins: ProcessAdminController's counterpart. */
@RestController
@RequestMapping("/api/admin/dmn")
public class DecisionAdminController {

    /**
     * A deployed decision definition.
     *
     * @param id the definition's id, which encodes its key and version
     * @param key the decision's key, shared by its versions
     * @param name the decision's name
     * @param version the definition's version
     * @param deploymentId the deployment it came in
     */
    public record DecisionDefinitionView(String id, String key, String name, int version, String deploymentId) {}

    private final DmnRepositoryService dmnRepositoryService;
    /**
     * Creates the controller.
     *
     * @param dmnRepositoryService the DMN engine's deployments and definitions
     */
    public DecisionAdminController(DmnRepositoryService dmnRepositoryService) {
        this.dmnRepositoryService = dmnRepositoryService;
    }

    @GetMapping("/decisions")
    ResponseEntity<List<DecisionDefinitionView>> getDecisions() {
        List<DecisionDefinitionView> decisions = dmnRepositoryService.createDecisionQuery()
                .list().stream()
                .map(this::toView)
                .toList();
        return ResponseEntity.ok(decisions);
    }

    /**
     * id is a query param, not a path variable -- same reasoning as ProcessAdminController's getDefinitionXml: decision
     * ids follow the same "<key>:<version>:<generatedId>" shape, and a literal colon in a path segment 404s (Reactor
     * Netty's URI parsing, ahead of Spring routing).
     */
    @GetMapping("/decisions/xml")
    Mono<ResponseEntity<String>> getDecisionXml(@RequestParam String id) {
        return Mono.fromCallable(() -> {
                    try (InputStream in = dmnRepositoryService.getDmnResource(id)) {
                        return new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    }
                })
                .subscribeOn(Schedulers.boundedElastic())
                .map(xml -> ResponseEntity.ok().contentType(MediaType.APPLICATION_XML).body(xml));
    }

    /**
     * Saves a new decision table. A candidate key that collides with an existing one is replaced with a fresh one
     * throughout the XML, so a new table is never deployed as a version of another; the response says which key was
     * used.
     */
    @PostMapping("/decisions")
    ResponseEntity<?> createDecision(@RequestParam String candidateKey, @RequestBody String xml) {
        try {
            String key = candidateKey;
            String body = xml;
            int attempts = 0;
            while (dmnRepositoryService.createDecisionQuery().decisionKey(key).count() > 0) {
                if (++attempts > 20) {
                    throw new IllegalStateException("Could not allocate a unique decision key.");
                }
                String nextKey = ShortIdGenerator.generate("d");
                body = body.replace(key, nextKey);
                key = nextKey;
            }
            DmnDeployment deployment = dmnRepositoryService.createDeployment()
                    .name(key)
                    .addString(key + ".dmn", body)
                    .deploy();
            DmnDecision decision = dmnRepositoryService.createDecisionQuery()
                    .deploymentId(deployment.getId())
                    .decisionKey(key)
                    .singleResult();
            return ResponseEntity.ok(toView(decision));
        } catch (FlowableException | org.flowable.dmn.xml.exception.DmnXMLException e) {
            throw org.ntrloc.graph.process.FlowableRefusals.refusal(e, "No such decision table.",
                    "The decision table couldn't be deployed. Check that it's valid DMN.");
        }
    }

    /**
     * Deploys a new version of an existing decision table; Flowable numbers it. Any failure to deploy answers 400 with
     * its message.
     */
    @PostMapping("/decisions/{key}/versions")
    ResponseEntity<?> deployNewVersion(@PathVariable String key, @RequestBody String xml) {
        try {
            DmnDeployment deployment = dmnRepositoryService.createDeployment()
                    .name(key)
                    .addString(key + ".dmn", xml)
                    .deploy();
            DmnDecision decision = dmnRepositoryService.createDecisionQuery()
                    .deploymentId(deployment.getId())
                    .decisionKey(key)
                    .singleResult();
            return ResponseEntity.ok(toView(decision));
        } catch (FlowableException | org.flowable.dmn.xml.exception.DmnXMLException e) {
            throw org.ntrloc.graph.process.FlowableRefusals.refusal(e, "No such decision table.",
                    "The decision table couldn't be deployed. Check that it's valid DMN.");
        }
    }

    /**
     * Deletes every deployed version of this decision key. Unlike BPMN there's no cascade concept (a decision has no
     * running "instances"); a plain per-deployment delete is all it takes.
     */
    @DeleteMapping("/decisions/{key}")
    ResponseEntity<?> deleteDecision(@PathVariable String key) {
        List<String> deploymentIds = dmnRepositoryService.createDecisionQuery()
                .decisionKey(key)
                .list().stream()
                .map(DmnDecision::getDeploymentId)
                .distinct()
                .toList();
        if (deploymentIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No such decision table");
        }
        deploymentIds.forEach(dmnRepositoryService::deleteDeployment);
        return ResponseEntity.noContent().build();
    }

    private DecisionDefinitionView toView(DmnDecision decision) {
        return new DecisionDefinitionView(decision.getId(), decision.getKey(), decision.getName(),
                decision.getVersion(), decision.getDeploymentId());
    }
}
