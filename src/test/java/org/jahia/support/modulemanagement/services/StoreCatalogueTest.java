package org.jahia.support.modulemanagement.services;

import org.junit.Test;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The versions of a module that the store catalogue offers, and the script that installs one of them.
 */
public class StoreCatalogueTest {

    private static final String MAVEN = "https://store.jahia.com/modules/mavenproxy/store/org/jahia/modules/";

    private final ModuleManagementCommunityServiceImpl service = new ModuleManagementCommunityServiceImpl();

    @Test
    public void offersOnlyTheVersionsWhoseDownloadIsTheStoreFolderOfThatVersion() throws Exception {
        load(module("font-awesome",
                version("6.5.0", MAVEN + "font-awesome/6.5.0/font-awesome-6.5.0.jar"),
                version("6.6.0", "https://downloads.example.com/font-awesome-6.6.0.jar"),
                version("6.7.0", MAVEN + "tools/6.7.0/tools-6.7.0.jar"),
                version("6.4.0", ""),
                version("6.3.0", "http://store.jahia.com/modules/mavenproxy/store/org/jahia/modules/font-awesome/6.3.0/font-awesome-6.3.0.jar")));

        List<String> offered = service.getStoreVersionsForBundle("font-awesome").stream()
                .map(info -> info.get("version"))
                .collect(Collectors.toList());

        assertEquals(Arrays.asList("6.5.0", "6.3.0"), offered);
        assertEquals("an http URL of the store moves to https",
                "https://store.jahia.com/modules/mavenproxy/store/org/jahia/modules/font-awesome/6.3.0/font-awesome-6.3.0.jar",
                service.getStoreVersionsForBundle("font-awesome").get(1).get("downloadUrl"));
    }

    @Test
    public void skipsAModuleWhoseNameIsNotOneTheStoreUses() throws Exception {
        load(module("font+awesome", version("6.5.0", MAVEN + "font+awesome/6.5.0/font+awesome-6.5.0.jar")));

        assertTrue(service.getStoreVersionsForBundle("font+awesome").isEmpty());
    }

    @Test
    public void theUpdateScriptWritesAQuoteOfAUrlTwice() {
        String script = ModuleManagementCommunityServiceImpl.buildUpdateScript(Collections.singleton("m/1.0.0"),
                Collections.singletonMap("m/1.0.0", "https://h/it's.jar"), key -> 80, 80, true, true);

        assertTrue(script, script.contains("'https://h/it''s.jar'\n"));
    }

    @SuppressWarnings("unchecked")
    private void load(String module) throws Exception {
        Field field = ModuleManagementCommunityServiceImpl.class.getDeclaredField("storeModuleIndex");
        field.setAccessible(true);
        ((AtomicReference<Object>) field.get(service)).set(service.buildStoreIndex("[{\"modules\":[" + module + "]}]"));
    }

    private static String module(String name, String... versions) {
        return "{\"jcrprimarytype\":\"jnt:forgeModule\",\"groupId\":\"org.jahia.modules\",\"name\":" + json(name) + ","
                + "\"versions\":[" + String.join(",", versions) + "]}";
    }

    private static String version(String version, String downloadUrl) {
        return "{\"version\":" + json(version) + ",\"downloadUrl\":" + json(downloadUrl) + "}";
    }

    private static String json(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }
}
