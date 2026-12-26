/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.type;

import org.ntrloc.graph.configuration.schema.history.SchemaRemovals;
import org.ntrloc.graph.configuration.schema.list.AllowedControlledListValue;
import org.ntrloc.graph.configuration.schema.list.ControlledListService;
import org.springframework.web.server.ResponseStatusException;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.mutation.CreateControlledListMutation;
import org.ntrloc.graph.configuration.schema.mutation.DefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.NewControlledListReference;
import org.ntrloc.graph.configuration.schema.mutation.SetPropertyControlledListMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdateControlledListMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** The schema, for admins: reading it, changing it, its controlled lists, and its removals. */
@RestController
@RequestMapping("/api/admin/schema")
public class SchemaAdminController {

    /**
     * A controlled list, with its values.
     *
     * @param listId the list
     * @param name its name
     * @param valueType its values' type
     * @param values its values
     */
    public record ControlledListResponse(UUID listId, String name, PropertyType valueType, List<AllowedControlledListValue> values) {}

    private final SchemaService schemaService;
    private final ControlledListService controlledListService;
    private final SchemaRemovals removals;

    /**
     * Creates the controller.
     *
     * @param schemaService reads and changes the schema
     * @param controlledListService reads controlled lists
     * @param removals the removals, and restoring them
     */
    public SchemaAdminController(SchemaService schemaService, ControlledListService controlledListService,
                                  SchemaRemovals removals) {
        this.schemaService = schemaService;
        this.controlledListService = controlledListService;
        this.removals = removals;
    }

    @GetMapping
    ResponseEntity<AdminSchemaView> getAdminSchema() {
        return ResponseEntity.ok(schemaService.getAdminSchema());
    }

    /** What's been removed and can be restored (a RESTORE mutation), with its history. */
    @GetMapping("/removals")
    ResponseEntity<List<SchemaRemovals.Removal>> getRemovals() {
        return ResponseEntity.ok(removals.all());
    }

    /**
     * Fetch one list's values by list id -- the schema editor's controlled-list detail pane lazy-loads values here
     * (AdminSchemaView.controlledLists carries only name/valueCount/usedBy).
     */
    @GetMapping("/controlled-lists/{listId}")
    ResponseEntity<ControlledListResponse> getControlledListById(@PathVariable UUID listId) {
        return controlledListService.getListById(listId)
                .map(list -> ResponseEntity.ok(new ControlledListResponse(list.id(), list.name(), list.valueType(),
                        controlledListService.getValues(list.id(), list.valueType()))))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such controlled list"));
    }

    @GetMapping("/properties/{propertyId}/controlled-list")
    ResponseEntity<ControlledListResponse> getControlledList(@PathVariable UUID propertyId) {
        return controlledListService.getListForProperty(propertyId)
                .map(list -> {
                    var values = controlledListService.getValues(list.id(), list.valueType());
                    return ResponseEntity.ok(new ControlledListResponse(list.id(), list.name(), list.valueType(), values));
                })
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such controlled list"));
    }

    @PostMapping("/mutations")
    ResponseEntity<Void> applyMutations(@RequestBody List<DefinitionMutation> mutations) {
        schemaService.applyMutations(mutations);
        return ResponseEntity.noContent().build();
    }

    /**
     * A new controlled list for a property.
     *
     * @param propertyId the property
     * @param name the list's name
     * @param values its values
     */
    public record CreateControlledListRequest(UUID propertyId, String name, List<Entry> values) {
        /**
         * One value, with its label.
         *
         * @param value the value
         * @param label its label
         */
        public record Entry(String value, String label) {}
    }

    /**
     * Sets a property's controlled list, replacing any it has, through a schema mutation like every other schema write.
     */
    @PutMapping("/properties/{propertyId}/controlled-list")
    ResponseEntity<ControlledListResponse> createOrReplaceControlledList(
            @PathVariable UUID propertyId, @RequestBody CreateControlledListRequest body) {
        var existing = controlledListService.getListForProperty(propertyId);
        if (existing.isPresent()) {
            schemaService.applyMutations(List.of(new UpdateControlledListMutation(existing.get().id(), null,
                    body.values().stream()
                            .map(e -> new UpdateControlledListMutation.Entry(e.value(), e.label()))
                            .toList())));
        } else {
            // Create and attach in the one batch -- the second mutation references the first by its own refId
            // (NewControlledListReference) rather than this endpoint needing to look the new list back up by name in
            // between, the way two separate applyMutations calls would.
            String refId = UUID.randomUUID().toString();
            schemaService.applyMutations(List.of(
                    new CreateControlledListMutation(refId, body.name(), PropertyType.STRING,
                            body.values().stream()
                                    .map(e -> new CreateControlledListMutation.Entry(e.value(), e.label()))
                                    .toList()),
                    new SetPropertyControlledListMutation(propertyId, new NewControlledListReference(refId))));
        }
        var finalList = controlledListService.getListForProperty(propertyId).orElseThrow();
        var values = controlledListService.getValues(finalList.id(), finalList.valueType());
        return ResponseEntity.status(HttpStatus.OK)
                .body(new ControlledListResponse(finalList.id(), finalList.name(), finalList.valueType(), values));
    }

}
