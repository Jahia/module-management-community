package org.jahia.support.modulemanagement.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.felix.utils.collections.MapToDictionary;
import org.apache.karaf.features.Feature;
import org.apache.karaf.features.FeaturesService;
import org.apache.maven.artifact.repository.metadata.Versioning;
import org.apache.maven.artifact.repository.metadata.io.xpp3.MetadataXpp3Reader;
import org.codehaus.plexus.util.xml.pull.XmlPullParserException;
import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.util.version.GenericVersionScheme;
import org.eclipse.aether.version.InvalidVersionSpecificationException;
import org.eclipse.aether.version.Version;
import org.eclipse.aether.version.VersionConstraint;
import org.eclipse.aether.version.VersionScheme;
import org.jahia.api.Constants;
import org.jahia.bin.Jahia;
import org.jahia.data.templates.JahiaTemplatesPackage;
import org.jahia.exceptions.JahiaRuntimeException;
import org.jahia.modules.graphql.provider.dxm.DataFetchingException;
import org.jahia.osgi.BundleResource;
import org.jahia.osgi.BundleState;
import org.jahia.osgi.BundleUtils;
import org.jahia.osgi.FrameworkService;
import org.jahia.services.content.*;
import org.jahia.services.content.decorator.JCRSiteNode;
import org.jahia.services.modulemanager.BundleInfo;
import org.jahia.services.modulemanager.ModuleManager;
import org.jahia.services.modulemanager.spi.BundleService;
import org.jahia.services.provisioning.ProvisioningManager;
import org.jahia.services.query.QueryResultWrapper;
import org.jahia.services.sites.JahiaSite;
import org.jahia.services.sites.JahiaSitesService;
import org.jahia.services.templates.JahiaTemplateManagerService;
import org.jahia.services.usermanager.JahiaUser;
import org.jahia.services.usermanager.JahiaUserManagerService;
import org.jahia.settings.SettingsBean;
import org.jahia.support.modulemanagement.DeploymentOutcome;
import org.jahia.support.modulemanagement.ExportOptions;
import org.jahia.support.modulemanagement.ModuleManagementCommunityService;
import org.jahia.support.modulemanagement.UpdateModulesResult;
import org.jahia.support.modulemanagement.config.ModuleManagementCommunityConfig;
import org.jahia.support.modulemanagement.dependencies.ModuleDependencies;
import org.jahia.support.modulemanagement.dependencies.UpdateDependencyCheck;
import org.jahia.support.modulemanagement.security.SecurityFix;
import org.jahia.support.modulemanagement.security.SecurityFixes;
import org.jahia.support.modulemanagement.security.SecurityFixesUnavailableException;
import org.jahia.support.modulemanagement.store.StoreDownloadUrlPolicy;
import org.jahia.support.modulemanagement.store.StoreIndexHttpFetcher;
import org.jahia.support.modulemanagement.store.StoreIndexUrlRejectedException;
import org.jahia.support.modulemanagement.store.StoreIndexUrlValidator;
import org.ops4j.pax.url.mvn.MavenResolver;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.startlevel.BundleStartLevel;
import org.osgi.service.cm.ConfigurationAdmin;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ConfigurationPolicy;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.metatype.annotations.Designate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.query.Query;
import java.io.*;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

@Component(service = ModuleManagementCommunityService.class, immediate = true, configurationPid = "org.jahia.support.modulemanagement.services.ModuleManagementCommunityService", configurationPolicy = ConfigurationPolicy.REQUIRE)
@Designate(ocd = ModuleManagementCommunityConfig.class)
public class ModuleManagementCommunityServiceImpl implements ModuleManagementCommunityService {
    public static final String SERVICE_IS_NOT_AVAILABLE_IN_READ_ONLY_MODE = "ModuleManagementCommunityService is not available in read-only mode";
    public static final String SNAPSHOT = "SNAPSHOT";
    public static final String INVALID_VERSION_SPECIFICATION = "Invalid version specification";
    public static final String CLUSTER_SYNCHRONIZED_YAML_SKIPPED = "module-management-community.clusterSynchronized.yaml.skipped"; // We need to use skipped suffix to avoid execution on startup before cluster is ready
    public static final String CLUSTER_SYNCHRONIZED_YAML = "module-management-community.clusterSynchronized.yaml";

