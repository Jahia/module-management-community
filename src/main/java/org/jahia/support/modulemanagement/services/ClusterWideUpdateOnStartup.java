package org.jahia.support.modulemanagement.services;


import org.apache.commons.lang3.StringUtils;
import org.jahia.bin.Jahia;
import org.jahia.osgi.FrameworkService;
import org.jahia.services.provisioning.ProvisioningManager;
import org.jahia.settings.SettingsBean;
import org.jahia.support.modulemanagement.config.ModuleManagementCommunityConfig;
import org.osgi.framework.Bundle;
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
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.jahia.support.modulemanagement.services.ModuleManagementCommunityServiceImpl.SERVICE_IS_NOT_AVAILABLE_IN_READ_ONLY_MODE;

/**
 * Starts the updates that wait for the next start of Jahia, once it is started, with its cluster if it has one: scripts
 * that Jahia ignores for their suffix {@code .skipped}. The module prepared them earlier, so {@code excludedModules} and
 * the installed modules are checked again here.
 */
@Component(name = "org.jahia.support.modulemanagement.clustering.patcher", service = EventHandler.class, property = {
        Constants.SERVICE_PID + "=org.jahia.support.modulemanagement.clustering.patcher",
        Constants.SERVICE_DESCRIPTION + "=Jahia Cluster Wide Update On Startup",
        Constants.SERVICE_VENDOR + "=" + Jahia.VENDOR_NAME,
        EventConstants.EVENT_TOPIC + "=" + FrameworkService.EVENT_TOPIC_LIFECYCLE,
        EventConstants.EVENT_FILTER + "=" + ClusterWideUpdateOnStartup.STARTS}, immediate = true,
        configurationPid = "org.jahia.support.modulemanagement.services.ModuleManagementCommunityService", configurationPolicy = ConfigurationPolicy.REQUIRE)
public class ClusterWideUpdateOnStartup implements EventHandler {
    private final Logger logger = LoggerFactory.getLogger(ClusterWideUpdateOnStartup.class);

    /** The events that end the start of a cluster and of a single server. */
    static final String STARTS = "(|(type=" + FrameworkService.EVENT_TYPE_CLUSTER_STARTED + ")(type=" + FrameworkService.EVENT_TYPE_FINAL_START_LEVEL_REACHED + "))";
    private static final String SKIPPED = ".skipped";
    /** The suffix of a script that Jahia could not run: it ignores the file, which stays there for an administrator. */
    private static final String FAILED = ".failed";
    /** The name that 1.2.0 and older versions gave, with no time: only a cluster ran such a script. */
    private static final Pattern OLD_WAITING_UPDATE = Pattern.compile("module-management-community-\\d{4}-\\d{2}-\\d{2}\\.clusterSynchronized\\.yaml\\.skipped");
    private static final Pattern WAITING_UPDATE = Pattern.compile("module-management-community-\\d{4}-\\d{2}-\\d{2}(-\\d{6}-\\d{3})?\\.clusterSynchronized\\.yaml\\.skipped");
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
        if (!isEndOfStart(event.getProperty("type"), settingsBean.isClusterActivated())) {
            return;
        }
        if (settingsBean.isMaintenanceMode() || settingsBean.isReadOnlyMode() || settingsBean.isFullReadOnlyMode()) {
            logger.warn(SERVICE_IS_NOT_AVAILABLE_IN_READ_ONLY_MODE);
            return;
        }
        if (!settingsBean.isProcessingServer()) {
            logger.debug("Only the processing server prepares and runs the updates");
            return;
        }
        Set<String> installed = Arrays.stream(FrameworkService.getBundleContext().getBundles())
                .map(Bundle::getSymbolicName)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        startWaitingUpdates(Path.of(settingsBean.getJahiaVarDiskPath(), "patches", "provisioning"), installed, settingsBean.isClusterActivated());
    }

    /** The nodes of a cluster first synchronize their modules; Jahia tells the end of that to a cluster only. */
    static boolean isEndOfStart(Object eventType, boolean clustered) {
        return (clustered ? FrameworkService.EVENT_TYPE_CLUSTER_STARTED : FrameworkService.EVENT_TYPE_FINAL_START_LEVEL_REACHED).equals(eventType);
    }

    /**
     * Starts the updates that wait, and drops those that may not run any more. Jahia itself skips the modules that have
     * a more recent version by now.
     *
     * @param installed the names of the installed bundles
     * @param clustered false on a single server, where an old script never ran: an administrator can have given it up
     */
    void startWaitingUpdates(Path folder, Set<String> installed, boolean clustered) {
        try {
            List<Path> waiting = waitingUpdates(folder);
            if (waiting.isEmpty()) {
                logger.info("No update waits for this start of Jahia in {}", folder);
            }
            for (Path script : waiting) {
                startOrDrop(script, installed, clustered);
            }
        } catch (IOException e) {
            logger.error("The updates that wait for the next start of Jahia cannot be listed: {}", e.getMessage(), e);
        }
    }

    private void startOrDrop(Path script, Set<String> installed, boolean clustered) {
        try {
            String refusal = refusalToRun(script, installed, clustered);
            String name = StringUtils.substringBeforeLast(script.getFileName().toString(), SKIPPED);
            Path renamed = script.resolveSibling(refusal == null ? name : name + FAILED);
            Files.move(script, renamed, StandardCopyOption.REPLACE_EXISTING);
            if (refusal == null) {
                logger.info("The update that waited for the next start of Jahia starts. Monitor results for patch file: {}", renamed);
            } else {
                logger.error("The update that waited for the next start of Jahia does not run, as {}. Its script is kept in {}", refusal, renamed);
            }
        } catch (IOException e) {
            logger.error("The update that waited for the next start of Jahia could not start from {}: {}", script, e.getMessage(), e);
        }
    }

    /** The scripts that wait, the oldest first; the folder also holds the scripts that already ran. */
    private static List<Path> waitingUpdates(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) {
            return Collections.emptyList();
        }
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(file -> WAITING_UPDATE.matcher(file.getFileName().toString()).matches())
                    .sorted()
                    .collect(Collectors.toList());
        }
    }

    /** Why the script may not run, or null when it may. */
    private String refusalToRun(Path script, Set<String> installed, boolean clustered) throws IOException {
        if (!clustered && OLD_WAITING_UPDATE.matcher(script.getFileName().toString()).matches()) {
            return "an older version of this module prepared it and never ran it on a single server: prepare it again if you still need it";
        }
        if (!invalidExcludedModules.isEmpty()) {
            return "these entries of excludedModules are not valid patterns: " + invalidExcludedModules;
        }
        Matcher updates = UPDATES_OF_THE_SCRIPT.matcher(Files.readString(script));
        if (!updates.find()) {
            return "it does not name its modules, so excludedModules cannot be checked";
        }
        List<String> names = Arrays.asList(updates.group(1).split(", "));
        List<String> excluded = names.stream().filter(this::isExcluded).collect(Collectors.toList());
        if (!excluded.isEmpty()) {
            return "excludedModules lists modules that it updates: " + excluded;
        }
        List<String> removed = names.stream().filter(update -> !installed.contains(StringUtils.substringBefore(update, "/"))).collect(Collectors.toList());
        return removed.isEmpty() ? null : "it updates modules that are not installed any more: " + removed;
    }

    private boolean isExcluded(String update) {
        return ModuleManagementCommunityServiceImpl.isExcluded(excludedModules, StringUtils.substringBefore(update, " : "));
    }
}
