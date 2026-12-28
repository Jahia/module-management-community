package org.jahia.support.modulemanagement.schedule;

import org.jahia.api.settings.SettingsBean;
import org.jahia.services.modulemanager.spi.Config;
import org.jahia.services.modulemanager.spi.ConfigService;
import org.jahia.services.modulemanager.util.PropertiesValues;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * The administration page changes the two settings of the scheduled updates in the configuration of the module, and
 * leaves the others as they are.
 */
public class ScheduledUpdateSettingsTest {

    private static final String SUNDAY_AT_3 = "0 0 3 ? * SUN";

    /** The stored configuration, and the one that the last getConfig gave, written by storeConfig alone. */
    private Map<String, String> stored = new HashMap<>(Map.of("maxModulesToUpdate", "10", "updateOnModuleStartup", "false",
            "updateModulesInBackgroundCron", "", "updateModulesInBackgroundSecurityOnly", "false"));
    private Map<String, String> edited;
    private int writes;
    private boolean readOnly;

    private final ScheduledUpdateSettings settings = new ScheduledUpdateSettings(
            fake(ConfigService.class, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getConfig":
                        assertEquals("org.jahia.support.modulemanagement.services.ModuleManagementCommunityService", args[0]);
                        edited = new HashMap<>(stored);
                        return fake(Config.class, (config, getter, none) -> values());
                    case "storeConfig":
                        stored = edited;
                        writes++;
                        return null;
                    default:
                        throw new UnsupportedOperationException(method.getName());
                }
            }),
            fake(SettingsBean.class, (proxy, method, args) -> "isReadOnlyMode".equals(method.getName()) && readOnly));

    private PropertiesValues values() {
        return fake(PropertiesValues.class, (proxy, method, args) -> "setProperty".equals(method.getName())
                ? edited.put((String) args[0], (String) args[1]) : edited.get((String) args[0]));
    }

    private static <T> T fake(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    @Test
    public void savesTheTwoSettingsAndKeepsTheOthers() throws IOException {
        settings.save(" " + SUNDAY_AT_3, true, "root");

        assertEquals(Map.of("maxModulesToUpdate", "10", "updateOnModuleStartup", "false",
                "updateModulesInBackgroundCron", SUNDAY_AT_3, "updateModulesInBackgroundSecurityOnly", "true"), stored);
        assertEquals(SUNDAY_AT_3, settings.read().getCron());
        assertTrue(settings.read().isSecurityOnly());
    }

    @Test
    public void turnsTheScheduleOffWithAnEmptyExpression() throws IOException {
        settings.save(SUNDAY_AT_3, true, "root");
        settings.save("", true, "root");

        assertEquals("", stored.get("updateModulesInBackgroundCron"));
        assertEquals("true", stored.get("updateModulesInBackgroundSecurityOnly"));
    }

    @Test
    public void writesNothingWhenNothingChanges() throws IOException {
        // A write restarts the service, which installs every update when updateOnModuleStartup is true
        settings.save(null, false, "root");
        assertEquals(0, writes);

        stored.put("updateModulesInBackgroundCron", "0 0  3 ? * SUN");
        settings.save("0 0  3 ? * SUN", false, "root");
        assertEquals("an expression with two spaces in the file", 0, writes);
    }

    @Test
    public void writesNothingForAnInvalidExpression() {
        assertThrows(IllegalArgumentException.class, () -> settings.save("every sunday", true, "root"));
        assertEquals(0, writes);
    }

    @Test
    public void writesNothingInReadOnlyMode() {
        readOnly = true;
        assertThrows(IllegalStateException.class, () -> settings.save(SUNDAY_AT_3, true, "root"));
        assertEquals(0, writes);
    }

    @Test
    public void readsTheDefaultsOfTheModuleForTheSettingsThatAreMissing() throws IOException {
        stored = new HashMap<>();
        assertEquals("", settings.read().getCron());
        assertFalse(settings.read().isSecurityOnly());
        assertTrue("the default of updateOnModuleStartup in the code", settings.read().isUpdateOnModuleStartup());
    }
}
