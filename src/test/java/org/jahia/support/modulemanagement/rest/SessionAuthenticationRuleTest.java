package org.jahia.support.modulemanagement.rest;

import org.junit.Test;

import javax.servlet.http.HttpServletRequest;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SessionAuthenticationRuleTest {

    private static final String HOST_ORIGIN = "https://cms.example.com";
    private static final boolean SESSION = true;
    private static final boolean CREDENTIALS = false;

    /** A request served on https://cms.example.com:443 with the given headers (name, value, ...). */
    private static HttpServletRequest request(String... headers) {
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i < headers.length; i += 2) {
            values.put(headers[i].toLowerCase(), headers[i + 1]);
        }
        return (HttpServletRequest) Proxy.newProxyInstance(
                HttpServletRequest.class.getClassLoader(), new Class<?>[]{HttpServletRequest.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getHeader":
                            return values.get(((String) args[0]).toLowerCase());
                        case "getScheme":
                            return "https";
                        case "getServerName":
                            return "cms.example.com";
                        case "getServerPort":
                            return 443;
                        default:
                            throw new UnsupportedOperationException(method.getName());
                    }
                });
    }

    @Test
    public void sessionScriptCallWithHostOriginIsAccepted() {
        assertTrue(AbstractModuleManagementServlet.acceptsAuthentication(SESSION,
                request("X-Requested-With", "XMLHttpRequest", "Origin", HOST_ORIGIN)));
    }

    @Test
    public void sessionScriptCallWithHostRefererAndNoOriginIsAccepted() {
        assertTrue(AbstractModuleManagementServlet.acceptsAuthentication(SESSION,
                request("X-Requested-With", "XMLHttpRequest",
                        "Referer", HOST_ORIGIN + "/jahia/administration/moduleManagementCommunity")));
    }

    @Test
    public void sessionCallWithoutRequestedWithHeaderIsRefused() {
        assertFalse(AbstractModuleManagementServlet.acceptsAuthentication(SESSION,
                request("Origin", HOST_ORIGIN)));
        assertFalse(AbstractModuleManagementServlet.acceptsAuthentication(SESSION,
                request("X-Requested-With", "fetch", "Origin", HOST_ORIGIN)));
    }

    @Test
    public void sessionScriptCallFromAnotherOriginIsRefused() {
        assertFalse(AbstractModuleManagementServlet.acceptsAuthentication(SESSION,
                request("X-Requested-With", "XMLHttpRequest", "Origin", "https://other.example.org")));
        assertFalse(AbstractModuleManagementServlet.acceptsAuthentication(SESSION,
                request("X-Requested-With", "XMLHttpRequest", "Origin", "http://cms.example.com")));
        assertFalse(AbstractModuleManagementServlet.acceptsAuthentication(SESSION,
                request("X-Requested-With", "XMLHttpRequest", "Origin", "https://cms.example.com:8443")));
        assertFalse(AbstractModuleManagementServlet.acceptsAuthentication(SESSION,
                request("X-Requested-With", "XMLHttpRequest", "Origin", "null")));
    }

    @Test
    public void originHeaderDecidesWhenBothHeadersAreSent() {
        assertFalse(AbstractModuleManagementServlet.acceptsAuthentication(SESSION,
                request("X-Requested-With", "XMLHttpRequest", "Origin", "https://other.example.org",
                        "Referer", HOST_ORIGIN + "/jahia/administration")));
    }

    @Test
    public void sessionScriptCallFromAnotherRefererIsRefused() {
        assertFalse(AbstractModuleManagementServlet.acceptsAuthentication(SESSION,
                request("X-Requested-With", "XMLHttpRequest", "Referer", "https://other.example.org/page")));
    }

    @Test
    public void sessionScriptCallWithoutOriginOrRefererIsRefused() {
        assertFalse(AbstractModuleManagementServlet.acceptsAuthentication(SESSION,
                request("X-Requested-With", "XMLHttpRequest")));
    }

    @Test
    public void credentialsCallIsAcceptedWithOrWithoutHeaders() {
        assertTrue(AbstractModuleManagementServlet.acceptsAuthentication(CREDENTIALS, request()));
        assertTrue(AbstractModuleManagementServlet.acceptsAuthentication(CREDENTIALS,
                request("Origin", "https://other.example.org")));
        assertTrue(AbstractModuleManagementServlet.acceptsAuthentication(CREDENTIALS,
                request("X-Requested-With", "XMLHttpRequest", "Origin", HOST_ORIGIN)));
    }
}
