package org.jahia.support.modulemanagement.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;

@GraphQLName("SkippedModuleUpdate")
@GraphQLDescription("An update that updateModules left out of the script, because a dependency would be unmet after the batch")
public class GqlSkippedUpdate {

    private final String module;
    private final String reason;

    public GqlSkippedUpdate(String module, String reason) {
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
    @GraphQLDescription("Why the update is skipped: the dependency that its new version or a module that depends on it would miss")
    public String getReason() {
        return reason;
    }
}
