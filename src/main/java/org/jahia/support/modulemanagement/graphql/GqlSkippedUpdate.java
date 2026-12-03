package org.jahia.support.modulemanagement.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;

@GraphQLName("SkippedModuleUpdate")
@GraphQLDescription("An update that updateModules skipped, because its module could not start after the update")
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
    @GraphQLDescription("Why the update is skipped, such as the dependency that would be missing")
    public String getReason() {
        return reason;
    }
}
