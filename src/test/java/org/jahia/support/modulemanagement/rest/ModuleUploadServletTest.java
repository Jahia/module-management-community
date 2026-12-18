package org.jahia.support.modulemanagement.rest;

import org.jahia.services.usermanager.JahiaUser;
import org.jahia.support.modulemanagement.DeploymentOutcome;
import org.jahia.support.modulemanagement.ModuleManagementCommunityService;
import org.junit.Test;

import javax.servlet.ReadListener;
import javax.servlet.ServletInputStream;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.ByteArrayInputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ModuleUploadServletTest {

    private static final String BOUNDARY = "----upload-test";
    private static final String JAR_NAME = "m.jar";

    /** The force flags the service received, one per uploaded jar. */
    private final List<Boolean> forceFlags = new ArrayList<>();
    private DeploymentOutcome answer = DeploymentOutcome.deployed("Module m.jar deployed successfully");

    private final ModuleManagementCommunityService service = (ModuleManagementCommunityService) Proxy.newProxyInstance(
            ModuleManagementCommunityService.class.getClassLoader(), new Class<?>[]{ModuleManagementCommunityService.class},
            (proxy, method, args) -> {
                if ("deployUploadedModule".equals(method.getName())) {
                    forceFlags.add((Boolean) args[2]);
                    return answer;
                }
                throw new UnsupportedOperationException(method.getName());
            });

    private static String part(String name, String fileName, String content) {
        return "--" + BOUNDARY + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\""
                + (fileName != null ? "; filename=\"" + fileName + "\"\r\nContent-Type: application/java-archive" : "")
                + "\r\n\r\n" + content + "\r\n";
    }

    private static HttpServletRequest multipart(String body) {
        byte[] bytes = (body + "--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8);
        ByteArrayInputStream in = new ByteArrayInputStream(bytes);
        ServletInputStream stream = new ServletInputStream() {
            @Override
            public int read() {
                return in.read();
            }

            @Override
            public boolean isFinished() {
                return in.available() == 0;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener readListener) {
                throw new UnsupportedOperationException();
            }
        };
        return (HttpServletRequest) Proxy.newProxyInstance(
                HttpServletRequest.class.getClassLoader(), new Class<?>[]{HttpServletRequest.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getContentType":
                            return "multipart/form-data; boundary=" + BOUNDARY;
                        case "getContentLength":
                            return bytes.length;
                        case "getCharacterEncoding":
                            return "UTF-8";
                        case "getMethod":
                            return "POST";
                        case "getInputStream":
                            return stream;
                        default:
                            return null;
                    }
                });
    }

    private static <T> T stub(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> "getName".equals(method.getName()) ? "root" : null));
    }

    private String upload(String body) {
        StringWriter out = new StringWriter();
        new ModuleUploadServlet(service, null).handleUpload(multipart(body), stub(HttpServletResponse.class),
                new PrintWriter(out), stub(JahiaUser.class));
        return out.toString();
    }

    @Test
    public void uploadWithoutForceFieldIsNotForced() {
        upload(part("file", JAR_NAME, "jar"));

        assertEquals(List.of(false), forceFlags);
    }

    @Test
    public void forceFieldBeforeTheFileForcesTheUpdate() {
        upload(part("force", null, "true") + part("file", JAR_NAME, "jar"));

        assertEquals(List.of(true), forceFlags);
    }

    @Test
    public void forceFieldOtherThanTrueIsNotForced() {
        upload(part("force", null, "yes") + part("file", JAR_NAME, "jar"));

        assertEquals(List.of(false), forceFlags);
    }

    @Test
    public void skippedUploadAnswersSkippedTrue() {
        answer = DeploymentOutcome.skipped("Module m.jar is already installed in this version or a more recent one");

        String json = upload(part("file", JAR_NAME, "jar"));

        assertTrue(json, json.contains("\"skipped\":true"));
        assertTrue(json, json.contains("\"message\":\"Module m.jar is already installed"));
    }

    @Test
    public void deployedUploadAnswersSkippedFalse() {
        String json = upload(part("file", JAR_NAME, "jar"));

        assertTrue(json, json.contains("\"skipped\":false"));
        assertFalse(json, json.contains("error"));
    }

    @Test
    public void forceValueIsReadCaseInsensitively() {
        assertTrue(ServletSupport.isForceRequested(" TRUE "));
        assertFalse(ServletSupport.isForceRequested(null));
        assertFalse(ServletSupport.isForceRequested("1"));
    }
}