    // ── Internal string constants (de-duplicated literals) ───────────────────────
    private static final String VERSION = "version";
    private static final String GROUP_ID = "groupId";
    private static final String JAHIA_GROUP_ID = "Jahia-GroupId";
    private static final String JCR_CONTENT = "jcr:content";
    private static final String JCR_DATA = "jcr:data";
    private static final String NT_MODULE_MANAGEMENT_BUNDLE = "jnt:moduleManagementBundle";
    private static final String BUNDLE_PREFIX = "Bundle ";
    private static final String JCR_BUNDLES_BASE_PATH = "/module-management/bundles";
    private static final String JCR_PATH_SEPARATOR = "/";
    // Minimum number of "/"-split parts for a valid managed bundle path
    // /module-management/bundles/{group}/{symbolicName}/{version}/{file} → leading "" + 6 segments.
    private static final int MIN_JCR_BUNDLE_PATH_PARTS = 7;
    private static final String YAML_FORMAT = "yaml";
    private static final String MVN_PREFIX = "mvn:";
    private static final String YAML_EXTENSION = ".yaml";
    private static final DateTimeFormatter SCRIPT_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss-SSS");
    // YAML provisioning script fragments
    private static final String YAML_INSTALL_OR_UPGRADE = "- installOrUpgradeBundle:\n";
    private static final String YAML_URL_PREFIX = "  - url: '";
    private static final String YAML_START_LEVEL = "    startLevel: ";
    private static final String YAML_AUTOSTART_TRUE = "  autoStart: true\n";
    // siteKey must be a simple identifier to be safe in YAML / karaf commands
    private static final Pattern SITE_KEY_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]+$");
    private static final Pattern UNSAFE_IN_SCRIPT_TEXT = Pattern.compile("[^a-zA-Z0-9 ._:/,()+-]");
    // Cap the store-index read to defend against an oversized / malicious response body
    private static final int MAX_STORE_INDEX_BYTES = StoreIndexHttpFetcher.MAX_STORE_INDEX_BYTES;
    // Same cap, applied to an admin-supplied provisioning YAML upload
    private static final int MAX_UPLOAD_BYTES = 32 * 1024 * 1024; // 32 MB
    // Zip-bomb defences for archive import
    private static final long MAX_TOTAL_UNCOMPRESSED_BYTES = 1024L * 1024 * 1024; // 1 GB
    private static final int MAX_ZIP_ENTRIES = 10_000;

    /**
     * URL of the Jahia store module catalogue — configurable, refreshed periodically by the background job.
     */
    private static final String STORE_MODULE_LIST_URL =
            "https://store.jahia.com/en/sites/private-app-store/contents/modules-repository.moduleList.json";

    private final Logger logger = LoggerFactory.getLogger(ModuleManagementCommunityServiceImpl.class);

    // ── Store index (replaces Maven for Jahia module update checks) ──────────────
    /**
     * Immutable snapshot; replaced atomically on every refresh. Held in an {@link AtomicReference}
     * so concurrent request threads always observe a fully-built, consistent map (volatile alone
     * is insufficient for object references that must be published atomically — Sonar S3077).
     */
    private final AtomicReference<Map<String, StoreModuleEntry>> storeModuleIndex =
            new AtomicReference<>(Collections.emptyMap());
    /**
     * Effective URL read from OSGi config at activation time.
     */
    private String storeModuleListUrl = STORE_MODULE_LIST_URL;
    /**
     * Current Jahia version, parsed once at activation for store compatibility checks.
     */
    private org.osgi.framework.Version jahiaVersion;

    /**
     * Lightweight record representing one module entry from the Jahia store catalogue.
     * Versions are stored in the order they appear in the JSON (not necessarily sorted).
     */
    private static final class StoreModuleEntry {
        final String name;       // OSGi symbolic name
        final String groupId;    // Maven groupId
        final String storeUrl;   // Jahia store page URL (module-level remoteUrl)
        final String title;      // Human-readable display title
        final String icon;       // Icon image URL
        final String status;     // Support status in the store, such as supported or community; null when absent
        /**
         * All known version strings (may include SNAPSHOTs).
         */
        final List<String> versions;
        /**
         * version → download URL; each version of {@link #versions} has one that {@code StoreDownloadUrlPolicy} accepts.
         */
        final Map<String, String> downloadUrls;
        /**
         * version → minimum Jahia version string required (e.g. {@code "8.1.6.0"}).
         */
        final Map<String, String> requiredVersions;

        StoreModuleEntry(JsonNode module, List<String> versions, Map<String, String> downloadUrls,
                         Map<String, String> requiredVersions) {
            this.name = module.path("name").asText(null);
            this.groupId = module.path(GROUP_ID).asText(null);
            this.storeUrl = httpsLink(module.path("remoteUrl").asText(null));
            this.title = module.path("title").asText(null);
            this.icon = httpsLink(module.path("icon").asText(null));
            this.status = StringUtils.trimToNull(module.path("status").asText(null));
            this.versions = versions;
            this.downloadUrls = downloadUrls;
            this.requiredVersions = requiredVersions;
        }

        /** The administration page opens the link in the browser of an administrator: null unless it is an https URL. */
        private static String httpsLink(String url) {
            return url != null && url.regionMatches(true, 0, "https://", 0, 8) ? url : null;
        }
    }

    @Reference
    ProvisioningManager provisioningManager;

    @Reference
    FeaturesService featuresService;

    @Reference
    JCRTemplate jcrTemplate;

    @Reference
    JahiaUserManagerService jahiaUserManagerService;

    @Reference
    JahiaTemplateManagerService jahiaTemplateManagerService;

    @Reference
    JahiaSitesService jahiaSitesService;

    @Reference
    ConfigurationAdmin configurationAdmin;

    /**
     * Immutable, atomically-published snapshot of the last check of the updates. A publish is a single
     * reference swap, so a reader never sees the map of one check with the time or the flag of another.
     * A snapshot is in one of three states:
     * <ul>
     *     <li>empty: no map and no time, the cache answers no call;</li>
     *     <li>a map with no time: the store index was empty, so the check compared no Jahia module. The
     *     cache answers no call, and only {@link #updateModules} reads the updates that Maven found;</li>
     *     <li>a map with a time: the cache answers the calls of the next two hours, and {@code withMaven}
     *     says whether it also answers a call with {@code jahiaOnly} false.</li>
     * </ul>
     * A snapshot with {@code storeUnreachable} comes from a read of the store that failed: it compared the modules with
     * the index of an earlier read, keeps the time of the previous check, and answers the calls that are not forced
     * while that time is less than {@link #UNREACHABLE_STORE_MAX_AGE} old. Past that age, or with no time, a failed
     * read publishes an empty map with {@code storeUnreachableTooLong}, which answers the calls that are not forced
     * until a read of the store works.
     * The {@code updates} map is always a fully-built unmodifiable map. Per Sonar S3077 the reference is
     * held in an {@link AtomicReference} rather than a plain volatile field.
     */
    private static final class UpdatesSnapshot {
        final Map<String, String> updates;
        final Instant checkedAt;
        /** True when the check also compared the plain OSGi bundles against Maven: {@code jahiaOnly} false, and Maven was available. */
        final boolean withMaven;
        /** True when a read of the store index failed, so the check kept the index of an earlier read. */
        final boolean storeUnreachable;
        /** True when the store has been unreachable past {@link #UNREACHABLE_STORE_MAX_AGE}: the map is empty. */
        final boolean storeUnreachableTooLong;

        UpdatesSnapshot(Map<String, String> updates, Instant checkedAt, boolean withMaven, boolean storeUnreachable) {
            this(updates, checkedAt, withMaven, storeUnreachable, false);
        }

        UpdatesSnapshot(Map<String, String> updates, Instant checkedAt, boolean withMaven, boolean storeUnreachable,
                        boolean storeUnreachableTooLong) {
            this.updates = updates;
            this.checkedAt = checkedAt;
            this.withMaven = withMaven;
            this.storeUnreachable = storeUnreachable;
            this.storeUnreachableTooLong = storeUnreachableTooLong;
        }
    }

    /**
     * The empty/not-populated snapshot: no updates map, no check timestamp.
     */
    private static final UpdatesSnapshot EMPTY_SNAPSHOT = new UpdatesSnapshot(null, null, false, false);

    /** How long a check answers the calls that are not forced. */
    private static final Duration UPDATES_CACHE_WINDOW = Duration.ofHours(2);
    /** How long the result of a check is shown while the store does not answer. */
    private static final Duration UNREACHABLE_STORE_MAX_AGE = Duration.ofHours(24);

    private final AtomicReference<UpdatesSnapshot> updatesSnapshot = new AtomicReference<>(EMPTY_SNAPSHOT);
    /** The clock of the check times; a test sets its own. */
    Clock clock = Clock.systemUTC();
    private final UpdateDependencyCheck dependencyCheck = new UpdateDependencyCheck(
            url -> ModuleDependencies.fromManifest(StoreIndexHttpFetcher.fetchManifest(url)));
    private BundleContext bundleContext;
    /** What follows an entry of excludedModules in a bundle key: a dot and the rest of a name, or the version. */
    private static final String EXCLUDED_MODULE_SUFFIX = "([./].*)?";
    private Set<Pattern> excludeModules;
    /** The entries of excludedModules that are not valid patterns; a test sets its own. */
    List<String> invalidExcludedModules = Collections.emptyList();
    private int maxModulesToUpdate;
    /** False when the cron expression of the scheduled updates is empty; a test sets its own. */
    boolean scheduledUpdatesEnabled;
    /** True when a scheduled update installs the security fixes alone; a test sets its own. */
    boolean securityUpdatesOnly;

    @Activate
    public void activate(ModuleManagementCommunityConfig config, BundleContext bundleContext) {
        this.bundleContext = bundleContext;
        this.storeModuleListUrl = resolveStoreModuleListUrl(config.storeModuleListUrl());
        this.jahiaVersion = new org.osgi.framework.Version(Jahia.VERSION);
        logger.info("ModuleManagementCommunityService activated — Jahia {} — store index URL: {}",
                jahiaVersion, storeModuleListUrl);
        // Read before the return of the read-only mode: a job can run once that mode ends, with no new activation
        logger.info("Excluded modules: {}", config.excludedModules());
        excludeModules = excludedModulePatterns(config.excludedModules());
        invalidExcludedModules = entriesWithInvalidPattern(config.excludedModules());
        if (!invalidExcludedModules.isEmpty()) {
            logger.error("excludedModules has entries that are not valid patterns: {}. Until they are corrected, no scheduled update runs and updateOnModuleStartup prepares none", invalidExcludedModules);
        }
        maxModulesToUpdate = config.maxModulesToUpdate();
        scheduledUpdatesEnabled = StringUtils.isNotBlank(config.updateModulesInBackgroundCron());
        securityUpdatesOnly = config.updateModulesInBackgroundSecurityOnly();
        SettingsBean settingsBean = SettingsBean.getInstance();
        if (settingsBean.isMaintenanceMode() || settingsBean.isReadOnlyMode() || settingsBean.isFullReadOnlyMode()) {
            logger.warn(SERVICE_IS_NOT_AVAILABLE_IN_READ_ONLY_MODE);
            return;
        }

        configureStoreIndexRefresh(config.refreshModuleUpdatesInBackgroundCron());
        if (settingsBean.isProcessingServer()) {
            loadStoreIndexOnStartup(updatesOnStartup(config.updateOnModuleStartup()));
        }
    }

    /** Creates the configuration that starts the scheduled refresh of the store index, when it has a cron expression. */
    private void configureStoreIndexRefresh(@Nullable String cron) {
        if (cron == null) {
            return;
        }
        try {
            Map<String, String> properties = new HashMap<>();
            properties.put("refreshModuleUpdatesInBackgroundCron", cron);
            configurationAdmin.getConfiguration("org.jahia.support.modulemanagement.services.RefreshModuleUpdatesInBackground", null).updateIfDifferent(new MapToDictionary(properties));
            logger.info("Configuration for RefreshModuleUpdatesInBackground updated with cron expression: {}", cron);
        } catch (IOException e) {
            logger.error("Error updating configuration for RefreshModuleUpdatesInBackground", e);
        }
    }

    /** Loads the store index in the background, then updates the modules when the configuration asks for it. */
    private void loadStoreIndexOnStartup(boolean updateModules) {
        if (updateModules) {
            logger.info("ModuleManagementCommunityService is configured to update modules on startup");
            if (securityUpdatesOnly) {
                logger.warn("updateOnModuleStartup installs every update: updateModulesInBackgroundSecurityOnly applies only to the scheduled updates");
            }
            // Load the store index first (fast), then trigger the actual update
            CompletableFuture.runAsync(() -> {
                refreshStoreIndex();
                try {
                    updateModules(true, false, null, true, true, true, false);
                    logger.info("Modules update upon startup is done successfully");
                } catch (IOException e) {
                    logger.error("Error updating modules on startup", e);
                }
            }).exceptionally(ex -> {
                logger.error("Error during module update on startup", ex);
                return null;
            });
        } else {
            // Fast path: load the JSON store index asynchronously.
            // No Maven calls at startup — the UI is responsive immediately.
            CompletableFuture.runAsync(() -> {
                refreshStoreIndex();
                logger.info("Store module index loaded upon startup");
            }).exceptionally(ex -> {
                logger.error("Error loading store module index on startup", ex);
                return null;
            });
            logger.info("ModuleManagementCommunityService startup: store index refresh scheduled");
        }
    }

    /**
     * The patterns of the bundle keys, {@code symbolicName/version}, that no update touches: each entry excludes the
     * module of that name, and the modules whose name starts with the entry and a dot.
     *
     * @param excludedModules the entries, separated by commas, or null
     */
    static Set<Pattern> excludedModulePatterns(@Nullable String excludedModules) {
        return excludedModuleEntries(excludedModules)
                .filter(entry -> !isInvalidPattern(entry))
                .map(entry -> Pattern.compile(entry + EXCLUDED_MODULE_SUFFIX))
                .collect(Collectors.toSet());
    }

    /**
     * Whether an entry excludes the installed bundle {@code symbolicName/version}: by its name, or by its name and
     * version. The same rule applies when an update is prepared and when one that waited starts.
     */
    static boolean isExcluded(Set<Pattern> excludedModules, String bundleKey) {
        String anyVersion = StringUtils.substringBefore(bundleKey, "/") + "/";
        return excludedModules.stream().anyMatch(pattern -> pattern.matcher(bundleKey).matches() || pattern.matcher(anyVersion).matches());
    }

    /**
     * The entries that are not valid patterns. Such an entry excludes nothing, so the module that it was meant to
     * protect is not known: no update may run on its own.
     *
     * @param excludedModules the entries, separated by commas, or null
     */
    static List<String> entriesWithInvalidPattern(@Nullable String excludedModules) {
        return excludedModuleEntries(excludedModules)
                .filter(ModuleManagementCommunityServiceImpl::isInvalidPattern)
                .collect(Collectors.toList());
    }

    private static Stream<String> excludedModuleEntries(@Nullable String excludedModules) {
        return Arrays.stream(StringUtils.defaultString(excludedModules).split(","))
                .map(String::trim)
                .filter(StringUtils::isNotEmpty);
    }

    private static boolean isInvalidPattern(String entry) {
        try {
            Pattern.compile(entry + EXCLUDED_MODULE_SUFFIX);
            return false;
        } catch (PatternSyntaxException e) {
            return true;
        }
    }

    /** False when the setting is off, and when an entry of excludedModules is not valid. */
    boolean updatesOnStartup(boolean updateOnModuleStartup) {
        return updateOnModuleStartup && invalidExcludedModules.isEmpty();
    }

    /**
     * Updates modules based on the provided parameters.
     *
     * @param jahiaOnly If true, only Jahia modules will be considered.
     * @param dryRun    If true, no actual updates will be performed, just a check for available updates.
     * @param filters   List of regex patterns to filter modules by their names.
     * @return the updates in the script, the script, the updates left out of the script because a
     *         dependency would be unmet after the batch, and the updates in the script whose
     *         dependencies could not be checked, each with its reason; the script is null when no
     *         update goes in it
     * @throws IOException If an error occurs during the update process.
     */

    @Override
    public UpdateModulesResult updateModules(boolean jahiaOnly, boolean dryRun, List<String> filters, boolean autostart, boolean uninstallPrevious, boolean forceUpdateAll, boolean onStartup) throws IOException {
        SettingsBean settingsBean = SettingsBean.getInstance();
        if (settingsBean.isMaintenanceMode() || settingsBean.isReadOnlyMode() || settingsBean.isFullReadOnlyMode()) {
            logger.warn(SERVICE_IS_NOT_AVAILABLE_IN_READ_ONLY_MODE);
            return new UpdateModulesResult(Collections.emptySet(), null);
        }
        if (!settingsBean.isProcessingServer()) {
            logger.warn("ModuleManagementCommunityService is available only on processing servers");
            return new UpdateModulesResult(Collections.emptySet(), null);
        }

        if (!dryRun && !jahiaOnly && CollectionUtils.isEmpty(filters)) {
            throw new DataFetchingException("Updating all available bundles not permitted");
        }

        // Get or refresh the list of available updates
        Set<String> updates = listAvailableUpdates(jahiaOnly, filters, false);
        if (updates.isEmpty()) {
            return new UpdateModulesResult(Collections.emptySet(), null);
        }

        String limitWarning = checkUpdateLimit(updates.size(), maxModulesToUpdate, forceUpdateAll, dryRun);

        return installUpdates(updates, updatesSnapshot.get().updates,
                new UpdateOptions(dryRun, autostart, uninstallPrevious, onStartup, limitWarning));
    }

    /** How {@link #installUpdates} runs, and the warning about the limit that its result carries. */
    static final class UpdateOptions {
        final boolean dryRun;
        final boolean autostart;
        final boolean uninstallPrevious;
        final boolean onStartup;
        final String limitWarning;

        UpdateOptions(boolean dryRun, boolean autostart, boolean uninstallPrevious, boolean onStartup, String limitWarning) {
            this.dryRun = dryRun;
            this.autostart = autostart;
            this.uninstallPrevious = uninstallPrevious;
            this.onStartup = onStartup;
            this.limitWarning = limitWarning;
        }
    }

    /**
     * Checks the dependencies of the updates, then writes the script that provisioning runs, or only logs it in a dry run.
     *
     * @param updates        the update keys to install
     * @param currentUpdates the download URL of each update, by update key
     */
    UpdateModulesResult installUpdates(Set<String> updates, Map<String, String> currentUpdates, UpdateOptions options) throws IOException {
        if (logger.isInfoEnabled()) {
            logger.info("Updating modules: {}", String.join(", ", updates));
        }

        SettingsBean settingsBean = SettingsBean.getInstance();
        UpdatePlan plan = planUpdates(updates, currentUpdates, dependencyCheck, activeModules());
        Map<String, String> skipped = plan.dependencies.getSkipped();
        if (!skipped.isEmpty()) {
            logger.warn("Skipping module updates that would leave a dependency unmet: {}", skipped);
        }
        updates = plan.updates;
        if (updates.isEmpty()) {
            return new UpdateModulesResult(Collections.emptySet(), null, skipped, Collections.emptyMap(), options.limitWarning);
        }
        String yamlScript = buildUpdateScript(updates, currentUpdates, ModuleManagementCommunityServiceImpl::startLevelOf,
                settingsBean.getModuleStartLevel(), options.autostart, options.uninstallPrevious);
        if (!options.dryRun) {
            if (options.onStartup) {
                // Save script in SettingsBean.var path /patches on disk for running upon startup
                FileUtils.write(Path.of(settingsBean.getJahiaVarDiskPath(), "patches", "provisioning", getProvisioningFilenameWithDateAndExtension(CLUSTER_SYNCHRONIZED_YAML_SKIPPED, ".clusterSynchronized")).toFile(), yamlScript, StandardCharsets.UTF_8, false);
            } else {
                FileUtils.write(Path.of(settingsBean.getJahiaVarDiskPath(), "patches", "provisioning", updateScriptFilename(LocalDateTime.now())).toFile(), yamlScript, StandardCharsets.UTF_8, false);
                updatesSnapshot.set(EMPTY_SNAPSHOT); // Clear the cache after execution
            }
        } else {
            FileUtils.write(File.createTempFile("module-management-community-temp", YAML_EXTENSION, new File(settingsBean.getTmpContentDiskPath())), yamlScript, "UTF-8", true);
            logger.info("Dry run mode enabled, not executing provisioning script:\n{}", yamlScript);
        }

        return new UpdateModulesResult(updates, yamlScript, skipped, plan.dependencies.getUnchecked(), options.limitWarning);
    }

    @Override
    public UpdateModulesResult updateModulesOnSchedule() throws IOException {
        // Jahia refuses to delete a job in read-only mode, so a job can outlive the setting that created it
        String refusal = scheduledUpdatesEnabled ? refusalToCheck() : "updateModulesInBackgroundCron is empty";
        if (refusal != null) {
            logger.warn("Skipping the scheduled module updates: {}", refusal);
            return new UpdateModulesResult(Collections.emptySet(), null);
        }
        if (!invalidExcludedModules.isEmpty()) {
            throw new DataFetchingException("No scheduled update runs until these entries of excludedModules are corrected, as they are not valid patterns: " + invalidExcludedModules);
        }
        // Nobody watches this update: it does not install from the index of an earlier read, nor from the bundled one
        if (!refreshStoreIndex()) {
            logger.warn("Skipping the scheduled module updates: the store did not answer");
            return new UpdateModulesResult(Collections.emptySet(), null);
        }
        UpdateModulesResult result = securityUpdatesOnly ? installSecurityFixes()
                : updateModules(true, false, null, true, true, false, false);
        logger.info("Scheduled module updates: {} update(s) sent to provisioning, {} skipped",
                result.getModules().size(), result.getSkipped().size());
        return result;
    }

    /**
     * Installs, for each module with known security issues, the lowest version that fixes them, within the limit. A
     * module whose fix cannot be installed stays as it is: no other version is tried.
     */
    private UpdateModulesResult installSecurityFixes() throws IOException {
        List<SecurityFix> fixes;
        try {
            fixes = readSecurityFixes();
        } catch (SecurityFixesUnavailableException e) {
            logger.warn("Skipping the scheduled security updates: {}", e.getMessage(), e.getCause());
            return new UpdateModulesResult(Collections.emptySet(), null);
        }
        Map<String, String> downloadUrls = new TreeMap<>();
        Map<String, String> skipped = new TreeMap<>();
        for (SecurityFix fix : fixes) {
            String update = sanitizeForLog(fix.getModuleName() + "/" + fix.getInstalledVersion() + " : " + fix.getFixedVersion());
            String advisories = sanitizeForLog(String.join(", ", fix.getAdvisories()));
            try {
                downloadUrls.put(update, downloadUrlOf(fix));
                logger.info("Security update {} fixes {}", update, advisories);
            } catch (FixNotInstallableException e) {
                logger.warn("Skipping the security update {}, which fixes {}: {}", update, advisories, e.getMessage());
                skipped.put(update, e.getMessage());
            }
        }
        if (downloadUrls.isEmpty()) {
            return new UpdateModulesResult(Collections.emptySet(), null, skipped);
        }
        checkUpdateLimit(downloadUrls.size(), maxModulesToUpdate, false, false);
        UpdateModulesResult result = installUpdates(downloadUrls.keySet(), downloadUrls, new UpdateOptions(false, true, true, false, null));
        skipped.putAll(result.getSkipped());
        return new UpdateModulesResult(result.getModules(), result.getYamlScript(), skipped, result.getUnchecked());
    }

    /** Test seam: the fixes come from another module. */
    List<SecurityFix> readSecurityFixes() throws SecurityFixesUnavailableException {
        return SecurityFixes.read(bundleContext);
    }

    /** Its message says why the fix cannot be installed on this server. */
    private static final class FixNotInstallableException extends Exception {
        private static final long serialVersionUID = 1L;

        FixNotInstallableException(String message) {
            super(message);
        }
    }

    /** @return the download URL of the fixed version */
    private String downloadUrlOf(SecurityFix fix) throws FixNotInstallableException {
        String name = fix.getModuleName();
        Bundle active = Arrays.stream(bundleContext.getBundles())
                .filter(bundle -> bundle.getState() == Bundle.ACTIVE && name.equals(bundle.getSymbolicName()))
                .findFirst().orElseThrow(() -> new FixNotInstallableException("the module is not active"));
        if (isExcluded(excludeModules, name + "/" + active.getVersion())) {
            throw new FixNotInstallableException("excludedModules lists the module");
        }
        VersionScheme vs = new GenericVersionScheme();
        try {
            Version installed = vs.parseVersion(active.getVersion().toString());
            Version fixed = vs.parseVersion(fix.getFixedVersion());
            if (!installed.equals(vs.parseVersion(fix.getInstalledVersion()))) {
                throw new FixNotInstallableException("the version " + installed + " is active, and the security report describes " + fix.getInstalledVersion());
            }
            StoreModuleEntry entry = storeEntry(active);
            if (entry == null) {
                throw new FixNotInstallableException("the store does not offer the module");
            }
            // The advisory can write 4.2 for the 4.2.0 of the store
            String offered = null;
            for (String version : entry.versions) {
                if (fixed.equals(vs.parseVersion(version))) {
                    offered = version;
                }
            }
            if (offered == null) {
                throw new FixNotInstallableException("the store does not offer " + fix.getFixedVersion());
            }
            String requiredVersion = entry.requiredVersions.get(offered);
            if (!isCompatibleWithJahia(requiredVersion)) {
                throw new FixNotInstallableException("it requires Jahia " + requiredVersion);
            }
            if (highestInstalledVersion(name, installed, vs).compareTo(fixed) >= 0) {
                throw new FixNotInstallableException("a version as high is installed next to the active one");
            }
            return entry.downloadUrls.get(offered);
        } catch (InvalidVersionSpecificationException e) {
            throw new FixNotInstallableException("its versions cannot be compared: " + e.getMessage());
        }
    }

    @Override
    public int getMaxModulesToUpdate() {
        return maxModulesToUpdate;
    }

    /**
     * Refuses an update of more modules than the limit, unless it is forced; a dry run above the limit runs, with a
     * warning that the real run would be refused.
     *
     * @param updates            the number of modules that the update would update
     * @param maxModulesToUpdate the limit, 0 for no limit
     * @return the warning of a dry run above the limit, or null
     * @throws DataFetchingException when a real update is above the limit and not forced
     */
    String checkUpdateLimit(int updates, int maxModulesToUpdate, boolean forceUpdateAll, boolean dryRun) {
        if (forceUpdateAll || maxModulesToUpdate <= 0 || updates <= maxModulesToUpdate) {
            return null;
        }
        String excess = "Found " + updates + " modules with updates, more than the limit of " + maxModulesToUpdate + " (maxModulesToUpdate)";
        if (dryRun) {
            return "Warning: the real run will be refused. " + excess +
                    ": raise the limit, or, as a super administrator, force the update.";
        }
        logger.warn("Found {} modules with updates, more than the limit of {}", updates, maxModulesToUpdate);
        throw new DataFetchingException(excess + ": please refine the filters, or raise the limit");
    }

    /** The updates that go in the script, sorted, and the outcome of the dependency check of the batch. */
    static final class UpdatePlan {
        final Set<String> updates;
        final UpdateDependencyCheck.Outcome dependencies;

        UpdatePlan(Set<String> updates, UpdateDependencyCheck.Outcome dependencies) {
            this.updates = updates;
            this.dependencies = dependencies;
        }
    }

    /**
     * Checks the dependencies of a batch and leaves out of it each update that the check skips.
     *
     * @param updates        the update keys of the batch
     * @param currentUpdates the download URL of each available update, by update key, or null when the
     *                       list of available updates was cleared
     * @param check          the dependency check
     * @param active         the active modules, by symbolic name
     * @throws DataFetchingException when the list of available updates changed since the batch was listed
     */
    static UpdatePlan planUpdates(Set<String> updates, Map<String, String> currentUpdates, UpdateDependencyCheck check,
                                  Map<String, ModuleDependencies> active) throws IOException {
        if (currentUpdates == null) {
            throw new DataFetchingException("The list of available updates was cleared during the update, please try again");
        }
        Set<String> sorted = updates.stream().sorted().collect(Collectors.toCollection(LinkedHashSet::new));
        for (String updateKey : sorted) {
            if (currentUpdates.get(updateKey) == null) {
                throw new DataFetchingException("The update " + updateKey + " left the list of available updates during the update, please try again");
            }
        }
        UpdateDependencyCheck.Outcome dependencies = check.check(sorted, currentUpdates, active);
        sorted.removeAll(dependencies.getSkipped().keySet());
        return new UpdatePlan(sorted, dependencies);
    }

    /** The text of a single-quoted YAML scalar, in which a single quote is written twice */
    static String yamlQuoted(String value) {
        return value == null ? null : value.replace("'", "''");
    }

    /** The names for a message or a comment of a script: a character that could end that text becomes an underscore. */
    private static String scriptText(Collection<String> names) {
        return UNSAFE_IN_SCRIPT_TEXT.matcher(String.join(", ", names)).replaceAll("_");
    }

    /** Reads the script of an imported archive, with the limit of a script uploaded on its own. */
    static String readImportedScript(File yamlFile, int maxBytes) throws IOException {
        if (yamlFile.length() > maxBytes) {
            throw new IOException(yamlFile.getName() + " exceeds the maximum allowed size of " + maxBytes + " bytes");
        }
        return FileUtils.readFileToString(yamlFile, StandardCharsets.UTF_8);
    }

    /**
     * Builds the provisioning script that installs or upgrades each update.
     *
     * @param startLevels      the start level of the installed bundle of an update key
     * @param moduleStartLevel the start level that Jahia gives a module, which the script leaves out
     */
    static String buildUpdateScript(Set<String> updates, Map<String, String> downloadUrls, ToIntFunction<String> startLevels,
                                    int moduleStartLevel, boolean autostart, boolean uninstallPrevious) {
        StringBuilder sb = new StringBuilder();
        sb.append(YAML_INSTALL_OR_UPGRADE);
        for (String bundleKey : updates) {
            sb.append(YAML_URL_PREFIX).append(yamlQuoted(downloadUrls.get(bundleKey))).append("'\n");
            int startLevel = startLevels.applyAsInt(bundleKey);
            if (startLevel != moduleStartLevel) {
                sb.append(YAML_START_LEVEL).append(startLevel).append("\n");
            }
        }
        sb.append("  autoStart: ").append(autostart).append("\n");
        sb.append("  uninstallPreviousVersion: ").append(uninstallPrevious).append("\n");
        sb.append("  ignoreChecks: true").append("\n");
        sb.append("- karafCommand: \"log:log 'Bundles ").append(scriptText(updates)).append(" installed'\"\n");
        return sb.toString();
    }

    private static int startLevelOf(String bundleKey) {
        Bundle bundle = BundleUtils.getBundle(StringUtils.substringBeforeLast(bundleKey, "/"), StringUtils.substringAfterLast(bundleKey, "/").split(":")[0].trim());
        return bundle.adapt(BundleStartLevel.class).getStartLevel();
    }

    private Map<String, ModuleDependencies> activeModules() {
        Map<String, ModuleDependencies> active = new HashMap<>();
        for (Bundle bundle : bundleContext.getBundles()) {
            if (bundle.getState() == Bundle.ACTIVE && bundle.getSymbolicName() != null) {
                active.put(bundle.getSymbolicName(), ModuleDependencies.fromBundle(bundle));
            }
        }
        return active;
    }

    /**
     * The file of an update script, down to the millisecond: a scheduled update does not overwrite the script of an
     * administrator that provisioning has not read yet.
     */
    static String updateScriptFilename(LocalDateTime time) {
        return "module-management-community-" + time.format(SCRIPT_TIME_FORMAT) + YAML_EXTENSION;
    }

    @Nonnull
    public static String getProvisioningFilenameWithDateAndExtension(String baseName, String extension) {
        String dateStr = java.time.LocalDate.now().toString();
        return baseName.replace(extension, "-" + dateStr + extension);
    }

    /**
     * Strips CR, LF and other ISO control characters from a user-controlled value before it is
     * written to the log, defeating log-forging / log-injection (Sonar javasecurity:S5145).
     */
    private static String sanitizeForLog(String value) {
        if (value == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!Character.isISOControl(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * Lists available updates for modules based on the provided filters.
     *
     * <p><strong>Fast path (Jahia modules)</strong>: compares installed bundles whose
     * {@code Jahia-Module-Type} header is set against the in-memory store index loaded from
     * {@code modules-repository.moduleList.json}. No Maven network calls are needed.
     *
     * <p><strong>Slow path (non-Jahia bundles)</strong>: still uses Maven metadata lookup, but
     * only executed when {@code jahiaOnly = false} is explicitly requested.
     *
     * @param jahiaOnly   If true, only Jahia modules (module / system / templatesSet) are checked.
     * @param filters     Optional regex patterns to restrict which modules are checked.
     * @param forceUpdate When true, bypass the 2-hour result cache and read the store index again. When the store
     *                    does not answer, the check keeps the current index and the time of the previous check.
     * @return Set of update keys in the form {@code symbolicName/currentVersion : latestVersion}.
     */
    @Override
    public Set<String> listAvailableUpdates(boolean jahiaOnly, List<String> filters, boolean forceUpdate) throws IOException {
        List<Pattern> patterns = getPatternList(filters);
        // Read the cache as one consistent snapshot: map, time and flag come from the same check.
        UpdatesSnapshot snapshot = updatesSnapshot.get();
        Map<String, String> cached = snapshot.updates;
        Instant checkedAt = snapshot.checkedAt;
        if (!forceUpdate && answersWhileStoreUnreachable(snapshot, jahiaOnly)) {
            logger.info("Module updates of the last check whose store read failed, at {}", checkedAt);
            return keepJahiaModules(selectUpdates(cached, filters, patterns), jahiaOnly);
        }
        if (!forceUpdate && answersFromCache(snapshot, jahiaOnly)) {
            if (logger.isInfoEnabled()) {
                logger.info("Module updates is cached until {}", checkedAt.plus(UPDATES_CACHE_WINDOW));
            }
            return keepJahiaModules(selectUpdates(cached, filters, patterns), jahiaOnly);
        }

        String refusal = refusalToCheck();
        // A server that checks nothing drops the time of an earlier check, so no page reads its empty answer as a check.
        if (refusal != null) {
            logger.warn(refusal);
            updatesSnapshot.set(EMPTY_SNAPSHOT);
            return Collections.emptySet();
        }

        // A forced check reads the store index again, so it sees a version that the store published since the last read.
        // A check after a failed read tries the store again.
        if ((forceUpdate || snapshot.storeUnreachable) && !reloadStoreIndex()) {
            Map<String, String> published = checkWithoutTheStore(jahiaOnly, snapshot);
            return keepJahiaModules(selectUpdates(published, filters, patterns), jahiaOnly);
        }
        Map<String, String> published = checkUpdates(jahiaOnly);
        return keepJahiaModules(selectUpdates(published, filters, patterns), jahiaOnly);
    }

    /**
     * A check of the Jahia modules alone does not answer a call that also asks for the plain bundles.
     */
    private boolean answersFromCache(UpdatesSnapshot snapshot, boolean jahiaOnly) {
        return !snapshot.storeUnreachable && snapshot.updates != null && (jahiaOnly || snapshot.withMaven)
                && isYoungerThan(snapshot.checkedAt, UPDATES_CACHE_WINDOW);
    }

    private boolean answersWhileStoreUnreachable(UpdatesSnapshot snapshot, boolean jahiaOnly) {
        if (!snapshot.storeUnreachable || snapshot.updates == null) {
            return false;
        }
        return snapshot.storeUnreachableTooLong
                || ((jahiaOnly || snapshot.withMaven) && isYoungerThan(snapshot.checkedAt, UNREACHABLE_STORE_MAX_AGE));
    }

    private boolean isYoungerThan(Instant time, Duration age) {
        return time != null && Instant.now(clock).minus(age).isBefore(time);
    }

    /**
     * After a failed read of the store, checks the modules with the kept index and keeps the time of the previous
     * check, or shows no update when that check is too old.
     */
    private Map<String, String> checkWithoutTheStore(boolean jahiaOnly, UpdatesSnapshot previous) {
        return dropWhenTooOld(previous) ? Collections.emptyMap() : checkUpdates(jahiaOnly, previous);
    }

    /**
     * @return true when the previous check is too old to show while the store does not answer, after publishing the
     * empty result that says so
     */
    private boolean dropWhenTooOld(UpdatesSnapshot previous) {
        // No earlier time: a read that worked or a change of the modules emptied the cache, so the store just went down
        if (!previous.storeUnreachableTooLong
                && (previous.checkedAt == null || isYoungerThan(previous.checkedAt, UNREACHABLE_STORE_MAX_AGE))) {
            return false;
        }
        logger.warn("The store has been unreachable for more than {}: no update is shown until it answers again",
                UNREACHABLE_STORE_MAX_AGE);
        updatesSnapshot.set(new UpdatesSnapshot(Collections.emptyMap(), previous.checkedAt, false, true, true));
        return true;
    }

    /**
     * @return why this server checks no update, or null when it checks them
     */
    String refusalToCheck() {
        SettingsBean settingsBean = SettingsBean.getInstance();
        if (settingsBean.isMaintenanceMode() || settingsBean.isReadOnlyMode() || settingsBean.isFullReadOnlyMode()) {
            return SERVICE_IS_NOT_AVAILABLE_IN_READ_ONLY_MODE;
        }
        if (!settingsBean.isProcessingServer()) {
            return "ModuleManagementCommunityService is available only on processing servers";
        }
        return null;
    }

    private Set<String> selectUpdates(Map<String, String> source, List<String> filters, List<Pattern> patterns) {
        Set<String> filteredUpdates = getFilteredUpdates(source, filters, patterns);
        return filteredUpdates != null ? filteredUpdates : new HashSet<>(source.keySet());
    }

    /**
     * With {@code jahiaOnly}, removes the plain bundles, which a check with {@code jahiaOnly} false keeps in the cache.
     */
    private Set<String> keepJahiaModules(Set<String> updates, boolean jahiaOnly) {
        if (jahiaOnly) {
            updates.removeIf(update -> !isJahiaModuleUpdate(update));
        }
        return updates;
    }

    /**
     * @param update an update key, {@code symbolicName/currentVersion : latestVersion}
     */
    boolean isJahiaModuleUpdate(String update) {
        String bundleKey = StringUtils.substringBeforeLast(update, " : ");
        Bundle bundle = BundleUtils.getBundle(
                StringUtils.substringBeforeLast(bundleKey, "/"),
                StringUtils.substringAfterLast(bundleKey, "/"));
        return bundle != null && BundleUtils.isJahiaModuleBundle(bundle);
    }

    /**
     * Checks the installed modules against the store index, and against Maven unless {@code jahiaOnly}, then
     * publishes the result with the time of the check. With an empty store index, the Jahia modules were not
     * checked, even when Maven was: the result keeps no time, so the cache answers no call and the next call checks
     * again, and {@link #updateModules} still reads the updates that Maven found.
     */
    Map<String, String> checkUpdates(boolean jahiaOnly) {
        return checkUpdates(jahiaOnly, null);
    }

    /**
     * @param previous the snapshot before a forced check whose store read failed, whose time the check keeps, or the
     *                 current time when it has none; null for a check with the index of the last read
     */
    private Map<String, String> checkUpdates(boolean jahiaOnly, UpdatesSnapshot previous) {
        // Build into a local map and publish atomically once fully populated (thread-safe).
        Map<String, String> updates = new HashMap<>();

        // ── Fast path: JSON store index for Jahia modules ────────────────────────
        boolean checked = checkJahiaModulesAgainstStoreIndex(updates);

        // ── Slow path: Maven for plain OSGi bundles (only when caller asks) ───────
        boolean withMaven = !jahiaOnly && checkMaven(updates);

        Map<String, String> published = Collections.unmodifiableMap(updates);
        // Publish map + timestamp together so readers never see a fresh map with a stale time.
        Instant checkedAt = previous != null && previous.checkedAt != null ? previous.checkedAt : Instant.now(clock);
        updatesSnapshot.set(new UpdatesSnapshot(published, checked ? checkedAt : null, withMaven, previous != null));
        return published;
    }

    /**
     * Checks the plain OSGi bundles against Maven.
     *
     * @return true when the bundles were compared, false when Maven or the module manager was missing
     */
    boolean checkMaven(Map<String, String> updates) {
        MavenResolver resolver = BundleUtils.getOsgiService(MavenResolver.class, null);
        if (resolver == null) {
            logger.warn("Maven resolver not available — non-Jahia bundle updates cannot be checked");
            return false;
        }
        ModuleManager moduleManager = BundleUtils.getOsgiService(ModuleManager.class, null);
        if (moduleManager == null) {
            logger.warn("Module manager not available — non-Jahia bundle updates cannot be checked");
            return false;
        }
        moduleManager.getAllLocalInfos().forEach((key, bundleInfo) -> {
            if (bundleInfo.getOsgiState() == BundleState.ACTIVE) {
                String bKey = getBundleKey(key);
                Bundle bundle = BundleUtils.getBundle(
                        StringUtils.substringBeforeLast(bKey, "/"),
                        StringUtils.substringAfterLast(bKey, "/"));
                // Only check non-Jahia bundles here; Jahia modules are handled above
                if (bundle != null && !BundleUtils.isJahiaModuleBundle(bundle)) {
                    checkBundleUpdates(key, bundleInfo, resolver, updates);
                }
            }
        });
        return true;
    }

    // ── Store index management ─────────────────────────────────────────────────────

    /**
     * Scan all ACTIVE Jahia module bundles and compare their version against the store index.
     * Populates the {@code updates} map for entries where a newer non-SNAPSHOT version exists.
     *
     * @return false when the store index is empty, as while it loads after the activation: nothing was checked
     */
    private boolean checkJahiaModulesAgainstStoreIndex(Map<String, String> updates) {
        if (storeModuleIndex.get().isEmpty()) {
            logger.warn("Store module index is empty — Jahia module update detection skipped. " +
                    "Call refreshStoreIndex() to populate the index.");
            return false;
        }
        VersionScheme vs = new GenericVersionScheme();
        int found = 0;
        for (Bundle bundle : bundleContext.getBundles()) {
            if (bundle.getState() != Bundle.ACTIVE || !BundleUtils.isJahiaModuleBundle(bundle)) {
                continue;
            }
            String symbolicName = bundle.getSymbolicName();
            if (isExcluded(excludeModules, symbolicName + "/" + bundle.getVersion())) {
                logger.debug("Skipping excluded module: {}", symbolicName);
                continue;
            }
            if (lookupBundle(bundle, symbolicName, vs, updates)) {
                found++;
            }
        }
        logger.info("Store index check complete: {} update(s) found across Jahia modules", found);
        return true;
    }

    private boolean lookupBundle(Bundle bundle, String symbolicName, VersionScheme vs, Map<String, String> updates) {
        StoreModuleEntry entry = storeEntry(bundle);
        if (entry == null) {
            logger.debug("Module {} not found in store index", symbolicName);
            return false;
        }
        try {
            Version installed = vs.parseVersion(bundle.getVersion().toString());
            String latestVersionStr = findLatestCompatibleStoreVersion(entry, symbolicName, vs);
            if (latestVersionStr == null) {
                return false;
            }
            Version latestStore = vs.parseVersion(latestVersionStr);
            if (latestStore.compareTo(highestInstalledVersion(symbolicName, installed, vs)) <= 0) {
                return false;
            }
            String key = symbolicName + "/" + bundle.getVersion() + " : " + latestVersionStr;
            updates.put(key, entry.downloadUrls.get(latestVersionStr));
            logger.debug("Store update found: {} {} → {}", symbolicName, bundle.getVersion(), latestVersionStr);
            return true;
        } catch (InvalidVersionSpecificationException e) {
            logger.debug("Cannot parse installed version for {}: {}", symbolicName, e.getMessage());
            return false;
        }
    }

    /**
     * Returns the highest version of {@code symbolicName} among the installed bundles, whatever their state, and
     * {@code active}: no update is proposed below a version installed next to the active one.
     */
    private Version highestInstalledVersion(String symbolicName, Version active, VersionScheme vs) {
        Version highest = active;
        for (Bundle other : bundleContext.getBundles()) {
            if (other.getState() == Bundle.UNINSTALLED || !symbolicName.equals(other.getSymbolicName())) {
                continue;
            }
            try {
                Version version = vs.parseVersion(other.getVersion().toString());
                if (version.compareTo(highest) > 0) {
                    highest = version;
                }
            } catch (InvalidVersionSpecificationException e) {
                if (logger.isDebugEnabled()) {
                    logger.debug("Cannot parse installed version {} of {}", other.getVersion(), symbolicName);
                }
            }
        }
        return highest;
    }

    /**
     * Returns the highest non-SNAPSHOT, Jahia-compatible version string from {@code entry}, or
     * {@code null} when none qualifies. Extracted from {@link #lookupBundle} to keep that method's
     * cognitive complexity within bounds (Sonar S3776).
     */
    private String findLatestCompatibleStoreVersion(StoreModuleEntry entry, String symbolicName, VersionScheme vs) {
        Version latestStore = null;
        String latestVersionStr = null;
        for (String vStr : entry.versions) {
            if (vStr.contains(SNAPSHOT) || !isCompatibleWithJahia(entry.requiredVersions.get(vStr))) {
                continue;
            }
            try {
                Version v = vs.parseVersion(vStr);
                if (latestStore == null || v.compareTo(latestStore) > 0) {
                    latestStore = v;
                    latestVersionStr = vStr;
                }
            } catch (InvalidVersionSpecificationException ignore) {
                logger.debug("Unparseable store version {} for {}", vStr, symbolicName);
            }
        }
        return latestVersionStr;
    }

    /**
     * Vet the configured store module index URL before it is ever used (JAHIA-SEC-271).
     *
     * <p>The value comes from an OSGi configuration file, and a write to that file makes Felix SCR
     * reactivate this component — which schedules a refresh on its own. A rejected value therefore
     * falls back to the shipped default rather than being carried forward, so the forged request is
     * never issued at all.</p>
     *
     * <p>Only the resolver-free checks run here; see
     * {@link StoreIndexUrlValidator#validateSyntax(String)} for why.</p>
     */
    private String resolveStoreModuleListUrl(String configuredUrl) {
        String candidate = StringUtils.defaultIfBlank(configuredUrl, STORE_MODULE_LIST_URL).trim();
        try {
            // Syntax only: the address checks need DNS, and this runs on the SCR activation thread,
            // where a hanging resolver would stall the whole component. They run instead on the
            // asynchronous refresh path, immediately before the socket is opened.
            StoreIndexUrlValidator.validateSyntax(candidate);
            return candidate;
        } catch (StoreIndexUrlRejectedException e) {
            if (e.isPolicyViolation()) {
                logger.error("{} Falling back to the default store module index URL {}",
                        e.getMessage(), STORE_MODULE_LIST_URL);
            } else {
                logger.warn("{} Falling back to the default store module index URL {}",
                        e.getMessage(), STORE_MODULE_LIST_URL);
            }
            return STORE_MODULE_LIST_URL;
        }
    }

    @Override
    public boolean refreshStoreIndex() {
        if (reloadStoreIndex()) {
            return true;
        }
        // The result of the last check now comes from a store that did not answer, and ages as such
        UpdatesSnapshot snapshot = updatesSnapshot.get();
        if (snapshot.updates != null && !dropWhenTooOld(snapshot)) {
            updatesSnapshot.set(new UpdatesSnapshot(snapshot.updates, snapshot.checkedAt, snapshot.withMaven, true));
        }
        return false;
    }

    /**
     * Reads the store index from the store. When the store does not answer, keeps the current index, and loads the
     * bundled copy only when no index was read yet.
     *
     * @return true when the store answered
     */
    boolean reloadStoreIndex() {
        logger.info("Refreshing store module index from {}", storeModuleListUrl);
        try {
            String json = fetchStoreIndexJson();
            Map<String, StoreModuleEntry> newIndex = buildStoreIndex(json);
            storeModuleIndex.set(Collections.unmodifiableMap(newIndex));
            updatesSnapshot.set(EMPTY_SNAPSHOT); // invalidate update cache
            logger.info("Store module index refreshed from URL: {} modules indexed", newIndex.size());
            return true;
        } catch (StoreIndexUrlRejectedException e) {
            String fallback = keepOrLoadBundledStoreIndex();
            String message = e.getMessage();
            if (e.isPolicyViolation()) {
                logger.error("{} {}", message, fallback);
            } else {
                logger.warn("{} {}", message, fallback);
            }
        } catch (Exception e) {
            String fallback = keepOrLoadBundledStoreIndex();
            String message = e.getMessage();
            logger.warn("Failed to fetch store module index from URL ({}): {} {}", storeModuleListUrl, message, fallback);
        }
        return false;
    }

    String fetchStoreIndexJson() throws IOException {
        return StoreIndexHttpFetcher.fetchJson(storeModuleListUrl);
    }

    /**
     * @return what the store index now holds, for the log line of the failed read
     */
    private String keepOrLoadBundledStoreIndex() {
        if (!storeModuleIndex.get().isEmpty()) {
            return "Keeping the store module index of the last read.";
        }
        loadBundledStoreIndex();
        return "Using the bundled store module index instead.";
    }

    /**
     * Load the bundled (classpath) copy of the store module list as an offline fallback.
     */
    void loadBundledStoreIndex() {
        URL resource = getClass().getClassLoader().getResource("modules-repository.moduleList.json");
        if (resource == null) {
            logger.warn("Bundled store module list not found in classpath — update index will remain empty");
            return;
        }
        try (InputStream in = resource.openStream()) {
            String json = new String(StoreIndexHttpFetcher.readBounded(in, MAX_STORE_INDEX_BYTES), StandardCharsets.UTF_8);
            Map<String, StoreModuleEntry> newIndex = buildStoreIndex(json);
            storeModuleIndex.set(Collections.unmodifiableMap(newIndex));
            updatesSnapshot.set(EMPTY_SNAPSHOT);
            logger.info("Store module index loaded from bundled classpath resource: {} modules indexed",
                    newIndex.size());
        } catch (Exception e) {
            logger.error("Failed to load bundled store module list", e);
        }
    }

    private static String storeKey(String groupId, String name) {
        return groupId + ":" + name;
    }

    /**
     * Returns the catalogue entry of an installed bundle, or {@code null}: the one of its own {@code Jahia-GroupId}, so
     * a module of another group that has its name is never an update of it.
     */
    private StoreModuleEntry storeEntry(Bundle bundle) {
        String groupId = bundle.getHeaders().get(JAHIA_GROUP_ID);
        return groupId == null ? null : storeModuleIndex.get().get(storeKey(groupId, bundle.getSymbolicName()));
    }

    /**
     * Returns the catalogue entry of {@code symbolicName}, or {@code null}. While a bundle of that name is installed,
     * it is the entry of an installed bundle.
     */
    private StoreModuleEntry storeEntry(String symbolicName) {
        List<Bundle> installed = Arrays.stream(bundleContext.getBundles())
                .filter(b -> b.getState() != Bundle.UNINSTALLED && symbolicName.equals(b.getSymbolicName()))
                .collect(Collectors.toList());
        if (installed.isEmpty()) {
            return storeEntriesByName().get(symbolicName);
        }
        return installed.stream().map(this::storeEntry).filter(Objects::nonNull).findFirst().orElse(null);
    }

    /**
     * The catalogue entries by symbolic name. A name that several groups list has the last entry of a Jahia group, and
     * no entry when none of them is a Jahia group.
     */
    private Map<String, StoreModuleEntry> storeEntriesByName() {
        Map<String, StoreModuleEntry> byName = new HashMap<>();
        storeModuleIndex.get().values().stream().collect(Collectors.groupingBy(e -> e.name)).forEach((name, entries) ->
                entries.stream()
                        .filter(e -> entries.size() == 1 || isJahiaGroup(e.groupId))
                        .reduce((first, last) -> last)
                        .ifPresent(e -> byName.put(name, e)));
        return byName;
    }

    private static boolean isJahiaGroup(String groupId) {
        return (groupId + ".").startsWith("org.jahia.");
    }

    /**
     * Parse the store module-list JSON into a map keyed by group id and OSGi symbolic name, in the order of the JSON.
     * Each version entry's {@code requiredVersion} (e.g. {@code "version-8.1.6.0"})
     * is stored after stripping the {@code "version-"} prefix so it can be compared
     * directly against {@link #jahiaVersion}.
     */
    Map<String, StoreModuleEntry> buildStoreIndex(String json) throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode root = mapper.readTree(json);
        Map<String, StoreModuleEntry> index = new LinkedHashMap<>();
        List<String> notOffered = new ArrayList<>();
        Iterable<JsonNode> repositories = root.isArray() ? root : Collections.singletonList(root);
        for (JsonNode repo : repositories) {
            JsonNode modulesNode = repo.get("modules");
            if (modulesNode == null || !modulesNode.isArray()) {
                continue;
            }
            parseModules(modulesNode, index, notOffered);
        }
        if (!notOffered.isEmpty() && logger.isWarnEnabled()) {
            logger.warn("Store catalogue: {} module(s) or version(s) not offered, their name, version or download URL breaks "
                    + "the rules of the README section Store download URLs (JVM property {}): {}",
                    notOffered.size(), StoreDownloadUrlPolicy.ALLOWED_HOSTS_PROPERTY, sanitizeForLog(notOffered.toString()));
        }
        return index;
    }

    private static void parseModules(JsonNode modulesNode, Map<String, StoreModuleEntry> index, List<String> notOffered) {
        for (JsonNode mod : modulesNode) {
            // Only index proper Jahia forge modules — skip content nodes of other types
            if (!"jnt:forgeModule".equals(mod.path("jcrprimarytype").asText(null))) {
                continue;
            }
            String name = mod.path("name").asText(null);
            String groupId = mod.path(GROUP_ID).asText(null);
            if (!StoreDownloadUrlPolicy.isCoordinate(name)) {
                notOffered.add(String.valueOf(name));
                continue;
            }
            JsonNode versionsNode = mod.path("versions");
            if (!versionsNode.isArray() || versionsNode.isEmpty()) {
                continue;
            }
            List<String> versions = new ArrayList<>();
            Map<String, String> downloadUrls = new LinkedHashMap<>();
            Map<String, String> requiredVersions = new LinkedHashMap<>();
            parseVersionsNode(groupId, name, versionsNode, versions, downloadUrls, requiredVersions, notOffered);
            if (!versions.isEmpty()) {
                index.put(storeKey(groupId, name), new StoreModuleEntry(mod, versions, downloadUrls, requiredVersions));
            }
        }
    }

    private static void parseVersionsNode(String groupId, String name, JsonNode versionsNode, List<String> versions,
                                          Map<String, String> downloadUrls, Map<String, String> requiredVersions, List<String> notOffered) {
        for (JsonNode vEntry : versionsNode) {
            String version = vEntry.path(VERSION).asText(null);
            String downloadUrl = StoreDownloadUrlPolicy.normalize(vEntry.path("downloadUrl").asText(null));
            String requiredVersion = vEntry.path("requiredVersion").asText(null);
            if (!StoreDownloadUrlPolicy.isCoordinate(version)
                    || !StoreDownloadUrlPolicy.isAllowed(downloadUrl, groupId, name, version)) {
                notOffered.add(name + "/" + version);
                continue;
            }
            downloadUrls.put(version, downloadUrl);
            versions.add(version);
            if (requiredVersion != null && requiredVersion.startsWith("version-")) {
                requiredVersions.put(version,
                        StringUtils.substringAfter(requiredVersion, "version-"));
            }
        }
    }

    private void checkBundleUpdates(String bundleKey, BundleService.BundleInformation bundleInfo, MavenResolver resolver, Map<String, String> updates) {
        if (bundleInfo.getOsgiState() == BundleState.ACTIVE) {
            String key = getBundleKey(bundleKey);
            if (isExcluded(excludeModules, key)) {
                logger.debug("Skipping excluded module: {}", key);
                return;
            }
            logger.debug("Checking for updates for {}", key);
            Bundle bundle = BundleUtils.getBundle(StringUtils.substringBeforeLast(key, "/"), StringUtils.substringAfterLast(key, "/"));
            logger.debug("Bundle: {}", bundle);
            if (bundle != null) {
                String location = bundle.getLocation();
                VersionScheme versionScheme = new GenericVersionScheme();
                Version bundleVersion;
                try {
                    bundleVersion = versionScheme.parseVersion(bundle.getVersion().toString());
                } catch (InvalidVersionSpecificationException e) {
                    throw new JahiaRuntimeException(e);
                }
                resolveAvailableVersions(resolver, location, bundle, bundleVersion, key, updates);
            }
        }
    }

    private void resolveAvailableVersions(MavenResolver resolver, String location, Bundle bundle, Version bundleVersion, String key, Map<String, String> updates) {
        Artifact artifact = null;
        List<Version> versions = null;
        if (location.startsWith(MVN_PREFIX)) {
            String[] parts = StringUtils.substringAfter(location, MVN_PREFIX).split("/");
            logger.debug("Checking for updates for {} : {} : {}", parts[0], parts[1], parts[2]);
            artifact = new DefaultArtifact(parts[0], parts[1], "jar", getVersion(bundle.getVersion()));
        } else {
            Dictionary<String, String> headers = bundle.getHeaders();
            if (headers.get(JAHIA_GROUP_ID) != null) {
                String groupId = headers.get(JAHIA_GROUP_ID);
                artifact = new DefaultArtifact(groupId, bundle.getSymbolicName(), "jar", getVersion(bundle.getVersion()));
            }
        }
        if (artifact != null) {
            versions = getVersions(bundle, resolver, artifact);
            if (!versions.isEmpty()) {
                Version latestVersion = versions.get(versions.size() - 1);
                if (!(latestVersion.toString().contains(SNAPSHOT)) && latestVersion.compareTo(bundleVersion) > 0) {
                    updates.put(key + " : " + latestVersion, MVN_PREFIX + artifact.getGroupId() + "/" + artifact.getArtifactId() + "/" + latestVersion);
                }
            }
        }
    }

    private Set<String> getFilteredUpdates(Map<String, String> source, List<String> filters, List<Pattern> patterns) {
        if (CollectionUtils.isNotEmpty(filters)) {
            Set<String> filteredUpdates = new HashSet<>();
            source.keySet().stream().filter(key -> {
                String finalKey = StringUtils.substringBefore(key, " : ");
                return patterns.stream().anyMatch(pattern -> pattern.matcher(finalKey).matches());
            }).forEach(filteredUpdates::add);
            return filteredUpdates;
        }
        return null;
    }

    private static List<Pattern> getPatternList(List<String> filters) {
        if (CollectionUtils.isNotEmpty(filters) && filters.stream().anyMatch(filter -> filter.equals(".*") || filter.equals("^.*$"))) {
            throw new DataFetchingException("Updating all available bundles not permitted, please specify a valid filter");
        }

        List<Pattern> patterns = new ArrayList<>();
        if (CollectionUtils.isNotEmpty(filters)) {
            filters.forEach(f -> patterns.add(Pattern.compile(!f.endsWith("/.*") ? f + "/.*" : f)));
        }
        return patterns;
    }

    public void updateFeatures(boolean jahiaOnly, List<String> filters, MavenResolver resolver) throws IOException {
        VersionScheme versionScheme = new GenericVersionScheme();
        getFeatures(jahiaOnly, filters).forEach(feature -> {
            try {
                org.osgi.framework.Version featureVersion = new org.osgi.framework.Version(feature.getVersion());
                String featureURI = feature.getRepositoryUrl();
                // A feature repositoryURL could contain multiple features
                //First remove the protocol from the URI
                if (featureURI != null && featureURI.startsWith(MVN_PREFIX)) {
                    featureURI = StringUtils.substringAfter(featureURI, MVN_PREFIX);
                }
                //Now we split by "/" to get the groupId, artifactId and version, type and classifier
                String[] parts = featureURI.split("/");
                if (parts.length < 3) {
                    logger.warn("Invalid feature repository URL: {}", featureURI);
                    return;
                }
                String groupId = parts[0];
                String artifactId = parts[1];
                String featureVersionStr = parts[2];
                String type = parts.length > 3 ? parts[3] : "xml";
                String classifier = parts.length > 4 ? parts[4] : "features";
                VersionConstraint versionConstraint = versionScheme.parseVersionConstraint(getVersion(featureVersion));
                logger.info("Checking for feature {} updates for {} : {} : {}, {}, {}", feature.getName(), groupId, artifactId, featureVersionStr, type, classifier);
                File file = resolver.resolveMetadata(groupId, artifactId, "maven-metadata.xml", null);
                if (file != null && file.exists()) {
                    checkFeatureVersions(feature, file, versionScheme, versionConstraint, featureVersionStr);
                }
            } catch (InvalidVersionSpecificationException | IOException | XmlPullParserException e) {
                throw new JahiaRuntimeException(e);
            }
        });
    }

    private void checkFeatureVersions(Feature feature, File file, VersionScheme versionScheme, VersionConstraint versionConstraint, String featureVersionStr) throws IOException, XmlPullParserException {
        List<Version> versions = new ArrayList<>();
        try (InputStream in = Files.newInputStream(file.toPath())) {
            Versioning versioning = (new MetadataXpp3Reader()).read(in, false).getVersioning();
            versioning.getVersions().stream().filter(s -> {
                try {
                    Version version = versionScheme.parseVersion(s);
                    logger.debug("Checking version: {} for feature {}", version, feature.getName());
                    if (!(version.toString().contains(SNAPSHOT))) {
                        return versionConstraint.getRange().containsVersion(version) && version.compareTo(versionScheme.parseVersion(featureVersionStr)) > 0;
                    } else {
                        logger.debug("Skipping SNAPSHOT version: {}", version);
                        return false;
                    }
                } catch (InvalidVersionSpecificationException e) {
                    throw new DataFetchingException(e);
                }
            }).forEach(version -> {
                try {
                    versions.add(versionScheme.parseVersion(version));
                } catch (InvalidVersionSpecificationException e) {
                    throw new JahiaRuntimeException(e);
                }
            });
            logger.info("Found {} versions", versions.size());
            if (logger.isInfoEnabled()) {
                versions.forEach(version ->
                        logger.info("Version : {}", version)
                );
            }
        }
    }

    @Override
    public List<Feature> getFeatures(boolean jahiaOnly, List<String> filters) throws IOException {
        try {
            Feature[] features = featuresService.listInstalledFeatures();
            return Arrays.asList(features);
        } catch (Exception e) {
            throw new DataFetchingException("Error retrieving installed features", e);
        }
    }

    @Override
    public Set<String> getInstalledModules() throws IOException {
        SortedSet<String> installedModules = new TreeSet<>();
        for (Bundle bundle : FrameworkService.getBundleContext().getBundles()) {
            String symbolicName = bundle.getSymbolicName();
            installedModules.add(symbolicName + "/" + bundle.getVersion().toString() + ":" + bundle.getState());
        }
        return installedModules;
    }

    @Override
    public Instant getLastUpdateTime() {
        return updatesSnapshot.get().checkedAt;
    }

    @Override
    public boolean isStoreUnreachable() {
        return updatesSnapshot.get().storeUnreachable;
    }

    @Override
    public boolean isStoreUnreachableTooLong() {
        return updatesSnapshot.get().storeUnreachableTooLong;
    }

    @Override
    public Bundle getBundleById(long bundleId) {
        return bundleContext.getBundle(bundleId);
    }

    @Override
    public Map<String, Boolean> getSitesDeployment(Bundle bundle) throws RepositoryException {
        return jcrTemplate.doExecuteWithSystemSessionAsUser(jahiaUserManagerService.lookupRootUser().getJahiaUser(), Constants.EDIT_WORKSPACE, Locale.getDefault(), session -> {
            try {
                String query = "select * from [jnt:virtualsite] as sites WHERE ISDESCENDANTNODE(sites, '/sites')";
                QueryResultWrapper resultWrapper = session.getWorkspace().getQueryManager().createQuery(query, Query.JCR_SQL2).execute();
                JCRNodeIteratorWrapper nodes = resultWrapper.getNodes();
                if (nodes.hasNext()) {
                    Map<String, Boolean> sites = new HashMap<>();
                    nodes.forEachRemaining(node -> {
                        JahiaSite site = (JCRSiteNode) node;
                        if (site != null) {
                            sites.put(site.getSiteKey(), site.getInstalledModules().contains(bundle.getSymbolicName()));
                        }
                    });
                    return sites;
                }
            } catch (Exception e) {
                logger.error("Error retrieving sites deployment for bundle {}", bundle.getSymbolicName(), e);
            }
            return Map.of();
        });
    }

    /**
     * Validates every site key against {@link #SITE_KEY_PATTERN} so it is safe to interpolate into a
     * YAML provisioning script / karaf command (defends against YAML and command injection — M4).
     *
     * @throws DataFetchingException if any key contains characters outside {@code [a-zA-Z0-9_-]}
     */
    private static void validateSiteKeys(Set<String> sites) {
        for (String site : sites) {
            if (site == null || !SITE_KEY_PATTERN.matcher(site).matches()) {
                throw new DataFetchingException("Invalid site key: only letters, digits, '_' and '-' are allowed");
            }
        }
    }

    public boolean enableModuleOnSites(Bundle bundle, Set<String> sites) {
        if (bundle == null || sites == null || sites.isEmpty()) {
            logger.warn("Bundle or sites are null or empty, cannot enable module on sites");
            return false;
        }
        validateSiteKeys(sites);
        // Generate a provisioning script to enable the module on the specified sites
        //# Enable jExperience on digitall,luxe
        //- enable: "jexperience"
        //  site: ["digitall", "luxe"]
        //- karafCommand: "log:log 'jExperience enabled on digitall and luxe'"
        String joinedSites = String.join(", ", sites);
        String yamlScript = "- enable: \"" + bundle.getSymbolicName() + "\"\n" +
                "  site: [" +
                sites.stream().map(site -> "\"" + site + "\"").collect(Collectors.joining(", ")) +
                "]\n" +
                "- karafCommand: \"log:log '" + bundle.getSymbolicName() + " enabled on " + joinedSites + "'\"\n";
        try {
            provisioningManager.executeScript(yamlScript, YAML_FORMAT);
            logger.info("Module {} enabled on sites {}", bundle.getSymbolicName(), joinedSites);
            return true;
        } catch (Exception e) {
            logger.error("Error enabling module {} on sites {}", bundle.getSymbolicName(), joinedSites, e);
            return false;
        }
    }

    public boolean disableModuleOnSites(Bundle bundle, Set<String> sites) {
        if (bundle == null || sites == null || sites.isEmpty()) {
            logger.warn("Bundle or sites are null or empty, cannot disable module on sites");
            return false;
        }
        validateSiteKeys(sites);
        String joinedSites = String.join(", ", sites);
        // Call jahia site service to uninstall the module from the specified sites.
        // Track success explicitly so an inner RepositoryException is NOT reported as success.
        final boolean[] success = {false};
        try {
            jcrTemplate.doExecuteWithSystemSessionAsUser(jahiaUserManagerService.lookupRootUser().getJahiaUser(), Constants.EDIT_WORKSPACE, Locale.getDefault(), session -> {
                for (String siteKey : sites) {
                    JahiaSite site = jahiaSitesService.getSiteByKey(siteKey, session);
                    if (site != null) {
                        JahiaTemplatesPackage templatePackage = jahiaTemplateManagerService.getTemplatePackageById(bundle.getSymbolicName());
                        if (templatePackage != null) {
                            jahiaTemplateManagerService.uninstallModule(templatePackage, site.getJCRLocalPath(), session);
                            logger.info("Module {} disabled on site {}", bundle.getSymbolicName(), siteKey);
                        } else {
                            logger.warn("Module {} not found for site {}", bundle.getSymbolicName(), siteKey);
                        }
                    } else {
                        logger.warn("Site {} not found", siteKey);
                    }
                }
                session.save();
                success[0] = true;
                return null;
            });
        } catch (RepositoryException e) {
            logger.error("Error disabling module {} on sites {}", bundle.getSymbolicName(), joinedSites, e);
            return false;
        }
        if (success[0]) {
            logger.info("Module {} disabled on sites {}", bundle.getSymbolicName(), joinedSites);
        }
        return success[0];
    }

    @Override
    public boolean importModule(Bundle bundle, boolean force) {
        if (bundle == null) {
            logger.warn("Bundle is null, cannot reimport");
            return false;
        }
        JahiaTemplatesPackage templatePackage = jahiaTemplateManagerService.getTemplatePackageById(bundle.getSymbolicName());
        if (templatePackage == null) {
            logger.warn("Template package not found for bundle {}", bundle.getBundleId());
            return false;
        }
        if (!force && checkImported(templatePackage)) {
            logger.info("Module {} is already imported, skipping reimport", templatePackage.getId());
            return true;
        }
        scanForImportFiles(bundle, templatePackage);

        if (SettingsBean.getInstance().isProcessingServer()) {
            try {
                logger.info("--- Deploying content for DX OSGi bundle {} v{} --", templatePackage.getId(), templatePackage.getVersion());
                JahiaUser user = JCRSessionFactory.getInstance().getCurrentUser() != null ? JCRSessionFactory.getInstance().getCurrentUser() : jahiaUserManagerService.lookupRootUser().getJahiaUser();

                JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(user, null, null, session -> {
                    jahiaTemplateManagerService.getTemplatePackageDeployer().initializeModuleContent(templatePackage, session);
                    return null;
                });
                logger.info("--- Done deploying content for DX OSGi bundle {} v{} --", templatePackage.getId(), templatePackage.getVersion());
                return true;
            } catch (RepositoryException e) {
                logger.error("Error while initializing module content for module {}", templatePackage, e);
            }
        }
        return false;
    }

    @Override
    public List<Map<String, Object>> getBundleVersionsFromJcr(Bundle bundle) throws RepositoryException {
        String groupId = bundle.getHeaders().get(JAHIA_GROUP_ID);
        if (groupId == null) {
            logger.debug("No Jahia-GroupId header for bundle {}, skipping JCR version lookup", bundle.getSymbolicName());
            return Collections.emptyList();
        }
        String groupPath = groupId.replace('.', '/');
        String jcrBundlePath = JCR_BUNDLES_BASE_PATH + JCR_PATH_SEPARATOR + groupPath
                + JCR_PATH_SEPARATOR + bundle.getSymbolicName();

        return jcrTemplate.doExecuteWithSystemSessionAsUser(
                jahiaUserManagerService.lookupRootUser().getJahiaUser(),
                Constants.EDIT_WORKSPACE, null,
                session -> {
                    if (!session.itemExists(jcrBundlePath)) {
                        return Collections.emptyList();
                    }
                    javax.jcr.Node bundleFolder = session.getNode(jcrBundlePath);
                    javax.jcr.NodeIterator versionFolders = bundleFolder.getNodes();
                    List<Map<String, Object>> versions = new ArrayList<>();
                    while (versionFolders.hasNext()) {
                        javax.jcr.Node versionFolder = versionFolders.nextNode();
                        if (versionFolder.isNodeType("jnt:moduleManagementBundleFolder")) {
                            parseJARNodes(bundle, versionFolder, versions);
                        }
                    }
                    versions.sort((a, b) -> {
                        String vA = (String) a.get(VERSION);
                        String vB = (String) b.get(VERSION);
                        try {
                            VersionScheme vs = new GenericVersionScheme();
                            return vs.parseVersion(vB).compareTo(vs.parseVersion(vA));
                        } catch (Exception e) {
                            return vB.compareTo(vA);
                        }
                    });

                    // Collect all OSGi-installed versions of this bundle (any state)
                    Set<String> installedVersions = Arrays.stream(bundleContext.getBundles())
                            .filter(b -> bundle.getSymbolicName().equals(b.getSymbolicName()))
                            .map(b -> b.getVersion().toString())
                            .collect(Collectors.toSet());

                    // Remove versions that are already present in OSGi
                    versions.removeIf(v -> installedVersions.contains(v.get(VERSION)));

                    return versions;
                });
    }

    private void parseJARNodes(Bundle bundle, Node versionFolder, List<Map<String, Object>> versions) throws RepositoryException {
        javax.jcr.NodeIterator jarNodes = versionFolder.getNodes();
        while (jarNodes.hasNext()) {
            Node jarNode = jarNodes.nextNode();
            if (jarNode.isNodeType(NT_MODULE_MANAGEMENT_BUNDLE)) {
                Map<String, Object> info = new HashMap<>();
                info.put(VERSION, versionFolder.getName());
                info.put("jcrPath", jarNode.getPath());
                info.put("fileName", jarNode.getName());
                getJARBinaryInfo(bundle, versionFolder, jarNode, info);
                versions.add(info);
            }
        }
    }

    private void getJARBinaryInfo(Bundle bundle, Node versionFolder, Node jarNode, Map<String, Object> info) throws RepositoryException {
        try {
            if (jarNode.hasNode(JCR_CONTENT)) {
                Node content = jarNode.getNode(JCR_CONTENT);
                if (content.hasProperty(JCR_DATA)) {
                    javax.jcr.Binary bin = content.getProperty(JCR_DATA).getBinary();
                    info.put("size", bin.getSize());
                    bin.dispose();
                }
                if (content.hasProperty("jcr:lastModified")) {
                    info.put("lastModified", content.getProperty("jcr:lastModified").getDate().toInstant().toString());
                }
            }
        } catch (Exception e) {
            logger.warn("Error reading metadata for {} version {}", bundle.getSymbolicName(), versionFolder.getName(), e);
        }
    }

    @Override
    public String installBundleVersionFromJcr(String jcrPath) throws IOException {
        // SECURITY: the jcrPath is client-supplied. Only allow paths under the managed bundle
        // store so an attacker cannot install an arbitrary JCR binary as an OSGi bundle.
        if (!isStoredBundlePath(jcrPath)) {
            throw new IOException("Invalid JCR bundle path: must be located under " + JCR_BUNDLES_BASE_PATH);
        }
        // Derive symbolicName and targetVersion from the JCR path structure:
        // /module-management/bundles/{group/path}/{symbolicName}/{version}/{file.jar}
        // The shortest valid path (single-segment group) splits into 7 elements:
        // ["", "module-management", "bundles", "{group}", "{symbolicName}", "{version}", "{file.jar}"].
        // symbolicName is read at parts[length-3] and version at parts[length-2], so anything
        // shorter cannot yield valid coordinates and must be rejected.
        String[] parts = jcrPath.split("/");
        if (parts.length < MIN_JCR_BUNDLE_PATH_PARTS) {
            throw new IOException("Cannot derive bundle coordinates from JCR path: " + sanitizeForLog(jcrPath));
        }
        final String symbolicName = parts[parts.length - 3];
        final String targetVersion = parts[parts.length - 2];

        // Snapshot all currently installed versions of this symbolic name BEFORE installing
        // so we know exactly which ones to remove afterward
        List<Bundle> existingVersions = Arrays.stream(bundleContext.getBundles())
                .filter(b -> symbolicName.equals(b.getSymbolicName()))
                .collect(Collectors.toList());
        if (logger.isInfoEnabled()) {
            logger.info("Found {} existing OSGi bundle(s) for {} before restore: {}",
                    existingVersions.size(), symbolicName,
                    existingVersions.stream().map(b -> b.getVersion().toString()).collect(Collectors.joining(", ")));
        }
        SettingsBean settingsBean = SettingsBean.getInstance();
        // Create the temp file first, outside the JCR session, so it survives past the session close
        File tempFile = File.createTempFile("bundle-rollback-", ".jar", new File(settingsBean.getTmpContentDiskPath()));
        final String[] fileNameHolder = {null};

        copyJARToTmpFile(jcrPath, fileNameHolder, tempFile);

        String fileName = fileNameHolder[0];
        // SECURITY: verify the binary pulled from JCR really is an OSGi bundle before installing it.
        validateOsgiBundle(tempFile, fileName);
        String safeFileName = sanitizeForLog(fileName);
        try {
            SnapshotBundleInstaller.Result installResult = newLocalBundleInstaller().installStoredVersion(tempFile);
            if (logger.isInfoEnabled()) {
                logger.info("Bundle {} from JCR path {}: {} installed, {} already installed",
                        safeFileName, sanitizeForLog(jcrPath), installResult.getDeployed(), installResult.getSkipped());
            }
        } finally {
            FileUtils.deleteQuietly(tempFile);
        }

        // Wait up to 30 s for the restored version to be visible in OSGi
        Bundle restoredBundle = null;
        long deadline = System.currentTimeMillis() + 30_000L;
        while (System.currentTimeMillis() < deadline) {
            restoredBundle = Arrays.stream(bundleContext.getBundles())
                    .filter(b -> symbolicName.equals(b.getSymbolicName())
                            && targetVersion.equals(b.getVersion().toString()))
                    .findFirst().orElse(null);
            if (restoredBundle != null) {
                break;
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        if (restoredBundle == null) {
            logger.warn("Restored bundle {} v{} did not appear in OSGi within 30 s — skipping old-version cleanup",
                    symbolicName, targetVersion);
            return BUNDLE_PREFIX + fileName + " installed but could not confirm in OSGi — other versions were NOT removed";
        }

        // Uninstall all previously existing versions (other than the one we just restored)
        ModuleManager moduleManager = BundleUtils.getOsgiService(ModuleManager.class, null);
        List<String> uninstalled = new ArrayList<>();
        if (moduleManager != null) {
            for (Bundle old : existingVersions) {
                if (!targetVersion.equals(old.getVersion().toString())) {
                    try {
                        moduleManager.uninstall(BundleInfo.fromBundle(old).getKey(), null);
                        uninstalled.add(old.getVersion().toString());
                        logger.info("Uninstalled old version {} of {}", old.getVersion(), symbolicName);
                    } catch (Exception e) {
                        logger.warn("Could not uninstall version {} of {}: {}", old.getVersion(), symbolicName, e.getMessage());
                    }
                }
            }
        }

        String result = BUNDLE_PREFIX + fileName + " (v" + targetVersion + ") installed successfully";
        if (!uninstalled.isEmpty()) {
            result += ". Removed old version(s): " + String.join(", ", uninstalled);
        }
        invalidateUpdatesCache();
        return result;
    }

    /**
     * Whether the path names a node under the bundle store by plain names alone: no empty, "." or ".." segment,
     * and no index or namespace syntax.
     */
    static boolean isStoredBundlePath(String jcrPath) {
        if (jcrPath == null || !jcrPath.startsWith(JCR_BUNDLES_BASE_PATH + JCR_PATH_SEPARATOR)) {
            return false;
        }
        for (String segment : jcrPath.substring(1).split(JCR_PATH_SEPARATOR, -1)) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)
                    || StringUtils.containsAny(segment, '[', ']', '{', '}')) {
                return false;
            }
        }
        return true;
    }

    private void copyJARToTmpFile(String jcrPath, String[] fileNameHolder, File tempFile) throws IOException {
        try {
            // Stream JCR binary directly to disk — never holds the full JAR in memory
            jcrTemplate.doExecuteWithSystemSessionAsUser(
                    jahiaUserManagerService.lookupRootUser().getJahiaUser(),
                    Constants.EDIT_WORKSPACE, null,
                    session -> {
                        Node jarNode = session.getNode(jcrPath);
                        if (!isStoredBundlePath(jarNode.getPath())) {
                            throw new RepositoryException("Invalid JCR bundle path: must be located under " + JCR_BUNDLES_BASE_PATH);
                        }
                        fileNameHolder[0] = jarNode.getName();
                        Node content = jarNode.getNode(JCR_CONTENT);
                        javax.jcr.Binary binary = content.getProperty(JCR_DATA).getBinary();
                        try (InputStream in = new BufferedInputStream(binary.getStream(), 64 * 1024);
                             OutputStream out = new BufferedOutputStream(new FileOutputStream(tempFile), 64 * 1024)) {
                            org.apache.commons.io.IOUtils.copy(in, out);
                        } catch (IOException e) {
                            throw new RepositoryException("Error streaming JAR binary to disk", e);
                        } finally {
                            binary.dispose();
                        }
                        return null;
                    });
        } catch (RepositoryException e) {
            FileUtils.deleteQuietly(tempFile);
            throw new IOException("Error reading bundle from JCR path: " + jcrPath, e);
        }
    }

    @Override
    public Map<String, String> getStoreStatuses() {
        Map<String, String> statuses = new TreeMap<>();
        for (Bundle bundle : bundleContext.getBundles()) {
            StoreModuleEntry entry = storeEntry(bundle);
            if (entry != null && entry.status != null) {
                statuses.put(bundle.getSymbolicName(), entry.status);
            }
        }
        return statuses;
    }

    @Override
    public List<Map<String, String>> getStoreVersionsForBundle(String symbolicName) {
        StoreModuleEntry entry = storeEntry(symbolicName);
        if (entry == null) {
            return Collections.emptyList();
        }
        VersionScheme vs = new GenericVersionScheme();
        return entry.versions.stream()
                .filter(v -> !v.contains(SNAPSHOT))
                .filter(v -> isCompatibleWithJahia(entry.requiredVersions.get(v)))
                .map(v -> {
                    Map<String, String> info = new LinkedHashMap<>();
                    info.put(VERSION, v);
                    info.put("storeUrl", entry.storeUrl != null ? entry.storeUrl : "");
                    info.put("downloadUrl", entry.downloadUrls.getOrDefault(v, ""));
                    return info;
                })
                // Sort newest-first (gracefully degrade for unparseable versions)
                .sorted((a, b) -> {
                    try {
                        return vs.parseVersion(b.get(VERSION)).compareTo(vs.parseVersion(a.get(VERSION)));
                    } catch (InvalidVersionSpecificationException e) {
                        return b.get(VERSION).compareTo(a.get(VERSION));
                    }
                })
                .collect(Collectors.toList());
    }

    @Override
    public List<Map<String, String>> getStoreModulesNotInstalled(String searchTerm) {
        if (storeModuleIndex.get().isEmpty()) {
            refreshStoreIndex();
        }

        // Collect currently installed symbolic names
        Set<String> installed = Arrays.stream(bundleContext.getBundles())
                .map(Bundle::getSymbolicName)
                .collect(Collectors.toSet());

        VersionScheme vs = new GenericVersionScheme();
        String lowerSearch = searchTerm != null ? searchTerm.toLowerCase() : "";

        return storeEntriesByName().values().stream()
                .filter(e -> !installed.contains(e.name))
                .filter(e -> lowerSearch.isEmpty() || e.name.toLowerCase().contains(lowerSearch))
                .map(e -> {
                    // Find the latest compatible non-SNAPSHOT version
                    String latestVersion = e.versions.stream()
                            .filter(v -> !v.contains(SNAPSHOT))
                            .filter(v -> isCompatibleWithJahia(e.requiredVersions.get(v)))
                            .max((a, b) -> {
                                try {
                                    return vs.parseVersion(a).compareTo(vs.parseVersion(b));
                                } catch (InvalidVersionSpecificationException ex) {
                                    return a.compareTo(b);
                                }
                            })
                            .orElse(null);

                    if (latestVersion == null) {
                        return null; // no compatible release — skip
                    }

                    Map<String, String> result = new LinkedHashMap<>();
                    result.put("symbolicName", e.name);
                    result.put("title", e.title != null ? e.title : e.name);
                    result.put("icon", e.icon != null ? e.icon : "");
                    result.put("latestVersion", latestVersion);
                    result.put("storeUrl", e.storeUrl != null ? e.storeUrl : "");
                    result.put(GROUP_ID, e.groupId != null ? e.groupId : "");
                    return result;
                })
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(m -> m.get("symbolicName")))
                .collect(Collectors.toList());
    }

    @Override
    public String installStoreModules(List<String> symbolicNames) throws IOException {
        SettingsBean settingsBean = SettingsBean.getInstance();
        if (settingsBean.isMaintenanceMode() || settingsBean.isReadOnlyMode() || settingsBean.isFullReadOnlyMode()) {
            throw new IOException(SERVICE_IS_NOT_AVAILABLE_IN_READ_ONLY_MODE);
        }
        if (!settingsBean.isProcessingServer()) {
            throw new IOException("Module installation is only available on processing servers");
        }
        if (symbolicNames == null || symbolicNames.isEmpty()) {
            throw new IOException("No modules selected for installation");
        }

        VersionScheme vs = new GenericVersionScheme();
        StringBuilder sb = new StringBuilder();
        sb.append(YAML_INSTALL_OR_UPGRADE);

        List<String> included = new ArrayList<>();
        List<String> skipped = new ArrayList<>();

        for (String name : symbolicNames) {
            StoreModuleEntry entry = storeEntry(name);
            if (entry == null) {
                skipped.add(name + " (not in store index)");
                continue;
            }

            String version = entry.versions.stream()
                    .filter(v -> !v.contains(SNAPSHOT))
                    .filter(v -> isCompatibleWithJahia(entry.requiredVersions.get(v)))
                    .max((a, b) -> {
                        try {
                            return vs.parseVersion(a).compareTo(vs.parseVersion(b));
                        } catch (InvalidVersionSpecificationException e) {
                            return a.compareTo(b);
                        }
                    })
                    .orElse(null);

            if (version == null) {
                skipped.add(name + " (no compatible version)");
                continue;
            }

            sb.append(YAML_URL_PREFIX).append(yamlQuoted(entry.downloadUrls.get(version))).append("'\n");
            included.add(name + "@" + version);
        }

        sb.append(YAML_AUTOSTART_TRUE);
        sb.append("  uninstallPreviousVersion: false\n");
        sb.append("  ignoreChecks: false\n");

        if (included.isEmpty()) {
            throw new IOException("No valid store modules found to install. Skipped: " + String.join(", ", skipped));
        }

        logger.info("Installing {} module(s) from store: {}", included.size(), included);
        provisioningManager.executeScript(sb.toString(), YAML_FORMAT);
        invalidateUpdatesCache();

        StringBuilder result = new StringBuilder("Successfully installed ")
                .append(included.size()).append(" module(s): ")
                .append(String.join(", ", included));
        if (!skipped.isEmpty()) {
            result.append(". Skipped: ").append(String.join(", ", skipped));
        }
        return result.toString();
    }

    /**
     * Returns {@code true} when the current Jahia version satisfies the given minimum required
     * version string (already stripped of the {@code "version-"} prefix, e.g. {@code "8.1.6.0"}).
     * Returns {@code true} unconditionally when {@code requiredVersion} is {@code null} or empty,
     * or when parsing fails.
     */
    private boolean isCompatibleWithJahia(String requiredVersionStr) {
        if (requiredVersionStr == null || requiredVersionStr.isEmpty()) {
            return true;
        }
        try {
            final org.osgi.framework.Version required = new org.osgi.framework.Version(requiredVersionStr);
            return required.compareTo(jahiaVersion) <= 0 && required.getMajor() == jahiaVersion.getMajor();
        } catch (IllegalArgumentException e) {
            logger.debug("Could not parse requiredVersion '{}' — including version anyway", requiredVersionStr);
            return true;
        }
    }

    @Override
    public String installBundleVersionFromStore(String symbolicName, String version) throws IOException {
        StoreModuleEntry entry = storeEntry(symbolicName);
        if (entry == null) {
            throw new DataFetchingException("Module '" + symbolicName + "' not found in store index — " +
                    "call refreshStoreIndex() to populate the catalogue");
        }
        if (!entry.versions.contains(version)) {
            throw new DataFetchingException("Version '" + version + "' of module '" + symbolicName +
                    "' not found in store index");
        }
        String url = entry.downloadUrls.get(version);

        String yamlScript = YAML_INSTALL_OR_UPGRADE +
                YAML_URL_PREFIX + yamlQuoted(url) + "'\n" +
                YAML_AUTOSTART_TRUE +
                "  uninstallPreviousVersion: true\n" +
                "  ignoreChecks: true\n" +
                "- karafCommand: \"log:log 'Bundle " + symbolicName + " " + version +
                " installed from store catalogue'\"\n";

        logger.info("Installing {} {} from store via provisioning YAML (url: {})", symbolicName, version, url);
        provisioningManager.executeScript(yamlScript, YAML_FORMAT);
        invalidateUpdatesCache();
        return BUNDLE_PREFIX + symbolicName + " " + version + " installed successfully from store catalogue";
    }

    @Override
    public DeploymentOutcome deployUploadedModule(InputStream fileStream, String fileName, boolean forceUpdate) throws IOException {
        SettingsBean settingsBean = SettingsBean.getInstance();
        if (settingsBean.isMaintenanceMode() || settingsBean.isReadOnlyMode() || settingsBean.isFullReadOnlyMode()) {
            throw new IOException(SERVICE_IS_NOT_AVAILABLE_IN_READ_ONLY_MODE);
        }
        if (!settingsBean.isProcessingServer()) {
            throw new IOException("Module deployment is only available on processing servers");
        }

        boolean isTgz = fileName.toLowerCase().endsWith(".tgz");
        String tempSuffix = isTgz ? ".tgz" : ".jar";
        File tempFile = File.createTempFile("module-upload-", tempSuffix, new File(settingsBean.getTmpContentDiskPath()));
        try {
            FileUtils.copyInputStreamToFile(fileStream, tempFile);
            if (!isTgz) {
                validateOsgiBundle(tempFile, fileName);
            }

            SnapshotBundleInstaller.Result result = newLocalBundleInstaller().installUpload(tempFile, forceUpdate);
            invalidateUpdatesCache();
            if (result.getDeployed() == 0) {
                if (logger.isInfoEnabled()) {
                    logger.info("Module {} uploaded: this version or a more recent one is already installed",
                            sanitizeForLog(fileName));
                }
                return DeploymentOutcome.skipped("Module " + fileName
                        + " is already installed in this version or a more recent one");
            }
            if (logger.isInfoEnabled()) {
                logger.info("Module {} deployed successfully via upload{}", sanitizeForLog(fileName),
                        forceUpdate ? " (force update)" : "");
            }
            return DeploymentOutcome.deployed("Module " + fileName + " deployed successfully");
        } finally {
            FileUtils.deleteQuietly(tempFile);
        }
    }

    @Override
    public String applyProvisioningYaml(InputStream yamlStream, String fileName) throws IOException {
        SettingsBean settingsBean = SettingsBean.getInstance();
        if (settingsBean.isMaintenanceMode() || settingsBean.isReadOnlyMode() || settingsBean.isFullReadOnlyMode()) {
            throw new IOException(SERVICE_IS_NOT_AVAILABLE_IN_READ_ONLY_MODE);
        }
        if (!settingsBean.isProcessingServer()) {
            throw new IOException("Provisioning is only available on processing servers");
        }

        // SECURITY: this endpoint executes an admin-supplied Jahia provisioning script verbatim.
        // That is by design — it mirrors Jahia's own provisioning tooling — and is gated behind the
        // upload permission and the authentication rules enforced in the servlet. Because the raw
        // script may contain arbitrary provisioning operations, this method must never be exposed to
        // lower-privileged callers.
        String yamlContent = new String(StoreIndexHttpFetcher.readBounded(yamlStream, MAX_UPLOAD_BYTES), StandardCharsets.UTF_8);
        if (yamlContent.isBlank()) {
            throw new IOException("Uploaded YAML file is empty");
        }

        if (logger.isInfoEnabled()) {
            logger.info("Applying provisioning YAML from uploaded file: {}", sanitizeForLog(fileName));
        }
        try {
            provisioningManager.executeScript(yamlContent, YAML_FORMAT);
        } catch (Exception e) {
            // Translate low-level parse / execution errors into a clear user message.
            // A Jahia provisioning script must be a YAML *list* of operation objects,
            // e.g.:  - installOrUpgradeBundle: ...
            //        - karafCommand: "..."
            // A YAML map (plain key: value document) is not valid and will cause a
            // Jackson MismatchedInputException inside the provisioning manager.
            String rootCause = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            throw new IOException(
                    "Invalid provisioning script '" + fileName + "': " + rootCause +
                            ". A Jahia provisioning YAML must be a list of operation objects (starting with '- ').",
                    e);
        }
        invalidateUpdatesCache();
        return "Provisioning script '" + fileName + "' executed successfully";
    }

    /**
     * Invalidate the in-memory updates cache so the next {@link #listAvailableUpdates} call
     * recomputes against the store index. Call this after any install or deploy operation.
     */
    private void invalidateUpdatesCache() {
        updatesSnapshot.set(EMPTY_SNAPSHOT);
        logger.debug("Updates cache invalidated — will recompute on next listAvailableUpdates() call");
    }

    // -------------------------------------------------------------------------
    // Export / Import
    // -------------------------------------------------------------------------

    @Override
    public String previewExportYaml(ExportOptions options) throws IOException {
        List<Bundle> bundles = collectExportBundles(options);
        // null embeddedJars = preview mode: every bundle shows as ${archiveRoot}/... or mvn: depending on embedAll
        return buildExportYamlString(bundles, null, options.isEmbedAll());
    }

    @Override
    public File exportModulesArchive(ExportOptions options) throws IOException {
        checkExportAvailability();
        List<Bundle> bundles = collectExportBundles(options);
        boolean embedAll = options.isEmbedAll();

        Map<String, File> embeddedJars = new LinkedHashMap<>();
        Map<String, String> mavenFallbacks = new LinkedHashMap<>();
        // Track temp files created from JCR so we can delete them after the ZIP is assembled
        List<File> jcrTempFiles = new ArrayList<>();

        try {
            for (Bundle bundle : bundles) {
                String entryName = "bundles/" + bundle.getSymbolicName() + "-" + bundle.getVersion() + ".jar";
                String mavenUrl = resolveMavenUrl(bundle);

                if (embedAll || mavenUrl == null) {
                    // Primary: read the JAR from the JCR module-management store
                    File jar = resolveJarFromJcr(bundle);
                    if (jar != null) {
                        jcrTempFiles.add(jar); // owned by us — delete after ZIP is built
                        embeddedJars.put(entryName, jar);
                    } else {
                        // Secondary fallback: bundle loaded directly from a file: location
                        jar = resolveJarFromDisk(bundle);
                        if (jar != null) {
                            embeddedJars.put(entryName, jar); // not owned — do not delete
                        } else if (mavenUrl != null) {
                            logger.warn("Bundle {}/{}: JAR not in JCR or disk, falling back to Maven URL",
                                    bundle.getSymbolicName(), bundle.getVersion());
                            mavenFallbacks.put(entryName, mavenUrl);
                        } else {
                            logger.warn("Skipping bundle {}/{}: JAR cannot be resolved and no Maven URL available",
                                    bundle.getSymbolicName(), bundle.getVersion());
                        }
                    }
                }
                // else: embedAll=false and mavenUrl != null → emitted as mvn: URL in YAML
            }

            String yaml = buildExportYamlString(bundles, embeddedJars, embedAll, mavenFallbacks);

            SettingsBean settingsBean = SettingsBean.getInstance();
            File zipFile = File.createTempFile("module-export-", ".zip",
                    new File(settingsBean.getTmpContentDiskPath()));

            try (ZipOutputStream zos = new ZipOutputStream(
                    new BufferedOutputStream(new FileOutputStream(zipFile), 65536))) {

                for (Map.Entry<String, File> entry : embeddedJars.entrySet()) {
                    addFileToZip(zos, entry.getValue(), entry.getKey());
                }

                byte[] yamlBytes = yaml.getBytes(StandardCharsets.UTF_8);
                zos.putNextEntry(new ZipEntry("provisioning.yaml"));
                zos.write(yamlBytes);
                zos.closeEntry();
            }

            logger.info("Module export archive created: {} bundles ({} embedded from JCR, {} Maven-referenced, {} mvn-fallback)",
                    bundles.size(), embeddedJars.size(),
                    bundles.size() - embeddedJars.size() - mavenFallbacks.size(),
                    mavenFallbacks.size());
            return zipFile;

        } finally {
            // Clean up temp files that were streamed out of JCR
            jcrTempFiles.forEach(FileUtils::deleteQuietly);
        }
    }

    @Override
    public DeploymentOutcome importModuleArchive(InputStream zipStream, String archiveName, boolean forceUpdate) throws IOException {
        checkExportAvailability();

        SettingsBean settingsBean = SettingsBean.getInstance();
        File extractDir = new File(settingsBean.getTmpContentDiskPath(),
                "module-import-" + UUID.randomUUID());
        if (!extractDir.mkdirs()) {
            throw new IOException("Cannot create temp extraction directory: " + extractDir);
        }

        try {
            int jarCount = extractModuleArchive(zipStream, extractDir);

            File yamlFile = new File(extractDir, "provisioning.yaml");
            if (!yamlFile.exists()) {
                throw new IOException("Archive '" + archiveName + "' does not contain provisioning.yaml");
            }

            String rawYaml = readImportedScript(yamlFile, MAX_UPLOAD_BYTES);
            // Replace "${archiveRoot}/" (including the slash) with the file: URI of the
            // extraction directory. File.toURI() for a directory always ends with "/",
            // so "file:/tmp/module-import-uuid/bundles/foo.jar" results.
            String extractDirUri = extractDir.toURI().toString();
            String resolvedYaml = rawYaml.replace("${archiveRoot}/", extractDirUri);

            List<Map<String, Object>> script = provisioningManager.parseScript(resolvedYaml, YAML_FORMAT);
            SnapshotScriptValidator.validate(script, extractDirUri);
            List<SnapshotBundleInstaller.BundleRequest> requests = SnapshotBundleInstaller.requests(script);
            if (forceUpdate) {
                requests.replaceAll(SnapshotBundleInstaller.BundleRequest::forced);
            }
            SnapshotBundleInstaller.Result result = new SnapshotBundleInstaller(
                    new ModuleManagerBundleOperations(getModuleManager(), bundleContext),
                    SnapshotBundleInstaller::resolveLocation)
                    .install(requests);
            invalidateUpdatesCache();
            if (logger.isInfoEnabled()) {
                logger.info("Module archive '{}' imported successfully ({} JARs extracted, {} bundle(s) deployed, {} already installed)",
                        sanitizeForLog(archiveName), jarCount, result.getDeployed(), result.getSkipped());
            }
            if (result.getDeployed() == 0) {
                return DeploymentOutcome.skipped("Archive '" + archiveName + "' deployed nothing ("
                        + result.getSkipped() + " bundle(s) already installed in this version or a more recent one)");
            }
            return DeploymentOutcome.deployed("Archive '" + archiveName + "' imported successfully (" + result.getDeployed()
                    + " bundle(s) deployed, " + result.getSkipped() + " already installed)");
        } finally {
            FileUtils.deleteQuietly(extractDir);
        }
    }

    // -- helpers --

    private LocalBundleInstaller newLocalBundleInstaller() throws IOException {
        return new LocalBundleInstaller(new ModuleManagerBundleOperations(getModuleManager(), bundleContext));
    }

    private static ModuleManager getModuleManager() throws IOException {
        ModuleManager moduleManager = BundleUtils.getOsgiService(ModuleManager.class, null);
        if (moduleManager == null) {
            throw new IOException("Module manager is not available");
        }
        return moduleManager;
    }

    private void checkExportAvailability() throws IOException {
        SettingsBean sb = SettingsBean.getInstance();
        if (sb.isMaintenanceMode() || sb.isReadOnlyMode() || sb.isFullReadOnlyMode()) {
            throw new IOException(SERVICE_IS_NOT_AVAILABLE_IN_READ_ONLY_MODE);
        }
        if (!sb.isProcessingServer()) {
            throw new IOException("Module export/import is only available on processing servers");
        }
    }

    private List<Bundle> collectExportBundles(ExportOptions options) {
        return Arrays.stream(bundleContext.getBundles())
                .filter(b -> b.getState() == Bundle.ACTIVE || b.getState() == Bundle.RESOLVED)
                .filter(b -> {
                    String type = b.getHeaders().get("Jahia-Module-Type");
                    return type != null && options.getTypes().contains(type);
                })
                .sorted(Comparator.comparing(Bundle::getSymbolicName))
                .collect(Collectors.toList());
    }

    /**
     * Build the provisioning YAML string.
     *
     * @param bundles        ordered list of bundles to export
     * @param embeddedJars   zipEntryName → localFile; {@code null} = preview mode (every bundle shown as archiveRoot/mvn: depending on embedAll)
     * @param embedAll       when true, emit ${archiveRoot} URLs; when false, emit mvn: URLs for Maven bundles
     * @param mavenFallbacks zipEntryName → mvn: URL for bundles where embedAll=true but JAR could not be resolved
     */
    private String buildExportYamlString(List<Bundle> bundles, Map<String, File> embeddedJars,
                                         boolean embedAll, Map<String, String> mavenFallbacks) {
        int defaultStartLevel = SettingsBean.getInstance().getModuleStartLevel();
        StringBuilder sb = new StringBuilder();
        sb.append("# Generated by Module Management Community\n");
        sb.append("# Date: ").append(java.time.LocalDate.now()).append("\n");
        sb.append("# Eligible bundles: ").append(bundles.size()).append("\n");
        sb.append("# Embed mode: ").append(embedAll ? "all JARs embedded" : "Maven URLs + embedded non-Maven").append("\n\n");
        sb.append(YAML_INSTALL_OR_UPGRADE);

        int included = 0;
        for (Bundle bundle : bundles) {
            String entryName = "bundles/" + bundle.getSymbolicName() + "-" + bundle.getVersion() + ".jar";
            String mavenUrl = resolveMavenUrl(bundle);
            int sl = getBundleStartLevel(bundle);

            included = getIncludedBundles(embeddedJars, embedAll, mavenFallbacks, mavenUrl, sb, sl, defaultStartLevel, included, entryName);
        }

        sb.append(YAML_AUTOSTART_TRUE);
        sb.append("  uninstallPreviousVersion: true\n");
        sb.append("  ignoreChecks: false\n");
        sb.append("# Bundles: ").append(included).append("\n");
        return sb.toString();
    }

    private static int getIncludedBundles(Map<String, File> embeddedJars, boolean embedAll, Map<String, String> mavenFallbacks, String mavenUrl, StringBuilder sb, int sl, int defaultStartLevel, int included, String entryName) {
        if (!embedAll && mavenUrl != null) {
            // Maven-only mode: emit mvn: URL directly
            sb.append(YAML_URL_PREFIX).append(mavenUrl).append("'\n");
            if (sl != defaultStartLevel) {
                sb.append(YAML_START_LEVEL).append(sl).append("\n");
            }
            included++;
        } else {
            // Embed mode (or non-Maven bundle)
            boolean isEmbedded = (embeddedJars == null) || embeddedJars.containsKey(entryName);
            if (isEmbedded) {
                sb.append("  - url: '${archiveRoot}/").append(entryName).append("'\n");
                if (sl != defaultStartLevel) {
                    sb.append(YAML_START_LEVEL).append(sl).append("\n");
                }
                included++;
            } else if (mavenFallbacks != null && mavenFallbacks.containsKey(entryName)) {
                // JAR not in local cache — fall back to mvn: URL with a comment
                sb.append(YAML_URL_PREFIX).append(mavenFallbacks.get(entryName)).append("' # JAR not found locally\n");
                if (sl != defaultStartLevel) {
                    sb.append(YAML_START_LEVEL).append(sl).append("\n");
                }
                included++;
            }
            // else: skipped — already warned during first pass
        }
        return included;
    }

    /**
     * Preview / simple overload — no fallbacks map needed.
     */
    private String buildExportYamlString(List<Bundle> bundles, Map<String, File> embeddedJars, boolean embedAll) {
        return buildExportYamlString(bundles, embeddedJars, embedAll, Collections.emptyMap());
    }

    /**
     * Return the {@code mvn:} URL for a bundle (used in non-embedAll mode), or {@code null}.
     */
    private String resolveMavenUrl(Bundle bundle) {
        String location = bundle.getLocation();
        if (location != null && location.startsWith(MVN_PREFIX)) {
            return location;
        }
        String groupId = bundle.getHeaders().get(JAHIA_GROUP_ID);
        if (groupId != null) {
            return MVN_PREFIX + groupId + "/" + bundle.getSymbolicName() + "/" + bundle.getVersion();
        }
        return null;
    }

    /**
     * Resolve the JAR for {@code bundle} by reading it from the JCR module management store
     * ({@code /module-management/bundles/{groupPath}/{symbolicName}/{version}/...}),
     * following the same approach as {@link #installBundleVersionFromJcr}.
     *
     * <p>The binary is streamed to a <em>temporary</em> file. The caller is responsible
     * for deleting that file after use (via {@code FileUtils.deleteQuietly}).
     *
     * @return a populated temp file, or {@code null} if the bundle is not in JCR
     */
    private File resolveJarFromJcr(Bundle bundle) {
        String groupId = bundle.getHeaders().get(JAHIA_GROUP_ID);
        if (groupId == null) {
            return null;
        }

        String groupPath = groupId.replace('.', '/');
        String version = bundle.getVersion().toString();
        String jcrVersionPath = JCR_BUNDLES_BASE_PATH + JCR_PATH_SEPARATOR + groupPath
                + JCR_PATH_SEPARATOR + bundle.getSymbolicName() + JCR_PATH_SEPARATOR + version;

        SettingsBean settingsBean = SettingsBean.getInstance();
        File tempFile = null;
        try {
            tempFile = File.createTempFile("bundle-export-", ".jar",
                    new File(settingsBean.getTmpContentDiskPath()));
            final File out = tempFile;

            boolean found = jcrTemplate.doExecuteWithSystemSessionAsUser(
                    jahiaUserManagerService.lookupRootUser().getJahiaUser(),
                    Constants.EDIT_WORKSPACE, null,
                    session -> {
                        if (!session.itemExists(jcrVersionPath)) {
                            logger.debug("JCR path not found for bundle {}/{}: {}",
                                    bundle.getSymbolicName(), version, jcrVersionPath);
                            return false;
                        }
                        javax.jcr.Node versionFolder = session.getNode(jcrVersionPath);
                        javax.jcr.NodeIterator it = versionFolder.getNodes();
                        while (it.hasNext()) {
                            javax.jcr.Node jarNode = it.nextNode();
                            if (jarNode.isNodeType(NT_MODULE_MANAGEMENT_BUNDLE)) {
                                javax.jcr.Node content = jarNode.getNode(JCR_CONTENT);
                                javax.jcr.Binary binary = content.getProperty(JCR_DATA).getBinary();
                                try (java.io.InputStream in = new java.io.BufferedInputStream(binary.getStream(), 65536);
                                     java.io.OutputStream os = new java.io.BufferedOutputStream(new java.io.FileOutputStream(out), 65536)) {
                                    org.apache.commons.io.IOUtils.copy(in, os);
                                } catch (IOException e) {
                                    throw new RepositoryException("Error streaming JAR from JCR", e);
                                } finally {
                                    binary.dispose();
                                }
                                logger.debug("Resolved JAR from JCR for bundle {}/{} ({})",
                                        bundle.getSymbolicName(), version, jarNode.getPath());
                                return true;
                            }
                        }
                        return false;
                    });

            if (found && tempFile.length() > 0) {
                return tempFile;
            }
        } catch (Exception e) {
            logger.debug("JCR JAR resolution failed for bundle {}/{}: {}",
                    bundle.getSymbolicName(), bundle.getVersion(), e.getMessage());
        }

        FileUtils.deleteQuietly(tempFile);
        return null;
    }

    /**
     * Fallback: return the JAR {@link File} directly from a {@code file:} location
     * (e.g. a bundle that was loaded from disk without going through the JCR store).
     * Returns {@code null} if the location is not a {@code file:} URI or the file does not exist.
     */
    private File resolveJarFromDisk(Bundle bundle) {
        String location = bundle.getLocation();
        if (location != null && location.startsWith("file:")) {
            try {
                File f = new File(new URI(location));
                if (f.exists() && f.isFile()) {
                    return f;
                }
            } catch (Exception e) {
                logger.debug("Cannot parse file URI {} for bundle {}", location, bundle.getSymbolicName());
            }
        }
        return null;
    }

    private int getBundleStartLevel(Bundle bundle) {
        BundleStartLevel bsl = bundle.adapt(BundleStartLevel.class);
        return bsl != null ? bsl.getStartLevel() : SettingsBean.getInstance().getModuleStartLevel();
    }

    private void addFileToZip(ZipOutputStream zos, File file, String entryName) throws IOException {
        zos.putNextEntry(new ZipEntry(entryName));
        try (BufferedInputStream bis = new BufferedInputStream(new FileInputStream(file), 65536)) {
            byte[] buf = new byte[65536];
            int len;
            while ((len = bis.read(buf)) > 0) {
                zos.write(buf, 0, len);
            }
        }
        zos.closeEntry();
    }

    /**
     * Extract entries from a ZIP stream into {@code targetDir}.
     * Only {@code .jar} and {@code .yaml}/{@code .yml} entries are extracted.
     * Directory-traversal entries are rejected.
     *
     * @return the number of JAR entries extracted
     */
    private int extractModuleArchive(InputStream zipStream, File targetDir) throws IOException {
        int jarCount = 0;
        int entryCount = 0;
        long totalBytes = 0;
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(zipStream))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                // SECURITY (C1): cap the number of entries to defend against zip bombs.
                if (++entryCount > MAX_ZIP_ENTRIES) {
                    abortExtraction(targetDir, "archive contains more than " + MAX_ZIP_ENTRIES + " entries");
                }
                String name = entry.getName().replace('\\', '/');
                File outFile = resolveSafeZipEntry(name, targetDir);
                if (outFile != null) {
                    outFile.getParentFile().mkdirs();
                    totalBytes = copyZipEntry(zis, outFile, targetDir, totalBytes);
                    if (name.endsWith(".jar")) {
                        jarCount++;
                    }
                }
                zis.closeEntry();
            }
        }
        return jarCount;
    }

    /**
     * Validates a single ZIP entry name and returns the target {@link File} it should be written to,
     * or {@code null} when the entry must be skipped (path traversal, unexpected file type or a
     * canonical path that escapes {@code targetDir}). Extracted from {@link #extractModuleArchive}
     * to keep that loop's cognitive complexity within bounds (Sonar S3776).
     */
    private File resolveSafeZipEntry(String name, File targetDir) throws IOException {
        // Security: no path traversal
        if (name.contains("..") || name.startsWith("/")) {
            if (logger.isWarnEnabled()) {
                logger.warn("Rejecting potentially dangerous ZIP entry: {}", sanitizeForLog(name));
            }
            return null;
        }
        // Accept only expected file types
        if (!name.endsWith(".jar") && !name.endsWith(YAML_EXTENSION) && !name.endsWith(".yml")) {
            return null;
        }
        File outFile = new File(targetDir, name);
        // Double-check the canonical path is still under targetDir
        if (!outFile.getCanonicalPath().startsWith(targetDir.getCanonicalPath() + File.separator)) {
            if (logger.isWarnEnabled()) {
                logger.warn("Rejecting ZIP entry with escape path: {}", sanitizeForLog(name));
            }
            return null;
        }
        return outFile;
    }

    /**
     * Stream one ZIP entry to {@code outFile}, enforcing the cumulative uncompressed-byte cap
     * on the bytes actually written (never trusting {@code ZipEntry.getSize()} — C1 zip-bomb defence).
     *
     * @return the new running total of bytes written
     */
    private long copyZipEntry(ZipInputStream zis, File outFile, File targetDir, long totalBytes) throws IOException {
        long running = totalBytes;
        try (BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(outFile), 65536)) {
            byte[] buf = new byte[65536];
            int len;
            while ((len = zis.read(buf)) > 0) {
                running += len;
                if (running > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                    // close current stream before cleanup to release the file handle
                    bos.flush();
                    abortExtraction(targetDir, "uncompressed archive size exceeds " + MAX_TOTAL_UNCOMPRESSED_BYTES + " bytes");
                }
                bos.write(buf, 0, len);
            }
        }
        return running;
    }

    /**
     * Clean up the partial extraction directory and abort with a clear error (C1).
     */
    private void abortExtraction(File targetDir, String reason) throws IOException {
        FileUtils.deleteQuietly(targetDir);
        throw new IOException("Rejecting archive — possible zip bomb: " + reason);
    }

    private void validateOsgiBundle(File jarFile, String fileName) throws IOException {
        if (!fileName.toLowerCase().endsWith(".jar")) {
            throw new IOException("Only .jar and .tgz files are accepted");
        }
        try (java.util.jar.JarFile jar = new java.util.jar.JarFile(jarFile)) {
            java.util.jar.Manifest manifest = jar.getManifest();
            if (manifest == null) {
                throw new IOException("Invalid JAR: missing MANIFEST.MF");
            }
            if (manifest.getMainAttributes().getValue("Bundle-SymbolicName") == null) {
                throw new IOException("File is not a valid OSGi bundle: missing Bundle-SymbolicName in MANIFEST.MF");
            }
        } catch (java.util.zip.ZipException e) {
            throw new IOException("File is not a valid JAR archive: " + e.getMessage(), e);
        }
    }

    // -------------------------------------------------------------------------
    // JCR version cleanup
    // -------------------------------------------------------------------------

    @Override
    public String cleanupJcrVersions() throws RepositoryException {
        final String BASE_PATH = JCR_BUNDLES_BASE_PATH;

        // Collect all currently OSGi-installed versions, keyed by symbolic name
        final Map<String, Set<String>> osgiVersions = new HashMap<>();
        for (Bundle b : bundleContext.getBundles()) {
            osgiVersions.computeIfAbsent(b.getSymbolicName(), k -> new HashSet<>())
                    .add(b.getVersion().toString());
        }

        final int[] removed = {0};
        final long[] freedBytes = {0};

        jcrTemplate.doExecuteWithSystemSessionAsUser(
                jahiaUserManagerService.lookupRootUser().getJahiaUser(),
                Constants.EDIT_WORKSPACE, null,
                session -> {
                    if (!session.itemExists(BASE_PATH)) {
                        logger.info("JCR cleanup: base path {} not found, nothing to do", BASE_PATH);
                        return null;
                    }

                    // Walk the tree and collect: moduleFolderPath → list of version-folder nodes
                    Map<String, List<javax.jcr.Node>> versionsByModule = new LinkedHashMap<>();
                    collectVersionFolders(session.getNode(BASE_PATH), versionsByModule);

                    VersionScheme vs = new GenericVersionScheme();

                    for (Map.Entry<String, List<javax.jcr.Node>> entry : versionsByModule.entrySet()) {
                        List<javax.jcr.Node> versionFolders = entry.getValue();
                        if (versionFolders.size() <= 1) {
                            continue; // Nothing to clean up for this module
                        }

                        cleanupModule(entry, versionFolders, vs, osgiVersions, freedBytes, removed);
                    }

                    session.save();
                    return null;
                });

        String summary = String.format(
                "JCR version cleanup complete: removed %d version folder(s), freed approximately %.1f MB",
                removed[0], freedBytes[0] / (1024.0 * 1024.0));
        logger.info(summary);
        return summary;
    }

    private void cleanupModule(Map.Entry<String, List<Node>> entry, List<Node> versionFolders, VersionScheme vs, Map<String, Set<String>> osgiVersions, long[] freedBytes, int[] removed) {
        // Derive the symbolic name from the module folder path
        String moduleFolderPath = entry.getKey();
        String symbolicName = moduleFolderPath.substring(moduleFolderPath.lastIndexOf('/') + 1);

        // Sort descending (newest version first)
        List<Node> sorted = new ArrayList<>(versionFolders);
        sorted.sort((a, b) -> {
            try {
                return vs.parseVersion(b.getName()).compareTo(vs.parseVersion(a.getName()));
            } catch (Exception e) {
                try {
                    return b.getName().compareTo(a.getName());
                } catch (Exception ex) {
                    return 0;
                }
            }
        });

        // Determine which version names to retain
        Set<String> keep = new LinkedHashSet<>();
        // 1) Always keep every version that is currently in OSGi
        keep.addAll(osgiVersions.getOrDefault(symbolicName, Collections.emptySet()));
        // 2) Keep the most-recent JCR version
        if (!sorted.isEmpty()) {
            try {
                keep.add(sorted.get(0).getName());
            } catch (RepositoryException ignored) {
                // Node name unavailable — simply skip retaining this entry; cleanup is best-effort.
            }
        }
        // 3) Keep one additional "previous" version
        for (Node vf : sorted) {
            if (keep.size() >= 2) break;
            try {
                keep.add(vf.getName());
            } catch (RepositoryException ignored) {
                // Node name unavailable — skip; cleanup is best-effort.
            }
        }

        removeUnneededVersions(versionFolders, freedBytes, removed, keep, symbolicName);
    }

    private void removeUnneededVersions(List<Node> versionFolders, long[] freedBytes, int[] removed, Set<String> keep, String symbolicName) {
        // Remove everything not in the keep set
        for (Node vf : versionFolders) {
            try {
                String versionName = vf.getName();
                if (!keep.contains(versionName)) {
                    freedBytes[0] += computeVersionFolderSize(vf);
                    vf.remove();
                    removed[0]++;
                    logger.info("JCR cleanup: removed {} v{}", symbolicName, versionName);
                }
            } catch (RepositoryException ex) {
                try {
                    logger.warn("JCR cleanup: could not remove a version of {}: {}", symbolicName, ex.getMessage());
                } catch (Exception ignored) {
                    // Logging must never abort the cleanup loop — swallow secondary failures.
                }
            }
        }
    }

    /**
     * @see ModuleManagementCommunityService#generateProvisioningScript(List)
     */
    @Override
    public String generateProvisioningScript(List<String> symbolicNames) {
        if (symbolicNames == null || symbolicNames.isEmpty()) {
            return "# No modules selected\n";
        }

        StringBuilder sb = new StringBuilder();
        sb.append(YAML_INSTALL_OR_UPGRADE);
        List<String> included = new ArrayList<>();
        List<String> skipped = new ArrayList<>();

        for (String symbolicName : symbolicNames) {
            // Find the currently active bundle by symbolic name (version-agnostic lookup)
            Bundle bundle = null;
            bundle = getBundle(symbolicName, bundle);

            if (bundle == null) {
                skipped.add(symbolicName + " (not found)");
                continue;
            }

            // Use exact 3-part version (major.minor.micro) — never a range
            org.osgi.framework.Version v = bundle.getVersion();
            String version = v.getMajor() + "." + v.getMinor() + "." + v.getMicro();
            if (v.getQualifier() != null && !v.getQualifier().isEmpty()
                    && !v.getQualifier().equalsIgnoreCase(SNAPSHOT)) {
                version = version + "." + v.getQualifier();
            }

            if (version.toUpperCase().contains(SNAPSHOT)) {
                skipped.add(symbolicName + " (SNAPSHOT)");
                continue;
            }

            String groupId = getGroupId(symbolicName, bundle, skipped);
            if (groupId == null) continue;

            // 4-space indent so the list is unambiguously the value of installOrUpgradeBundle
            sb.append("    - url: 'mvn:").append(groupId).append("/")
                    .append(symbolicName).append("/").append(version).append("'\n");
            included.add(symbolicName);
        }

        sb.append(YAML_AUTOSTART_TRUE);
        sb.append("  uninstallPreviousVersion: true\n");
        sb.append("  ignoreChecks: true\n");

        if (!included.isEmpty()) {
            sb.append("- karafCommand: \"log:log 'Provisioning script applied: ")
                    .append(scriptText(included)).append("'\"\n");
        }

        if (!skipped.isEmpty()) {
            sb.append("# Excluded modules: ").append(scriptText(skipped)).append("\n");
        }

        return sb.toString();
    }

    private Bundle getBundle(String symbolicName, Bundle bundle) {
        for (Bundle b : bundleContext.getBundles()) {
            if (symbolicName.equals(b.getSymbolicName()) && (bundle == null || b.getState() == Bundle.ACTIVE)) {
                bundle = b;
            }
        }
        return bundle;
    }

    @Nullable
    private static String getGroupId(String symbolicName, Bundle bundle, List<String> skipped) {
        // Determine Maven groupId — same logic as listAvailableUpdates
        String groupId = null;
        String location = bundle.getLocation();
        if (location != null && location.startsWith(MVN_PREFIX)) {
            String[] parts = StringUtils.substringAfter(location, MVN_PREFIX).split("/");
            if (parts.length >= 2) {
                groupId = parts[0];
            }
        }

        if (groupId == null) {
            Dictionary<String, String> headers = bundle.getHeaders();
            if (headers.get(JAHIA_GROUP_ID) != null) {
                groupId = headers.get(JAHIA_GROUP_ID);
            }
        }

        if (groupId == null) {
            skipped.add(symbolicName + " (groupId unknown)");
            return null;
        }
        return groupId;
    }

    /**
     * Recursively walk {@code folder} and populate {@code result} with:
     * {@code moduleFolderPath → list of version-folder nodes}.
     * <p>
     * A <em>version folder</em> is a {@code jnt:moduleManagementBundleFolder}
     * that directly contains at least one {@code jnt:moduleManagementBundle} child.
     * Its parent is treated as the symbolic-name folder.
     */
    private void collectVersionFolders(javax.jcr.Node folder,
                                       Map<String, List<javax.jcr.Node>> result) throws RepositoryException {
        javax.jcr.NodeIterator children = folder.getNodes();
        while (children.hasNext()) {
            javax.jcr.Node child = children.nextNode();
            if (!child.isNodeType("jnt:moduleManagementBundleFolder")) {
                continue;
            }
            if (hasModuleBundleChild(child)) {
                // child is a version folder — its parent (folder) is the symbolic-name folder
                result.computeIfAbsent(folder.getPath(), k -> new ArrayList<>()).add(child);
            } else {
                // Recurse: this might be a groupId path component or symbolic-name folder
                collectVersionFolders(child, result);
            }
        }
    }

    /**
     * Returns {@code true} if {@code folder} has at least one {@code jnt:moduleManagementBundle} child.
     */
    private boolean hasModuleBundleChild(javax.jcr.Node folder) throws RepositoryException {
        javax.jcr.NodeIterator it = folder.getNodes();
        while (it.hasNext()) {
            if (it.nextNode().isNodeType(NT_MODULE_MANAGEMENT_BUNDLE)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Sum the {@code jcr:data} binary sizes of all {@code jnt:moduleManagementBundle} children
     * in a version folder.
     */
    private long computeVersionFolderSize(javax.jcr.Node versionFolder) throws RepositoryException {
        long size = 0;
        javax.jcr.NodeIterator it = versionFolder.getNodes();
        while (it.hasNext()) {
            javax.jcr.Node child = it.nextNode();
            if (child.hasNode(JCR_CONTENT)) {
                javax.jcr.Node content = child.getNode(JCR_CONTENT);
                if (content.hasProperty(JCR_DATA)) {
                    javax.jcr.Binary bin = content.getProperty(JCR_DATA).getBinary();
                    try {
                        size += bin.getSize();
                    } finally {
                        bin.dispose();
                    }
                }
            }
        }
        return size;
    }

    private boolean checkImported(final JahiaTemplatesPackage jahiaTemplatesPackage) {

        try {

            boolean imported = jcrTemplate.doExecuteWithSystemSessionAsUser(null, null, null, new JCRCallback<Boolean>() {

                @Override
                public Boolean doInJCR(JCRSessionWrapper session) throws RepositoryException {
                    String path = "/modules/" + jahiaTemplatesPackage.getId() + "/" + jahiaTemplatesPackage.getVersion();
                    return session.itemExists(path);
                }
            });
            if (!imported) {
                return false;
            }
        } catch (RepositoryException e) {
            logger.error("Error while reading module jcr content {}", jahiaTemplatesPackage, e);
        }
        return true;
    }

    private void scanForImportFiles(Bundle bundle, JahiaTemplatesPackage jahiaTemplatesPackage) {
        List<Resource> importFiles = new ArrayList<>();
        Enumeration<URL> importXMLEntryEnum = bundle.findEntries("META-INF", "import*.xml", false);
        if (importXMLEntryEnum != null) {
            while (importXMLEntryEnum.hasMoreElements()) {
                importFiles.add(new BundleResource(importXMLEntryEnum.nextElement(), bundle));
            }
        }
        Enumeration<URL> importZIPEntryEnum = bundle.findEntries("META-INF", "import*.zip", false);
        if (importZIPEntryEnum != null) {
            while (importZIPEntryEnum.hasMoreElements()) {
                importFiles.add(new BundleResource(importZIPEntryEnum.nextElement(), bundle));
            }
        }
        importFiles.sort(Comparator.comparing(o -> org.apache.commons.lang.StringUtils.substringBeforeLast(o.getFilename(), ".")));
        for (Resource importFile : importFiles) {
            try {
                jahiaTemplatesPackage.addInitialImport(importFile.getURL().getPath());
            } catch (IOException e) {
                logger.error("Error retrieving URL for resource " + importFile, e);
            }
        }
    }

    private static String getBundleKey(String key) {
        if (key.startsWith("org.jahia.modules/")) {
            key = key.substring("org.jahia.modules/".length());
        }
        return key;
    }

    private List<Version> getVersions(Bundle bundle, MavenResolver resolver, Artifact artifact) {
        VersionScheme versionScheme = new GenericVersionScheme();

        VersionConstraint versionConstraint;
        try {
            versionConstraint = versionScheme.parseVersionConstraint(getVersion(bundle.getVersion()));
            logger.debug("Checking for updates for {} : {}", artifact, versionConstraint.getRange());
        } catch (InvalidVersionSpecificationException e) {
            throw new DataFetchingException(e);
        }
        try {
            Version bundleVersion = versionScheme.parseVersion(bundle.getVersion().toString());
            File file = resolver.resolveMetadata(artifact.getGroupId(), artifact.getArtifactId(), "maven-metadata.xml", null);
            if (file != null && file.exists()) {
                List<Version> versions = getVersions(bundle, file, versionScheme, versionConstraint, bundleVersion);
                logger.debug("Found {} versions", versions.size());
                if (logger.isDebugEnabled()) {
                    versions.forEach(version ->
                            logger.debug("Version : {}", version)
                    );
                }
                return versions;
            }
        } catch (IOException | InvalidVersionSpecificationException e) {
            throw new DataFetchingException(e);
        }
        return Collections.emptyList();
    }

    private List<Version> getVersions(Bundle bundle, File file, VersionScheme versionScheme, VersionConstraint versionConstraint, Version bundleVersion) {
        List<Version> versions = new ArrayList<>();
        try (InputStream in = Files.newInputStream(file.toPath())) {
            Versioning versioning = (new MetadataXpp3Reader()).read(in, false).getVersioning();
            versioning.getVersions().stream().filter(s -> {
                try {
                    Version version = versionScheme.parseVersion(s);
                    logger.debug("Checking version: {} for bundle {}", version, bundle.getSymbolicName());
                    if (!(version.toString().contains(SNAPSHOT))) {
                        return versionConstraint.getRange().containsVersion(version) && version.compareTo(bundleVersion) > 0;
                    } else {
                        logger.debug("Skipping SNAPSHOT version: {}", version);
                        return false;
                    }
                } catch (InvalidVersionSpecificationException e) {
                    throw new DataFetchingException(e);
                }
            }).forEach(version -> {
                try {
                    versions.add(versionScheme.parseVersion(version));
                } catch (InvalidVersionSpecificationException e) {
                    throw new JahiaRuntimeException(e);
                }
            });
        } catch (IOException | XmlPullParserException e) {
            throw new DataFetchingException(e);
        }
        return versions;
    }

    private String getVersion(org.osgi.framework.Version version) {
        int major = version.getMajor();
        return "[" + major + "," + (major + 1) + ")";
    }
}
