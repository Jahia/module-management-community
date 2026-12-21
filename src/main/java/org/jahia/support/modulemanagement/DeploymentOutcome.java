package org.jahia.support.modulemanagement;

/**
 * Result of an uploaded module or an imported archive: the message for the user, and whether
 * nothing was deployed because the same release or a more recent version is already installed.
 */
public final class DeploymentOutcome {

    private final String message;
    private final boolean skipped;

    private DeploymentOutcome(String message, boolean skipped) {
        this.message = message;
        this.skipped = skipped;
    }

    public static DeploymentOutcome deployed(String message) {
        return new DeploymentOutcome(message, false);
    }

    public static DeploymentOutcome skipped(String message) {
        return new DeploymentOutcome(message, true);
    }

    public String getMessage() {
        return message;
    }

    public boolean isSkipped() {
        return skipped;
    }
}
