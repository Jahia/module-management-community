package org.jahia.support.modulemanagement.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;
import org.jahia.support.modulemanagement.UpdateModulesResult;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@GraphQLName("UpdateModulesResult")
@GraphQLDescription("Result of an updateModules operation")
public class GqlUpdateModulesResult {

    private final UpdateModulesResult result;

    public GqlUpdateModulesResult(UpdateModulesResult result) {
        this.result = result;
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLName("modules")
    @GraphQLDescription("List of module symbolic names that were (or would be) updated")
    public Set<String> getModules() {
        return result.getModules();
    }

    @GraphQLField
    @GraphQLName("yamlScript")
    @GraphQLDescription("The generated provisioning YAML script. In dry-run mode no changes are applied; in live mode this script was written to the patches folder.")
    public String getYamlScript() {
        return result.getYamlScript();
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLName("skipped")
    @GraphQLDescription("Updates left out of the script because their module could not start after the update, with the reason")
    public List<GqlSkippedUpdate> getSkipped() {
        return result.getSkipped().entrySet().stream()
                .map(e -> new GqlSkippedUpdate(e.getKey(), e.getValue()))
                .collect(Collectors.toList());
    }
}
