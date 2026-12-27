package org.jahia.support.modulemanagement.security;

import org.jahia.community.securityupdates.api.SecurityUpdate;
import org.jahia.community.securityupdates.api.SecurityUpdates;
import org.jahia.community.securityupdates.api.SecurityUpdatesReport;
import org.junit.Test;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceReference;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The fixes come from the module security-updates, and a report that cannot be trusted stops the update.
 */
public class SecurityFixesTest {

    private static final String JAHIA_ADVISORY = "JSA-2026-0020";

    /** A server whose security-updates gives the report, or does not run when it is null. */
    private static BundleContext serverWith(SecurityUpdates securityUpdates) {
        ServiceReference<?> reference = (ServiceReference<?>) Proxy.newProxyInstance(ServiceReference.class.getClassLoader(),
                new Class<?>[]{ServiceReference.class}, (proxy, method, args) -> null);
        return (BundleContext) Proxy.newProxyInstance(BundleContext.class.getClassLoader(), new Class<?>[]{BundleContext.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getServiceReference":
                            assertEquals(SecurityUpdates.class.getName(), args[0]);
                            return securityUpdates == null ? null : reference;
                        case "getService":
                            return securityUpdates;
                        case "ungetService":
                            return true;
                        default:
                            return null;
                    }
                });
    }

    private static SecurityUpdate update(String fixedVersion, boolean jahiaAdvisory, String advisory) {
        return new SecurityUpdate("jcontent", "org.jahia.modules", "3.4.0", fixedVersion, jahiaAdvisory, Collections.singletonList(advisory));
    }

    private static List<SecurityFix> read(SecurityUpdate... updates) throws SecurityFixesUnavailableException {
        return SecurityFixes.read(serverWith(() -> new SecurityUpdatesReport("OK", true, Arrays.asList(updates))));
    }

    private static void assertUnavailable(BundleContext server, String reason) {
        try {
            SecurityFixes.read(server);
            fail("the update must stop");
        } catch (SecurityFixesUnavailableException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(reason));
        }
    }

    @Test
    public void readsTheVersionThatFixesTheAdvisories() throws Exception {
        List<SecurityFix> fixes = read(update("3.5.0", true, JAHIA_ADVISORY));

        assertEquals(1, fixes.size());
        assertEquals("jcontent", fixes.get(0).getModuleName());
        assertEquals("3.4.0", fixes.get(0).getInstalledVersion());
        assertEquals("3.5.0", fixes.get(0).getFixedVersion());
        assertEquals(Collections.singletonList(JAHIA_ADVISORY), fixes.get(0).getAdvisories());
    }

    @Test
    public void aModuleOfBothSourcesGetsTheLowestVersionThatFixesBoth() throws Exception {
        List<SecurityFix> fixes = read(update("3.9.0", true, JAHIA_ADVISORY), update("3.10.0", false, "owner-report"));

        assertEquals(1, fixes.size());
        assertEquals("3.10.0 is above 3.9.0", "3.10.0", fixes.get(0).getFixedVersion());
        assertEquals(Arrays.asList(JAHIA_ADVISORY, "owner-report"), fixes.get(0).getAdvisories());
        assertEquals("the order of the sources changes nothing", "3.10.0",
                read(update("3.10.0", false, "owner-report"), update("3.9.0", true, JAHIA_ADVISORY)).get(0).getFixedVersion());
    }

    @Test
    public void aReportWithNoUpdateGivesNoFix() throws Exception {
        assertTrue(read().isEmpty());
    }

    @Test
    public void stopsWhenSecurityUpdatesDoesNotRun() {
        assertUnavailable(serverWith(null), "security-updates");
    }

    @Test
    public void stopsOnAReportThatIsNotUsableAndSaysWhy() {
        assertUnavailable(serverWith(() -> new SecurityUpdatesReport("STALE", false, Collections.emptyList())), "STALE");
    }

    @Test
    public void stopsOnAReportThatCannotBeRead() {
        assertUnavailable(serverWith(() -> null), "NullPointerException");
    }

    @Test
    public void stopsWhenTheApiIsNotTheOneOfThisModule() {
        assertUnavailable(serverWith(() -> {
            throw new NoSuchMethodError("getReport");
        }), "getReport");
    }
}
