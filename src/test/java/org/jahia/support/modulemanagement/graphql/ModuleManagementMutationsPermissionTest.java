package org.jahia.support.modulemanagement.graphql;

import org.jahia.modules.graphql.provider.dxm.security.GraphQLRequiresPermission;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * The permission that the modulesManagement mutations ask of the caller, in both the standalone and the clustered schema.
 */
public class ModuleManagementMutationsPermissionTest {

    @Test
    public void modulesManagementMutationsRequireTheAdminPermission() throws NoSuchMethodException {
        assertEquals("admin", requiredPermission(ModuleManagementMutations.class));
        assertEquals("admin", requiredPermission(ClusteredModuleManagementMutations.class));
    }

    private static String requiredPermission(Class<?> graft) throws NoSuchMethodException {
        GraphQLRequiresPermission permission = graft.getMethod("modulesManagement").getAnnotation(GraphQLRequiresPermission.class);
        assertNotNull(graft.getSimpleName() + " declares no permission", permission);
        return permission.value();
    }
}
