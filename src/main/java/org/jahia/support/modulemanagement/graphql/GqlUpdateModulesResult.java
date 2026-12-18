package org.jahia.support.modulemanagement.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;
import org.jahia.support.modulemanagement.UpdateModulesResult;

import java.util.List;
import java.util.Map;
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
    @GraphQLDescription("The update keys, <symbolic name>/<installed version> : <new version>, of the updates that were (or would be) applied")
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
    @GraphQLDescription("Updates left out of the script because a dependency would be unmet after the batch, with the reason")
    public List<GqlModuleUpdateReason> getSkipped() {
        return reasons(result.getSkipped());
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLName("unchecked")
    @GraphQLDescription("Updates in the script whose dependencies could not be checked, as their manifest could not be read or they require a module whose update installs an unknown version, with the reason")
    public List<GqlModuleUpdateReason> getUnchecked() {
        return reasons(result.getUnchecked());
    }

    @GraphQLField
    @GraphQLName("limitWarning")
    @GraphQLDescription("Set when a dry run found more modules to update than the limit maxModulesToUpdate: the real run will be refused unless the limit is raised or a super administrator forces it")
    public String getLimitWarning() {
        return result.getLimitWarning();
    }

    private static List<GqlModuleUpdateReason> reasons(Map<String, String> reasons) {
        return reasons.entrySet().stream()
                .map(e -> new GqlModuleUpdateReason(e.getKey(), e.getValue()))
                .collect(Collectors.toList());
    }
}
