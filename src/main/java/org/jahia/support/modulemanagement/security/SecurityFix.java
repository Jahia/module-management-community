package org.jahia.support.modulemanagement.security;

import java.util.List;

/**
 * An installed module with known security issues, and the lowest version that fixes all of them.
 */
public final class SecurityFix {

    private final String moduleName;
    private final String installedVersion;
    private final String fixedVersion;
    private final List<String> advisories;

    public SecurityFix(String moduleName, String installedVersion, String fixedVersion, List<String> advisories) {
        this.moduleName = moduleName;
        this.installedVersion = installedVersion;
        this.fixedVersion = fixedVersion;
        this.advisories = List.copyOf(advisories);
    }

    public String getModuleName() {
        return moduleName;
    }

    /** @return the version that the security report describes; the module can have changed since */
    public String getInstalledVersion() {
        return installedVersion;
    }

    public String getFixedVersion() {
        return fixedVersion;
    }

    public List<String> getAdvisories() {
        return advisories;
    }
}
