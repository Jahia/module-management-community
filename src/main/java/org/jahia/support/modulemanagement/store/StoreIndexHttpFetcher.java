package org.jahia.support.modulemanagement.store;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Fetches the store module catalogue JSON, and the manifest of a module JAR at a catalogue
 * {@code downloadUrl}, under the egress policy of {@link StoreIndexUrlValidator} (JAHIA-SEC-271, CWE-918).
 *
 * <p>Validating only the configured URL would leave the control trivially bypassable: an allowed
 * https host can answer {@code 302 Location: http://169.254.169.254/...} and
 * {@link HttpURLConnection} follows that on its own. So redirects are turned off at the connection
 * level and followed here instead, re-checking every hop against the same policy.</p>
 */
public final class StoreIndexHttpFetcher {

    /** Cap the download to defend against an oversized / malicious response body. */
    public static final int MAX_STORE_INDEX_BYTES = 32 * 1024 * 1024; // 32 MB

    /** Cap the bytes read from a module JAR before its manifest must have been found, and the inflated manifest. */
    public static final int MAX_MANIFEST_BYTES = 1024 * 1024; // 1 MB

    private static final int MAX_REDIRECTS = 5;
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 60_000;
    /**
     * Ends a response body that keeps sending a few bytes, which never reaches the read timeout. The time is checked
     * between two reads, so the wait for the response headers has the read timeout alone.
     */
    private static final Duration MAX_FETCH_TIME = Duration.ofMinutes(5);
    private static final int READ_CHUNK_BYTES = 8192;

    private StoreIndexHttpFetcher() {
        // utility class
    }

    /**
     * Fetch the catalogue JSON using the production egress policy and the default size cap.
     */
    public static String fetchJson(String url) throws IOException {
        return fetchJson(url, StoreIndexUrlValidator::validate, MAX_STORE_INDEX_BYTES);
    }

    /**
     * Fetch the catalogue JSON under an explicit policy. Exposed for tests that need to assert the
     * per-hop re-validation without standing up an internal host.
     */
    public static String fetchJson(String url, StoreIndexUrlValidator.UrlPolicy policy) throws IOException {
        return fetchJson(url, policy, MAX_STORE_INDEX_BYTES);
    }

    /**
     * @param url      the store module index URL
     * @param policy   admission policy applied to the initial URL and to every redirect target
     * @param maxBytes hard cap on the response body
     * @return the response body decoded as UTF-8
     * @throws StoreIndexUrlRejectedException if the URL, or any redirect target, fails the policy
     * @throws IOException                    on a transport error, a redirect loop or an oversized body
     */
    public static String fetchJson(String url, StoreIndexUrlValidator.UrlPolicy policy, int maxBytes) throws IOException {
        return fetchJson(url, policy, maxBytes, MAX_FETCH_TIME);
    }

    static String fetchJson(String url, StoreIndexUrlValidator.UrlPolicy policy, int maxBytes, Duration maxTime) throws IOException {
        return fetch(url, policy, "application/json",
                maxTime, in -> new String(readBounded(in, maxBytes), StandardCharsets.UTF_8));
    }

    /**
     * Fetch the manifest of a module JAR from the store under the production egress policy. Only the
     * first entries of the archive are read, as a JAR carries its manifest first.
     */
    public static Manifest fetchManifest(String url) throws IOException {
        return fetchManifest(url, StoreIndexUrlValidator::validate, MAX_MANIFEST_BYTES);
    }

    /**
     * @param url      the download URL of a module JAR
     * @param policy   admission policy applied to the initial URL and to every redirect target
     * @param maxBytes hard cap on the bytes read before the manifest is found, and on the inflated manifest
     * @return the manifest of the JAR
     * @throws StoreIndexUrlRejectedException if the URL, or any redirect target, fails the policy
     * @throws IOException                    on a transport error, a redirect loop, or a body that is
     *                                        not a JAR with a manifest within {@code maxBytes}
     */
    public static Manifest fetchManifest(String url, StoreIndexUrlValidator.UrlPolicy policy, int maxBytes) throws IOException {
        return fetch(url, policy, "application/java-archive", MAX_FETCH_TIME, in -> {
            try (ZipInputStream jar = new ZipInputStream(new BoundedInputStream(in, maxBytes))) {
                ZipEntry entry = jar.getNextEntry();
                // a JAR starts with its META-INF/ directory or with its manifest, where JarInputStream looks too
                if (entry != null && "META-INF/".equalsIgnoreCase(entry.getName())) {
                    entry = jar.getNextEntry();
                }
                if (entry == null || !JarFile.MANIFEST_NAME.equalsIgnoreCase(entry.getName())) {
                    throw new IOException("No manifest found at the start of " + url);
                }
                return new Manifest(new BoundedInputStream(jar, maxBytes));
            }
        });
    }

    @FunctionalInterface
    private interface BodyReader<T> {
        T read(InputStream in) throws IOException;
    }

    private static <T> T fetch(String url, StoreIndexUrlValidator.UrlPolicy policy, String accept, Duration maxTime, BodyReader<T> reader) throws IOException {
        long start = System.nanoTime();
        String current = url;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            policy.check(current);
            HttpURLConnection connection = open(current, accept);
            try {
                int status = connection.getResponseCode();
                if (!isRedirect(status)) {
                    try (InputStream in = new BufferedInputStream(new TimedInputStream(connection.getInputStream(), start, maxTime))) {
                        return reader.read(in);
                    }
                }
                current = resolveRedirect(current, connection.getHeaderField("Location"));
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Store fetch aborted after more than " + MAX_REDIRECTS
                + " redirects starting from " + url);
    }

    private static HttpURLConnection open(String url, String accept) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(url.trim()).toURL().openConnection();
        // Redirects are followed by this class so every hop goes back through the policy.
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setRequestProperty("Accept", accept);
        return connection;
    }

    private static boolean isRedirect(int status) {
        return status == HttpURLConnection.HTTP_MOVED_PERM
                || status == HttpURLConnection.HTTP_MOVED_TEMP
                || status == HttpURLConnection.HTTP_SEE_OTHER
                || status == 307
                || status == 308;
    }

    private static String resolveRedirect(String currentUrl, String location) throws IOException {
        if (location == null || location.trim().isEmpty()) {
            throw new IOException("Store fetch got a redirect without a Location header from " + currentUrl);
        }
        try {
            URI base = new URI(currentUrl.trim());
            if (base.getRawPath() == null || base.getRawPath().isEmpty()) {
                // on Java 11, URI.resolve appends a relative path to the host of a base with no path (fixed in Java 17)
                base = base.resolve("/");
            }
            return base.resolve(new URI(location.trim())).toURL().toExternalForm();
        } catch (URISyntaxException | IllegalArgumentException | MalformedURLException e) {
            throw new IOException("Store fetch got an unusable redirect Location '" + location
                    + "' from " + currentUrl, e);
        }
    }

    /**
     * Read at most {@code maxBytes} from {@code in}, aborting with an {@link IOException} if the
     * stream exceeds the cap — an unbounded read could exhaust the heap.
     */
    public static byte[] readBounded(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[READ_CHUNK_BYTES];
        int total = 0;
        int read;
        while ((read = in.read(chunk)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw new IOException("Store index response exceeds the maximum allowed size of " + maxBytes + " bytes");
            }
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }

    /** Fails the read once {@code maxTime} has passed since {@code start}, a {@link System#nanoTime()}. */
    private static final class TimedInputStream extends FilterInputStream {
        private final long start;
        private final Duration maxTime;

        TimedInputStream(InputStream in, long start, Duration maxTime) {
            super(in);
            this.start = start;
            this.maxTime = maxTime;
        }

        @Override
        public int read() throws IOException {
            checkTime();
            return super.read();
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            checkTime();
            return super.read(b, off, len);
        }

        private void checkTime() throws IOException {
            if (System.nanoTime() - start > maxTime.toNanos()) {
                throw new IOException("Store response exceeds the maximum allowed time of " + maxTime.getSeconds() + " seconds");
            }
        }
    }

    /** Fails the read once more than {@code maxBytes} bytes have come through. */
    private static final class BoundedInputStream extends FilterInputStream {
        private final long maxBytes;
        private long count;

        BoundedInputStream(InputStream in, long maxBytes) {
            super(in);
            this.maxBytes = maxBytes;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b != -1) {
                count(1);
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                count(n);
            }
            return n;
        }

        @Override
        public long skip(long n) throws IOException {
            long skipped = super.skip(n);
            count(skipped);
            return skipped;
        }

        private void count(long n) throws IOException {
            count += n;
            if (count > maxBytes) {
                throw new IOException("Store response exceeds the maximum allowed size of " + maxBytes + " bytes");
            }
        }
    }
}
