package org.jahia.support.modulemanagement.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jahia.modules.graphql.provider.dxm.DataFetchingException;
import org.jahia.support.modulemanagement.store.StoreDownloadUrlPolicy;
import org.junit.Before;
import org.junit.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.slf4j.Logger;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Dictionary;
import java.util.Hashtable;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * The versions of a module that the store catalogue offers, and the script that installs one of them.
 */
public class StoreCatalogueTest {

    private static final String STORE = "https://store.jahia.com/modules/mavenproxy/store/";
    private static final String MAVEN = STORE + "org/jahia/modules/";

    private final ModuleManagementCommunityServiceImpl service = new ModuleManagementCommunityServiceImpl();
    private final List<Bundle> installed = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        BundleContext context = (BundleContext) Proxy.newProxyInstance(BundleContext.class.getClassLoader(),
                new Class<?>[]{BundleContext.class},
                (proxy, method, args) -> "getBundles".equals(method.getName()) ? installed.toArray(new Bundle[0]) : null);
        field("bundleContext").set(service, context);
    }

    @Test
    public void offersOnlyTheVersionsWhoseDownloadIsTheStoreFolderOfThatVersion() throws Exception {
        load(module("font-awesome",
                version("6.5.0", MAVEN + "font-awesome/6.5.0/font-awesome-6.5.0.jar"),
                version("6.6.0", "https://downloads.example.com/font-awesome-6.6.0.jar"),
                version("6.7.0", MAVEN + "tools/6.7.0/tools-6.7.0.jar"),
                version("6.4.0", ""),
                version("6.3.0", "http://store.jahia.com/modules/mavenproxy/store/org/jahia/modules/font-awesome/6.3.0/font-awesome-6.3.0.jar")));

        assertEquals(Arrays.asList("6.5.0", "6.3.0"), offered("font-awesome"));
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
    public void offersNoVersionFromTheFolderOfAnotherGroup() throws Exception {
        load(module("font-awesome", version("6.5.0", STORE + "org/example/font-awesome/6.5.0/font-awesome-6.5.0.jar")));

        assertTrue(service.getStoreVersionsForBundle("font-awesome").isEmpty());
    }

    @Test
    public void anInstalledModuleGetsTheVersionsOfItsOwnGroupAlone() throws Exception {
        load(module("securitytxt", version("1.0.0", MAVEN + "securitytxt/1.0.0/securitytxt-1.0.0.jar")) + ","
                + moduleOfGroup("org.example", "securitytxt", version("9.0.0", STORE + "org/example/securitytxt/9.0.0/securitytxt-9.0.0.jar")));

        installed.add(bundle("securitytxt", "org.jahia.modules"));
        assertEquals(Collections.singletonList("1.0.0"), offered("securitytxt"));
        assertThrows(DataFetchingException.class, () -> service.installBundleVersionFromStore("securitytxt", "9.0.0"));

        installed.set(0, bundle("securitytxt", "org.example.other"));
        assertEquals("a group that the catalogue does not list", Collections.emptyList(), offered("securitytxt"));

        installed.set(0, bundle("securitytxt", null));
        assertEquals("a bundle with no Jahia-GroupId", Collections.emptyList(), offered("securitytxt"));
    }

    @Test
    public void aNameThatSeveralGroupsListGetsTheModuleOfTheJahiaGroup() throws Exception {
        String jahia = module("securitytxt", version("1.0.0", MAVEN + "securitytxt/1.0.0/securitytxt-1.0.0.jar"));
        for (String group : Arrays.asList("org.example", "org.jahiaexample.modules")) {
            String other = moduleOfGroup(group, "securitytxt", version("9.0.0",
                    STORE + group.replace('.', '/') + "/securitytxt/9.0.0/securitytxt-9.0.0.jar"));
            for (String catalogue : Arrays.asList(jahia + "," + other, other + "," + jahia)) {
                load(catalogue);

                assertEquals(catalogue, Collections.singletonList("1.0.0"), offered("securitytxt"));
                assertEquals(catalogue, Collections.singletonList("org.jahia.modules 1.0.0"), notInstalled());
                assertThrows(catalogue, DataFetchingException.class, () -> service.installBundleVersionFromStore("securitytxt", "9.0.0"));
            }
        }
    }

    @Test
    public void orgJahiaItselfIsAJahiaGroup() throws Exception {
        load(moduleOfGroup("org.jahia", "clock", version("1.0.0", STORE + "org/jahia/clock/1.0.0/clock-1.0.0.jar")) + ","
                + moduleOfGroup("org.example", "clock", version("9.0.0", STORE + "org/example/clock/9.0.0/clock-9.0.0.jar")));

        assertEquals(Collections.singletonList("org.jahia 1.0.0"), notInstalled());
    }

    @Test
    public void aNameThatSeveralJahiaGroupsListGetsTheLastOfThem() throws Exception {
        load(module("securitytxt", version("1.0.0", MAVEN + "securitytxt/1.0.0/securitytxt-1.0.0.jar")) + ","
                + moduleOfGroup("org.jahia.community", "securitytxt", version("2.0.6", STORE + "org/jahia/community/securitytxt/2.0.6/securitytxt-2.0.6.jar")) + ","
                + moduleOfGroup("org.example", "securitytxt", version("9.0.0", STORE + "org/example/securitytxt/9.0.0/securitytxt-9.0.0.jar")));

        assertEquals(Collections.singletonList("2.0.6"), offered("securitytxt"));
        assertEquals(Collections.singletonList("org.jahia.community 2.0.6"), notInstalled());
    }

    @Test
    public void aNameThatSeveralOtherGroupsListIsNotOffered() throws Exception {
        String first = moduleOfGroup("org.example", "clock", version("1.0.0", STORE + "org/example/clock/1.0.0/clock-1.0.0.jar"));
        load(first);
        assertEquals("one group alone", Collections.singletonList("org.example 1.0.0"), notInstalled());

        load(first + "," + moduleOfGroup("com.example", "clock", version("2.0.0", STORE + "com/example/clock/2.0.0/clock-2.0.0.jar")));
        assertEquals(Collections.emptyList(), offered("clock"));
        assertEquals(Collections.emptyList(), notInstalled());
    }

    @Test
    public void offersEachVersionOfTheBundledCatalogue() throws Exception {
        JsonNode catalogue = new ObjectMapper().readTree(getClass().getResource("/modules-repository.moduleList.json"));
        List<String> refused = new ArrayList<>();
        int versions = 0;
        for (JsonNode module : catalogue.findParents("versions")) {
            if ("jnt:forgeModule".equals(module.path("jcrprimarytype").asText())) {
                for (JsonNode version : module.get("versions")) {
                    versions++;
                    String url = StoreDownloadUrlPolicy.normalize(version.path("downloadUrl").asText());
                    if (!StoreDownloadUrlPolicy.isAllowed(url, module.path("groupId").asText(), module.path("name").asText(),
                            version.path("version").asText())) {
                        refused.add(url);
                    }
                }
            }
        }
        assertEquals(Collections.emptyList(), refused);
        assertTrue("the catalogue was read", versions > 1000);
    }

    @Test
    public void theUpdateScriptWritesAQuoteOfAUrlTwice() {
        String script = ModuleManagementCommunityServiceImpl.buildUpdateScript(Collections.singleton("m/1.0.0"),
                Collections.singletonMap("m/1.0.0", "https://h/it's.jar"), key -> 80, 80, true, true);

        assertTrue(script, script.contains("'https://h/it''s.jar'\n"));
    }

    @Test
    public void theUpdateScriptKeepsAVersionInsideTheTextOfItsLogCommand() {
        String update = "m/1.0.0 : 9' ; bundle:install evil; echo \"\\\n- url: x";
        String script = ModuleManagementCommunityServiceImpl.buildUpdateScript(Collections.singleton(update),
                Collections.singletonMap(update, "https://h/m.jar"), key -> 80, 80, true, true);

        assertEquals("- karafCommand: \"log:log 'Bundles m/1.0.0 : 9_ _ bundle:install evil_ echo ___- url: x installed'\"\n",
                script.substring(script.indexOf("- karafCommand: ")));
    }

    @Test
    public void theProvisioningScriptKeepsAnUnknownModuleInsideItsComment() {
        String script = service.generateProvisioningScript(Collections.singletonList("m\n- installBundle: 'mvn:evil/evil/1.0'"));

        assertTrue(script, script.endsWith("# Excluded modules: m_- installBundle: _mvn:evil/evil/1.0_ (not found)\n"));
    }

    @Test
    public void givesOnlyTheHttpsLinksOfTheStore() throws Exception {
        load(linked("hostless", "https:alert(1)", "//example.com/icon.png") + ","
                + linked("safe", "https://store.jahia.com/safe.html", "https://store.jahia.com/safe.png") + ","
                + linked("script", "javascript:alert(1)", "data:image/svg+xml,x") + ","
                + linked("spaced", " javascript:alert(1)", "http://example.com/icon.png") + ","
                + linked("underscored", "https://my_store.example.com/a.html", "https://my_store.example.com/my icon.png"));

        List<String> links = service.getStoreModulesNotInstalled(null).stream()
                .map(info -> info.get("symbolicName") + "|" + info.get("storeUrl") + "|" + info.get("icon")).collect(Collectors.toList());

        assertEquals(Arrays.asList("hostless||", "safe|https://store.jahia.com/safe.html|https://store.jahia.com/safe.png",
                "script||", "spaced||",
                "underscored|https://my_store.example.com/a.html|https://my_store.example.com/my icon.png"), links);
        assertEquals("", service.getStoreVersionsForBundle("script").get(0).get("storeUrl"));
    }

    @Test
    public void readsNoImportedScriptAboveTheLimit() throws Exception {
        File script = File.createTempFile("provisioning", ".yaml");
        try {
            Files.write(script.toPath(), "- a: b\n".getBytes(StandardCharsets.UTF_8));

            assertEquals("- a: b\n", ModuleManagementCommunityServiceImpl.readImportedScript(script, 7));
            IOException e = assertThrows(IOException.class, () -> ModuleManagementCommunityServiceImpl.readImportedScript(script, 6));
            assertEquals(script.getName() + " exceeds the maximum allowed size of 6 bytes", e.getMessage());
        } finally {
            Files.delete(script.toPath());
        }
    }

    @Test
    public void aRefusedNameOrVersionStaysOnItsLineOfTheLog() throws Exception {
        List<String> logged = new ArrayList<>();
        field("logger").set(service, Proxy.newProxyInstance(Logger.class.getClassLoader(), new Class<?>[]{Logger.class},
                (proxy, method, args) -> {
                    if ("warn".equals(method.getName())) {
                        logged.add(Arrays.deepToString(args));
                    }
                    return method.getReturnType() == boolean.class ? true : null;
                }));

        load(module("font\nawesome") + "," + module("tools", version("1.0\nERROR", MAVEN)));

        assertEquals(1, logged.size());
        assertTrue(logged.get(0), logged.get(0).endsWith("[fontawesome, tools/1.0ERROR]]]"));
    }

    private static String linked(String name, String remoteUrl, String icon) {
        String module = module(name, version("1.0.0", MAVEN + name + "/1.0.0/" + name + "-1.0.0.jar"));
        return "{\"remoteUrl\":" + json(remoteUrl) + ",\"icon\":" + json(icon) + "," + module.substring(1);
    }

    @SuppressWarnings("unchecked")
    private void load(String module) throws Exception {
        ((AtomicReference<Object>) field("storeModuleIndex").get(service)).set(service.buildStoreIndex("[{\"modules\":[" + module + "]}]"));
    }

    private List<String> offered(String name) {
        return service.getStoreVersionsForBundle(name).stream().map(info -> info.get("version")).collect(Collectors.toList());
    }

    private List<String> notInstalled() {
        return service.getStoreModulesNotInstalled(null).stream()
                .map(info -> info.get("groupId") + " " + info.get("latestVersion")).collect(Collectors.toList());
    }

    private static Bundle bundle(String symbolicName, String groupId) {
        Dictionary<String, String> headers = new Hashtable<>();
        if (groupId != null) {
            headers.put("Jahia-GroupId", groupId);
        }
        return (Bundle) Proxy.newProxyInstance(Bundle.class.getClassLoader(), new Class<?>[]{Bundle.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getSymbolicName":
                            return symbolicName;
                        case "getState":
                            return Bundle.ACTIVE;
                        case "getHeaders":
                            return headers;
                        default:
                            return null;
                    }
                });
    }

    private static Field field(String name) throws NoSuchFieldException {
        Field field = ModuleManagementCommunityServiceImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static String module(String name, String... versions) {
        return moduleOfGroup("org.jahia.modules", name, versions);
    }

    private static String moduleOfGroup(String groupId, String name, String... versions) {
        return "{\"jcrprimarytype\":\"jnt:forgeModule\",\"groupId\":" + json(groupId) + ",\"name\":" + json(name) + ","
                + "\"versions\":[" + String.join(",", versions) + "]}";
    }

    private static String version(String version, String downloadUrl) {
        return "{\"version\":" + json(version) + ",\"downloadUrl\":" + json(downloadUrl) + "}";
    }

    private static String json(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }
}
