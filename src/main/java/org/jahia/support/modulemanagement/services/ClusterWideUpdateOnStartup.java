package org.jahia.support.modulemanagement.services;


import org.apache.commons.lang3.StringUtils;
import org.jahia.bin.Jahia;
import org.jahia.osgi.FrameworkService;
import org.jahia.services.provisioning.ProvisioningManager;
import org.jahia.settings.SettingsBean;
import org.jahia.support.modulemanagement.config.ModuleManagementCommunityConfig;
import org.osgi.framework.Constants;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ConfigurationPolicy;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.event.EventConstants;
import org.osgi.service.event.EventHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.jahia.support.modulemanagement.services.ModuleManagementCommunityServiceImpl.SERVICE_IS_NOT_AVAILABLE_IN_READ_ONLY_MODE;

/**
 * Starts, once the cluster is started, an update that waits for it: a script that Jahia ignores for its suffix
 * {@code .skipped}. The module prepared it earlier, so {@code excludedModules} is read again here.
 */
@Component(name = "org.jahia.support.modulemanagement.clustering.patcher", service = EventHandler.class, property = {
        Constants.SERVICE_PID + "=org.jahia.support.modulemanagement.clustering.patcher",
        Constants.SERVICE_DESCRIPTION + "=Jahia Cluster Wide Update On Startup",
        Constants.SERVICE_VENDOR + "=" + Jahia.VENDOR_NAME,
        EventConstants.EVENT_TOPIC + "=" + FrameworkService.EVENT_TOPIC_LIFECYCLE,
        EventConstants.EVENT_FILTER + "=(type=" + FrameworkService.EVENT_TYPE_CLUSTER_STARTED + ")"}, immediate = true,
        configurationPid = "org.jahia.support.modulemanagement.services.ModuleManagementCommunityService", configurationPolicy = ConfigurationPolicy.REQUIRE)
public class ClusterWideUpdateOnStartup implements EventHandler {
    private final Logger logger = LoggerFactory.getLogger(ClusterWideUpdateOnStartup.class);

    private static final String SKIPPED = ".skipped";
    /** The suffix of a script that Jahia could not run: it ignores the file, which stays there for an administrator. */
    private static final String FAILED = ".failed";
    private static final Pattern WAITING_UPDATE = Pattern.compile("module-management-community-\\d{4}-\\d{2}-\\d{2}\\.clusterSynchronized\\.yaml\\.skipped");
    /** The line of the script that names its updates, such as {@code jcontent/3.7.0 : 3.7.1}. */
    private static final Pattern UPDATES_OF_THE_SCRIPT = Pattern.compile("log:log 'Bundles (.+) installed'");

    @Reference
    ProvisioningManager provisioningManager;
    private Set<Pattern> excludedModules = Collections.emptySet();
    private List<String> invalidExcludedModules = Collections.emptyList();

    @Activate
    public void activate(ModuleManagementCommunityConfig config) {
        readExcludedModules(config.excludedModules());
    }

    void readExcludedModules(String setting) {
        excludedModules = ModuleManagementCommunityServiceImpl.excludedModulePatterns(setting);
        invalidExcludedModules = ModuleManagementCommunityServiceImpl.entriesWithInvalidPattern(setting);
    }

    @Override
    public void handleEvent(org.osgi.service.event.Event event) {
        SettingsBean settingsBean = SettingsBean.getInstance();
        if (settingsBean.isMaintenanceMode() || settingsBean.isReadOnlyMode() || settingsBean.isFullReadOnlyMode()) {
            logger.warn(SERVICE_IS_NOT_AVAILABLE_IN_READ_ONLY_MODE);
            return;
        }
        if (!settingsBean.isProcessingServer() && !settingsBean.isClusterActivated()) {
            logger.warn("ModuleManagementCommunityService is available only on processing servers");
            return;
        }
        startWaitingUpdate(Path.of(settingsBean.getJahiaVarDiskPath(), "patches", "provisioning"));
    }

    /**
     * Starts the most recent update that waits and that excludedModules still allows, and drops those that it refuses.
     * An older one stays for the next start: Jahia then skips the modules that have a more recent version by now.
     */
    void startWaitingUpdate(Path folder) {
        try {
            List<Path> waiting = waitingUpdates(folder);
            if (waiting.isEmpty()) {
                logger.info("No cluster wide update on startup script found at {}", folder);
                return;
            }
            for (Path script : waiting) {
                String refusal = refusalToRun(script);
                if (refusal == null) {
                    Path started = folder.resolve(ModuleManagementCommunityServiceImpl.getProvisioningFilenameWithDateAndExtension(ModuleManagementCommunityServiceImpl.CLUSTER_SYNCHRONIZED_YAML, ".clusterSynchronized"));
                    Files.move(script, started, StandardCopyOption.REPLACE_EXISTING);
                    logger.info("The update that waited for the start of the cluster starts. Monitor results for patch file: {}", started);
                    return;
                }
                String name = script.getFileName().toString();
                Path dropped = folder.resolve(name.substring(0, name.length() - SKIPPED.length()) + FAILED);
                Files.move(script, dropped, StandardCopyOption.REPLACE_EXISTING);
                logger.error("The update that waited for the start of the cluster does not run, as {}. Its script is kept in {}", refusal, dropped);
            }
        } catch (IOException e) {
            logger.error("Execution of cluster wide update on startup failed with error: {}", e.getMessage(), e);
        }
    }

    /** The scripts that wait, the most recent first; the folder also holds the scripts that already ran. */
    private static List<Path> waitingUpdates(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) {
            return Collections.emptyList();
        }
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(file -> WAITING_UPDATE.matcher(file.getFileName().toString()).matches())
                    .sorted(Comparator.reverseOrder())
                    .collect(Collectors.toList());
        }
    }

    /** Why the script may not run, or null when it may. */
    private String refusalToRun(Path script) throws IOException {
        if (!invalidExcludedModules.isEmpty()) {
            return "these entries of excludedModules are not valid patterns: " + invalidExcludedModules;
        }
        Matcher updates = UPDATES_OF_THE_SCRIPT.matcher(Files.readString(script));
        if (!updates.find()) {
            return "it does not name its modules, so excludedModules cannot be checked";
        }
        List<String> excluded = Arrays.stream(updates.group(1).split(", "))
                .filter(this::isExcluded)
                .collect(Collectors.toList());
        return excluded.isEmpty() ? null : "excludedModules lists modules that it updates: " + excluded;
    }

    /** As when the update was prepared: an entry matches the name of the module, or its name and installed version. */
    private boolean isExcluded(String update) {
        String bundleKey = StringUtils.substringBefore(update, " : ");
        String anyVersion = StringUtils.substringBefore(bundleKey, "/") + "/";
        return excludedModules.stream().anyMatch(pattern -> pattern.matcher(bundleKey).matches() || pattern.matcher(anyVersion).matches());
    }
}
