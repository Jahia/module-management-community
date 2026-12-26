package org.jahia.support.modulemanagement.security;

/**
 * The security fixes of the installed modules are not known: this does not mean that there are none.
 */
public class SecurityFixesUnavailableException extends Exception {

    private static final long serialVersionUID = 1L;

    public SecurityFixesUnavailableException(String message) {
        super(message);
    }

    public SecurityFixesUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
