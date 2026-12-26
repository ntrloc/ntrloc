/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process;

import org.flowable.common.engine.api.FlowableException;
import org.springframework.web.server.ResponseStatusException;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.bpmn.model.DataSpec;
import org.flowable.bpmn.model.IOSpecification;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.repository.Deployment;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.engine.runtime.ProcessInstance;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.ntrloc.graph.security.identity.principal.InternalPrincipalResolver;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.security.core.Authentication;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Deploys, lists, starts and deletes BPMN processes, for admins. */
@RestController
@RequestMapping("/api/admin/process")
public class ProcessAdminController {

    private static final String NO_SUCH_PROCESS = "No such process.";

    /**
     * A deployed process definition.
     *
     * @param id the definition's id, which encodes its key and version
     * @param key the process's key, shared by its versions
     * @param name the process's name
     * @param version the definition's version
     * @param deploymentId the deployment it came in
     */
    public record ProcessDefinitionView(String id, String key, String name, int version, String deploymentId) {}

    /**
     * A started process instance.
     *
     * @param id the instance's id
     * @param ended whether it ran to its end at once
     */
    public record ProcessInstanceView(String id, boolean ended) {}

    /**
     * variables is @Nullable, not just an empty-default map: a process with no ioSpecification at all should still
     * start with a body-less POST exactly as it always could, not force every caller to send "variables": {}.
     *
     * @param variables the variables to start the process with; may be absent
     */
    public record StartProcessRequest(@Nullable Map<String, Object> variables) {}

    private final RepositoryService repositoryService;
    private final RuntimeService runtimeService;
    private final ExternalPrincipalResolver principalResolver;
    private final WorkflowReferenceScanner referenceScanner;

    /**
     * Creates the controller.
     *
     * @param repositoryService the engine's deployments and definitions
     * @param runtimeService starts process instances
     * @param principalResolver who is asking
     * @param referenceScanner what refers to a process, before it's deleted
     */
    public ProcessAdminController(RepositoryService repositoryService, RuntimeService runtimeService,
                                  ExternalPrincipalResolver principalResolver, WorkflowReferenceScanner referenceScanner) {
        this.repositoryService = repositoryService;
        this.runtimeService = runtimeService;
        this.principalResolver = principalResolver;
        this.referenceScanner = referenceScanner;
    }

    @GetMapping("/definitions")
    ResponseEntity<List<ProcessDefinitionView>> getDefinitions() {
        List<ProcessDefinitionView> definitions = repositoryService.createProcessDefinitionQuery()
                .latestVersion()
                .list().stream()
                .map(this::toView)
                .toList();
        return ResponseEntity.ok(definitions);
    }

    // Full version history for one key, unlike getDefinitions() above (which now only shows each
    // key's latest via .latestVersion()) -- for a "Version History" panel in the editor. Same path
    // as deployNewVersion below, distinguished by HTTP method (GET vs POST), not a separate route.
    // Ordered oldest-to-newest since Flowable's own version numbers already encode that ordering.
    @GetMapping("/definitions/{key}/versions")
    ResponseEntity<List<ProcessDefinitionView>> getVersions(@PathVariable String key) {
        List<ProcessDefinitionView> versions = repositoryService.createProcessDefinitionQuery()
                .processDefinitionKey(key)
                .orderByProcessDefinitionVersion().asc()
                .list().stream()
                .map(this::toView)
                .toList();
        return ResponseEntity.ok(versions);
    }

    // id is a query param, not a path variable: Flowable's own definition ids follow the format
    // "<key>:<version>:<generatedId>" (e.g. "helloWorld:1:1"), and a literal colon in a path
    // *segment* 404s here even URL-encoded (Reactor Netty's URI parsing, ahead of Spring's own
    // routing -- confirmed empirically, not a Spring PathPattern quirk specific to this route).
    @GetMapping("/definitions/xml")
    Mono<ResponseEntity<String>> getDefinitionXml(@RequestParam String id) {
        return Mono.fromCallable(() -> {
                    try (InputStream in = repositoryService.getProcessModel(id)) {
                        return new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    }
                })
                .subscribeOn(Schedulers.boundedElastic())
                .map(xml -> ResponseEntity.ok().contentType(MediaType.APPLICATION_XML).body(xml));
    }

    /**
     * Saves a new process. A candidate key that collides with an existing process is replaced with a fresh one
     * throughout the XML, so a new process is never deployed as a version of another; the response says which key was
     * used.
     */
    @PostMapping("/definitions")
    ResponseEntity<?> createDefinition(@RequestParam String candidateKey, @RequestBody String xml) {
        try {
            String key = candidateKey;
            String body = xml;
            int attempts = 0;
            while (repositoryService.createProcessDefinitionQuery().processDefinitionKey(key).count() > 0) {
                if (++attempts > 20) {
                    throw new IllegalStateException("Could not allocate a unique process id.");
                }
                String nextKey = ShortIdGenerator.generate("p");
                body = body.replace(key, nextKey);
                key = nextKey;
            }
            Deployment deployment = repositoryService.createDeployment()
                    .name(key)
                    .addString(key + ".bpmn20.xml", body)
                    .deploy();
            ProcessDefinition definition = repositoryService.createProcessDefinitionQuery()
                    .deploymentId(deployment.getId())
                    .processDefinitionKey(key)
                    .singleResult();
            return ResponseEntity.ok(toView(definition));
        } catch (FlowableException | org.flowable.bpmn.exceptions.XMLException e) {
            throw FlowableRefusals.refusal(e, NO_SUCH_PROCESS, "The process couldn't be deployed. Check that it's valid BPMN.");
        }
    }

