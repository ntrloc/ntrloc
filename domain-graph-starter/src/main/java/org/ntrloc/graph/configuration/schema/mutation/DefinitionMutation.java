/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/** One change to the schema, applied in a batch by SchemaService.applyMutations. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = CreateItemDefinitionMutation.class,           name = "CREATE_ITEM"),
        @JsonSubTypes.Type(value = UpdateItemDefinitionMutation.class,           name = "UPDATE_ITEM"),
        @JsonSubTypes.Type(value = DeleteItemDefinitionMutation.class,           name = "DELETE_ITEM"),
        @JsonSubTypes.Type(value = ExpectItemDefinitionMutation.class,           name = "EXPECT_ITEM"),
        @JsonSubTypes.Type(value = SetDisplayBinaryMutation.class,               name = "SET_DISPLAY_BINARY"),
        @JsonSubTypes.Type(value = CreateTraitDefinitionMutation.class,          name = "CREATE_TRAIT"),
        @JsonSubTypes.Type(value = DeleteTraitDefinitionMutation.class,          name = "DELETE_TRAIT"),
        @JsonSubTypes.Type(value = UpdateTraitDefinitionMutation.class,          name = "UPDATE_TRAIT"),
        @JsonSubTypes.Type(value = ExpectTraitDefinitionMutation.class,          name = "EXPECT_TRAIT"),
        @JsonSubTypes.Type(value = ImplementTraitMutation.class,                 name = "IMPLEMENT_TRAIT"),
        @JsonSubTypes.Type(value = RemoveTraitMutation.class,                    name = "REMOVE_TRAIT"),
        @JsonSubTypes.Type(value = AddPropertyDefinitionMutation.class,          name = "ADD_PROPERTY"),
        @JsonSubTypes.Type(value = AddPropertyGroupDefinitionMutation.class,     name = "ADD_PROPERTY_GROUP"),
        @JsonSubTypes.Type(value = UpdatePropertyGroupDefinitionMutation.class,  name = "UPDATE_PROPERTY_GROUP"),
        @JsonSubTypes.Type(value = DeletePropertyGroupDefinitionMutation.class,  name = "DELETE_PROPERTY_GROUP"),
        @JsonSubTypes.Type(value = MovePropertyGroupDefinitionMutation.class,    name = "MOVE_PROPERTY_GROUP"),
        @JsonSubTypes.Type(value = UpdatePropertyDefinitionMutation.class,       name = "UPDATE_PROPERTY"),
        @JsonSubTypes.Type(value = DeletePropertyDefinitionMutation.class,       name = "DELETE_PROPERTY"),
        @JsonSubTypes.Type(value = MovePropertyDefinitionMutation.class,        name = "MOVE_PROPERTY"),
        @JsonSubTypes.Type(value = CreateLinkDefinitionMutation.class,           name = "CREATE_LINK"),
        @JsonSubTypes.Type(value = DeleteLinkDefinitionMutation.class,           name = "DELETE_LINK"),
        @JsonSubTypes.Type(value = UpdatePerspectiveDefinitionMutation.class,    name = "UPDATE_PERSPECTIVE"),
        @JsonSubTypes.Type(value = CreateBinaryLinkDefinitionMutation.class,     name = "CREATE_BINARY_LINK"),
        @JsonSubTypes.Type(value = DeleteBinaryLinkDefinitionMutation.class,     name = "DELETE_BINARY_LINK"),
        @JsonSubTypes.Type(value = UpdateBinaryLinkPerspectiveDefinitionMutation.class, name = "UPDATE_BINARY_LINK_PERSPECTIVE"),
        @JsonSubTypes.Type(value = ReplaceControlledListMutation.class,          name = "REPLACE_CONTROLLED_LIST"),
        @JsonSubTypes.Type(value = CreateControlledListMutation.class,           name = "CREATE_CONTROLLED_LIST"),
        @JsonSubTypes.Type(value = UpdateControlledListMutation.class,           name = "UPDATE_CONTROLLED_LIST"),
        @JsonSubTypes.Type(value = DeleteControlledListMutation.class,           name = "DELETE_CONTROLLED_LIST"),
        @JsonSubTypes.Type(value = ExpectControlledListMutation.class,           name = "EXPECT_CONTROLLED_LIST"),
        @JsonSubTypes.Type(value = SetPropertyControlledListMutation.class,      name = "SET_PROPERTY_CONTROLLED_LIST"),
        @JsonSubTypes.Type(value = CreateStateMachineMutation.class,             name = "CREATE_STATE_MACHINE"),
        @JsonSubTypes.Type(value = UpdateStateMachineMutation.class,             name = "UPDATE_STATE_MACHINE"),
        @JsonSubTypes.Type(value = DeleteStateMachineMutation.class,             name = "DELETE_STATE_MACHINE"),
        @JsonSubTypes.Type(value = SetStateMachineLayoutMutation.class,          name = "SET_STATE_MACHINE_LAYOUT"),
        @JsonSubTypes.Type(value = CreateStateMutation.class,                    name = "CREATE_STATE"),
        @JsonSubTypes.Type(value = UpdateStateMutation.class,                    name = "UPDATE_STATE"),
        @JsonSubTypes.Type(value = DeleteStateMutation.class,                    name = "DELETE_STATE"),
        @JsonSubTypes.Type(value = CreateTransitionMutation.class,               name = "CREATE_TRANSITION"),
        @JsonSubTypes.Type(value = UpdateTransitionMutation.class,               name = "UPDATE_TRANSITION"),
        @JsonSubTypes.Type(value = DeleteTransitionMutation.class,               name = "DELETE_TRANSITION"),
        @JsonSubTypes.Type(value = RestoreDefinitionMutation.class,              name = "RESTORE")
})
public sealed interface DefinitionMutation
        permits CreateItemDefinitionMutation, UpdateItemDefinitionMutation, DeleteItemDefinitionMutation, ExpectItemDefinitionMutation,
                SetDisplayBinaryMutation,
                CreateTraitDefinitionMutation, UpdateTraitDefinitionMutation, ExpectTraitDefinitionMutation, DeleteTraitDefinitionMutation,
                ImplementTraitMutation, RemoveTraitMutation,
                AddPropertyDefinitionMutation, AddPropertyGroupDefinitionMutation, UpdatePropertyGroupDefinitionMutation, DeletePropertyGroupDefinitionMutation, MovePropertyGroupDefinitionMutation,
                UpdatePropertyDefinitionMutation, DeletePropertyDefinitionMutation, MovePropertyDefinitionMutation,
                CreateLinkDefinitionMutation, DeleteLinkDefinitionMutation, UpdatePerspectiveDefinitionMutation,
                CreateBinaryLinkDefinitionMutation, DeleteBinaryLinkDefinitionMutation, UpdateBinaryLinkPerspectiveDefinitionMutation,
                ReplaceControlledListMutation,
                CreateControlledListMutation, UpdateControlledListMutation, DeleteControlledListMutation, ExpectControlledListMutation,
                SetPropertyControlledListMutation,
                CreateStateMachineMutation, UpdateStateMachineMutation, DeleteStateMachineMutation, SetStateMachineLayoutMutation,
                CreateStateMutation, UpdateStateMutation, DeleteStateMutation,
                CreateTransitionMutation, UpdateTransitionMutation, DeleteTransitionMutation,
                RestoreDefinitionMutation {
}
