package org.jahia.support.modulemanagement.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;

@GraphQLName("ModuleUpdateReason")
@GraphQLDescription("An update of updateModules that is skipped or applied unchecked, with the reason")
public class GqlModuleUpdateReason {

    private final String module;
    private final String reason;

    public GqlModuleUpdateReason(String module, String reason) {
        this.module = module;
        this.reason = reason;
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLName("module")
    @GraphQLDescription("The update, in the same form as the entries of modules")
    public String getModule() {
        return module;
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLName("reason")
    @GraphQLDescription("Why: the dependency that would be unmet after the batch, or why its dependencies were not all checked")
    public String getReason() {
        return reason;
    }
}