    /**
     * Deploys a new version of an existing process; Flowable numbers it. Any failure to deploy, a parse error included,
     * answers 400 with its message.
     */
    @PostMapping("/definitions/{key}/versions")
    ResponseEntity<?> deployNewVersion(@PathVariable String key, @RequestBody String xml) {
        try {
            Deployment deployment = repositoryService.createDeployment()
                    .name(key)
                    .addString(key + ".bpmn20.xml", xml)
                    .deploy();
            ProcessDefinition definition = repositoryService.createProcessDefinitionQuery()
                    .deploymentId(deployment.getId())
                    .processDefinitionKey(key)
                    .singleResult();
            return ResponseEntity.ok(toView(definition));
        } catch (FlowableException | org.flowable.bpmn.exceptions.XMLException e) {
            throw FlowableRefusals.refusal(e, NO_SUCH_PROCESS, "The process couldn't be deployed. Check that it's valid BPMN.");
        }
    }

    /**
     * Deletes every version of a process, and its running instances; refused with a 409 while a state machine still
     * names it.
     */
    @DeleteMapping("/definitions/{key}")
    ResponseEntity<?> deleteDefinition(@PathVariable String key) {
        List<String> references = referenceScanner.processReferences(key);
        if (!references.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot delete process \"" + key + "\" -- still referenced by "
                                    + String.join("; ", references) + ".");
        }
        List<String> deploymentIds = repositoryService.createProcessDefinitionQuery()
                .processDefinitionKey(key)
                .list().stream()
                .map(ProcessDefinition::getDeploymentId)
                .distinct()
                .toList();
        if (deploymentIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No such process");
        }
        for (String deploymentId : deploymentIds) {
            repositoryService.deleteDeployment(deploymentId, true);
        }
        return ResponseEntity.noContent().build();
    }

    /**
     * Runs the named version of a process to completion, synchronously; the id is a query parameter, as for
     * getDefinitionXml, since a colon in a path segment 404s.
     */
    @PostMapping("/definitions/start")
    ResponseEntity<?> startProcessInstance(@RequestParam String id, @RequestBody(required = false) StartProcessRequest request,
                                            Authentication authentication) {
        Map<String, Object> variables = request != null && request.variables() != null
                ? new HashMap<>(request.variables())
                : new HashMap<>();
        List<String> missing;
        try {
            missing = missingRequiredVariables(id, variables);
        } catch (FlowableException e) {
            // An unknown definition id fails here (repositoryService.getBpmnModel()), before the run below.
            throw FlowableRefusals.refusal(e, NO_SUCH_PROCESS, "The process couldn't be run.");
        }
        if (!missing.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing required variable(s): " + String.join(", ", missing));
        }
        // Always overwrites any "principal" the caller sent, so nobody can claim to be someone else; stored as the
        // user's id, re-resolved whenever the process needs it.
        NtrlocPrincipal principal = principalResolver.resolve(authentication);
        variables.put(InternalPrincipalResolver.PRINCIPAL_VARIABLE, principal.id().toString());
        try {
            ProcessInstance instance = runtimeService.startProcessInstanceById(id, variables);
            return ResponseEntity.ok(new ProcessInstanceView(instance.getId(), instance.isEnded()));
        } catch (FlowableException e) {
            throw FlowableRefusals.refusal(e, NO_SUCH_PROCESS, "The process couldn't be run.");
        }
    }

    /**
     * The process's required variables (its dataInputRefs) not given. Presence only: values aren't checked against
     * their declared types.
     */
    private List<String> missingRequiredVariables(String processDefinitionId, Map<String, Object> variables) {
        BpmnModel model = repositoryService.getBpmnModel(processDefinitionId);
        IOSpecification ioSpecification = model.getMainProcess().getIoSpecification();
        if (ioSpecification == null) {
            return List.of();
        }
        List<String> missing = new ArrayList<>();
        for (DataSpec dataInput : ioSpecification.getDataInputs()) {
            boolean required = ioSpecification.getDataInputRefs().contains(dataInput.getId());
            if (required && !variables.containsKey(dataInput.getName())) {
                missing.add(dataInput.getName());
            }
        }
        return missing;
    }

    private ProcessDefinitionView toView(ProcessDefinition definition) {
        return new ProcessDefinitionView(definition.getId(), definition.getKey(), definition.getName(),
                definition.getVersion(), definition.getDeploymentId());
    }
}
