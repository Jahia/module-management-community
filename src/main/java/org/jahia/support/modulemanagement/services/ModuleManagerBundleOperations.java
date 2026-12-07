package org.jahia.support.modulemanagement.services;

import org.jahia.services.modulemanager.BundleInfo;
import org.jahia.services.modulemanager.ModuleManager;
import org.jahia.services.modulemanager.OperationResult;
import org.jahia.settings.SettingsBean;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.Version;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** {@link SnapshotBundleInstaller.BundleOperations} backed by the Jahia module manager. */
final class ModuleManagerBundleOperations implements SnapshotBundleInstaller.BundleOperations {

    private final ModuleManager moduleManager;
    private final BundleContext bundleContext;

    ModuleManagerBundleOperations(ModuleManager moduleManager, BundleContext bundleContext) {
        this.moduleManager = moduleManager;
        this.bundleContext = bundleContext;
    }

    @Override
    public Map<Version, String> installedVersions(String symbolicName) {
        Map<Version, String> versions = new HashMap<>();
        for (Bundle bundle : bundleContext.getBundles()) {
            if (symbolicName.equals(bundle.getSymbolicName())) {
                versions.put(bundle.getVersion(), BundleInfo.fromBundle(bundle).getKey());
            }
        }
        return versions;
    }

    @Override
    public String install(Resource resource, Integer startLevel, boolean ignoreChecks) throws IOException {
        int level = startLevel != null ? startLevel : SettingsBean.getInstance().getModuleStartLevel();
        OperationResult result;
        try {
            result = moduleManager.install(Collections.singleton(resource), null, false, level, ignoreChecks);
        } catch (RuntimeException e) {
            throw new IOException("Cannot install bundle " + resource.getFilename(), e);
        }
        List<BundleInfo> infos = result != null ? result.getBundleInfos() : null;
        if (infos == null || infos.size() != 1) {
            throw new IOException("Cannot install bundle " + resource.getFilename()
                    + (result != null ? ": " + result.getMessage() : ""));
        }
        return infos.get(0).getKey();
    }

    @Override
    public void start(String bundleKey) throws IOException {
        try {
            moduleManager.start(bundleKey, null);
        } catch (RuntimeException e) {
            throw new IOException("Cannot start bundle " + bundleKey, e);
        }
    }

    @Override
    public void uninstall(String bundleKey) throws IOException {
        try {
            moduleManager.uninstall(bundleKey, null);
        } catch (RuntimeException e) {
            throw new IOException("Cannot uninstall bundle " + bundleKey, e);
        }
    }
}
