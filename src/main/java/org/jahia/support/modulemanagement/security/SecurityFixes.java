package org.jahia.support.modulemanagement.security;

import org.eclipse.aether.util.version.GenericVersionScheme;
import org.eclipse.aether.version.InvalidVersionSpecificationException;
import org.eclipse.aether.version.VersionScheme;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceReference;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the security fixes from the module security-updates, which is optional. The calls use reflection: an import of
 * its API package, even a dynamic one, would keep this bundle wired to the version of security-updates first seen, and
 * hide the service of a version installed later.
 */
public final class SecurityFixes {

    /** The service of security-updates 1.3.0 and later. */
    private static final String SERVICE = "org.jahia.community.securityupdates.api.SecurityUpdates";

    private SecurityFixes() {
    }

    /**
     * @return true when security-updates runs; {@link #read} can still find no recent security feed
     */
    public static boolean isAvailable(BundleContext bundleContext) {
        return bundleContext.getServiceReference(SERVICE) != null;
    }

    /**
     * @return one fix for each installed module with known security issues
     * @throws SecurityFixesUnavailableException when security-updates does not run, or has no recent security feed
     */
    public static List<SecurityFix> read(BundleContext bundleContext) throws SecurityFixesUnavailableException {
        ServiceReference<?> reference = bundleContext.getServiceReference(SERVICE);
        Object service = reference == null ? null : bundleContext.getService(reference);
        if (service == null) {
            throw new SecurityFixesUnavailableException("the module security-updates 1.3.0 or later is not running");
        }
        try {
            return readReport(service);
        } catch (InvocationTargetException e) {
            throw new SecurityFixesUnavailableException("the module security-updates failed: " + e.getCause(), e.getCause());
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            throw new SecurityFixesUnavailableException("this version of the module security-updates is not supported: " + e, e);
        } finally {
            bundleContext.ungetService(reference);
        }
    }

    private static List<SecurityFix> readReport(Object service) throws ReflectiveOperationException, SecurityFixesUnavailableException {
        // The class of the service is not public: its method is called through the public interface
        Object report = Class.forName(SERVICE, false, service.getClass().getClassLoader()).getMethod("getReport").invoke(service);
        if (!Boolean.TRUE.equals(get(report, "isUsable"))) {
            throw new SecurityFixesUnavailableException("security-updates has no recent security data: " + get(report, "getStatus"));
        }
        Map<String, SecurityFix> fixes = new LinkedHashMap<>();
        for (Object update : (List<?>) get(report, "getUpdates")) {
            SecurityFix fix = toFix(update);
            if (fix.getInstalledVersion() != null && fix.getFixedVersion() != null) {
                fixes.merge(fix.getModuleName(), fix, SecurityFixes::both);
            }
        }
        return new ArrayList<>(fixes.values());
    }

    @SuppressWarnings("unchecked")
    private static SecurityFix toFix(Object update) throws ReflectiveOperationException {
        return new SecurityFix((String) get(update, "getModuleName"), (String) get(update, "getInstalledVersion"),
                (String) get(update, "getFixedVersion"), (List<String>) get(update, "getAdvisories"));
    }

    private static Object get(Object target, String method) throws ReflectiveOperationException {
        return target.getClass().getMethod(method).invoke(target);
    }

    /** A module has one update for the Jahia advisories and one for its owner's reports: the higher version fixes both. */
    private static SecurityFix both(SecurityFix first, SecurityFix second) {
        List<String> advisories = new ArrayList<>(first.getAdvisories());
        advisories.addAll(second.getAdvisories());
        String fixedVersion = isAbove(second.getFixedVersion(), first.getFixedVersion()) ? second.getFixedVersion() : first.getFixedVersion();
        return new SecurityFix(first.getModuleName(), first.getInstalledVersion(), fixedVersion, advisories);
    }

    private static boolean isAbove(String version, String other) {
        VersionScheme scheme = new GenericVersionScheme();
        try {
            return scheme.parseVersion(version).compareTo(scheme.parseVersion(other)) > 0;
        } catch (InvalidVersionSpecificationException e) {
            throw new IllegalArgumentException("Cannot compare the versions " + version + " and " + other, e);
        }
    }
}
