package org.jahia.support.modulemanagement.dependencies;

import org.osgi.framework.Version;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parses an OSGi manifest header, such as {@code Provide-Capability} or {@code Require-Capability},
 * into its clauses: {@code namespace;attr=value;attr:Version="1.0";directive:="value",...}.
 */
final class OsgiHeader {

    private static final char QUOTE = '"';
    private static final char ESCAPE = '\\';

    private OsgiHeader() {
        // utility class
    }

    /** One clause of a header: its namespace, its typed attributes and its directives. */
    static final class Clause {
        private final String namespace;
        private final Map<String, Object> attributes = new LinkedHashMap<>();
        private final Map<String, String> directives = new LinkedHashMap<>();

        Clause(String namespace) {
            this.namespace = namespace;
        }

        String getNamespace() {
            return namespace;
        }

        Map<String, Object> getAttributes() {
            return Collections.unmodifiableMap(attributes);
        }

        Map<String, String> getDirectives() {
            return Collections.unmodifiableMap(directives);
        }
    }

    static List<Clause> parse(String header) {
        List<Clause> clauses = new ArrayList<>();
        if (header == null || header.trim().isEmpty()) {
            return clauses;
        }
        for (String rawClause : split(header, ',')) {
            List<String> parts = split(rawClause, ';');
            if (parts.isEmpty() || parts.get(0).trim().isEmpty()) {
                continue;
            }
            Clause clause = new Clause(parts.get(0).trim());
            for (String part : parts.subList(1, parts.size())) {
                parsePart(part, clause);
            }
            clauses.add(clause);
        }
        return clauses;
    }

    private static void parsePart(String part, Clause clause) {
        int eq = indexOutsideQuotes(part, '=');
        if (eq <= 0) {
            return;
        }
        boolean directive = part.charAt(eq - 1) == ':';
        String name = part.substring(0, directive ? eq - 1 : eq).trim();
        String value = unquote(part.substring(eq + 1).trim());
        if (directive) {
            clause.directives.put(name, value);
            return;
        }
        int colon = name.indexOf(':');
        String attributeName = colon < 0 ? name : name.substring(0, colon).trim();
        String type = colon < 0 ? "String" : name.substring(colon + 1).trim();
        clause.attributes.put(attributeName, typed(type, value));
    }

    private static Object typed(String type, String value) {
        switch (type) {
            case "Version":
                return Version.parseVersion(value);
            case "Long":
                return Long.valueOf(value);
            case "Double":
                return Double.valueOf(value);
            default:
                // String, and the List<...> types, which a module dependency never uses
                return value;
        }
    }

    private static List<String> split(String value, char separator) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (quoted && c == ESCAPE && i + 1 < value.length()) {
                current.append(c).append(value.charAt(++i));
                continue;
            }
            if (c == QUOTE) {
                quoted = !quoted;
            } else if (c == separator && !quoted) {
                parts.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(c);
        }
        parts.add(current.toString());
        return parts;
    }

    private static int indexOutsideQuotes(String value, char wanted) {
        boolean quoted = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (quoted && c == ESCAPE) {
                i++;
            } else if (c == QUOTE) {
                quoted = !quoted;
            } else if (c == wanted && !quoted) {
                return i;
            }
        }
        return -1;
    }

    private static String unquote(String value) {
        if (value.length() < 2 || value.charAt(0) != QUOTE || value.charAt(value.length() - 1) != QUOTE) {
            return value;
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 1; i < value.length() - 1; i++) {
            char c = value.charAt(i);
            if (c == ESCAPE && i + 1 < value.length() - 1) {
                c = value.charAt(++i);
            }
            sb.append(c);
        }
        return sb.toString();
    }
}
