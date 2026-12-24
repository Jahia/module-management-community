import React, {useEffect, useState} from 'react';
import {useMutation} from '@apollo/client';
import gql from 'graphql-tag';
import {useTranslation} from 'react-i18next';
import {
    Button,
    Cancel,
    Check,
    Chip,
    Close,
    CloudUpload,
    Modal,
    ModalBody,
    ModalFooter,
    ModalHeader,
    Reload,
    Replay,
    Separator,
    Switch,
    Tab,
    TabItem,
    Typography,
    Warning
} from '@jahia/moonstone';
import * as PropTypes from 'prop-types';
import {stateLabel, stateTone, typeLabel} from '../utils/moduleStates';
import styles from './BundleDetails.module.scss';
import menuStyles from './menu/menus.module.scss';
import {focusLater} from './dialogFocus';
import Mermaid from './Mermaid';
import BundleInfo from './BundleInfo';
import UnresolvedRequirementsTab from './UnresolvedRequirementsTab';

const TABS = [
    {id: 'details', labelKey: 'label.bundle.tab.details'},
    {id: 'sites', labelKey: 'label.bundle.tab.sites', condition: b => b.type === 'module' && b.sitesDeployment?.length > 0},
    {id: 'versions', labelKey: 'label.bundle.tab.versions', condition: b => b.storeVersions?.length > 0 || b.previousVersions?.length > 0},
    // Only show graph tabs when the mermaid output contains actual edges ('-->')
    // An INSTALLED (unresolved) bundle always produces the mermaid header but no edges
    {id: 'bundleDeps', labelKey: 'label.bundle.tab.bundleDeps', condition: b => b.dependenciesGraph?.includes('-->')},
    {id: 'moduleDeps', labelKey: 'label.bundle.tab.moduleDeps', condition: b => b.moduleDependenciesGraph?.includes('-->')},
    {
        id: 'unresolvedReqs',
        labelKey: 'label.bundle.tab.unresolvedReqs',
        condition: b => b.unresolvedRequirements?.some(r => !r.optional),
        // Danger when any mandatory requirement is completely missing; warning when providers exist but won't wire
        getSeverity: b => (b.unresolvedRequirements?.some(r => !r.optional && !r.hasProviders) ? 'danger' : 'warning')
    }
];

// Module level, so the effect of Mermaid that depends on it does not run again on each render
const logGraphError = error => console.error('Error rendering the dependency graph:', error);

export const BUNDLE_DETAILS_TITLE_ID = 'bundle-details-title';
export const BUNDLE_DETAILS_CLOSE_ID = 'bundle-details-close';
const REIMPORT_BUTTON_ID = 'bundle-details-reimport';
const REIMPORT_HINT_ID = 'bundle-details-reimport-hint';
const REIMPORT_CONFIRM_TITLE_ID = 'bundle-details-reimport-confirm-title';
const REIMPORT_CONFIRM_DESC_ID = 'bundle-details-reimport-confirm-desc';
const REIMPORT_CONFIRM_CANCEL_ID = 'bundle-details-reimport-confirm-cancel';
// The Jahia module types whose content the reimport can deploy again
const REIMPORT_TYPES = ['module', 'templatesSet', 'system'];

// The Moonstone Button forwards no ref, so the focus targets are found by id
const focusById = id => focusLater(() => document.getElementById(id));

// The title is not focusable: it takes focus for a moment when the control that held it leaves
const focusTitle = () => focusLater(() => {
    const title = document.getElementById(BUNDLE_DETAILS_TITLE_ID);
    title?.setAttribute('tabindex', '-1');
    return title;
});

/**
 * The result of a reimport or of a version install. It stays until the user dismisses it or starts another action.
 * Both live regions stay in the page, so a message added to them is announced.
 */
const ResultMessage = ({result, onDismiss}) => {
    const {t} = useTranslation('module-management-community');
    const toneClass = result?.success ? styles.resultSuccess : styles.resultError;
    return (
        <div className={result ? `${styles.resultMessage} ${toneClass}` : undefined}>
            <div role="status" aria-atomic="true" className={styles.resultText}>
                {result?.success ? result.message : null}
            </div>
            <div role="alert" aria-atomic="true" className={styles.resultText}>
                {result && !result.success ? result.message : null}
            </div>
            {result && (
                <Button variant="ghost"
                        size="small"
                        color="default"
                        icon={<Close/>}
                        aria-label={t('label.bundle.result.dismiss')}
                        onClick={onDismiss}/>
            )}
        </div>
    );
};

ResultMessage.propTypes = {
    result: PropTypes.shape({success: PropTypes.bool, message: PropTypes.string}),
    onDismiss: PropTypes.func.isRequired
};

/**
 * Compare two OSGi-style version strings (major.minor.patch[.qualifier]).
 * Returns > 0 if a > b, < 0 if a < b, 0 if equal (qualifier is ignored).
 */
const compareOsgiVersions = (a, b) => {
    const parts = v => (v || '0').split('.').slice(0, 3).map(n => parseInt(n, 10) || 0);
    const [aMaj, aMin, aPat] = parts(a);
    const [bMaj, bMin, bPat] = parts(b);
    if (aMaj !== bMaj) {
        return aMaj - bMaj;
    }

    if (aMin !== bMin) {
        return aMin - bMin;
    }

    return aPat - bPat;
};

const BundleDetails = ({bundle: initialBundle, close, refetch}) => {
    const {t} = useTranslation('module-management-community');
    const [bundle, setBundle] = useState(initialBundle);
    const [activeTab, setActiveTab] = useState('details');
    const [importResult, setImportResult] = useState(null);
    const [installVersionResult, setInstallVersionResult] = useState(null);
    // Tracks pending install for the downgrade confirmation dialog.
    // Shape: null | { source: 'store', version } | { source: 'jcr', version, jcrPath }
    const [confirmInstall, setConfirmInstall] = useState(null);
    // A system module holds core content, so its reimport asks first, inline in this dialog
    const [confirmReimport, setConfirmReimport] = useState(false);

    useEffect(() => {
        setBundle(initialBundle);
    }, [initialBundle]);

    const [enableOnSite] = useMutation(gql`mutation ($bundleId: Long!, $siteKeys: [String]!) {
        admin { modulesManagement { bundle(bundleId: $bundleId) { enableOnSites(siteKeys: $siteKeys) } } }
    }`, {variables: {bundleId: bundle.bundleId, siteKeys: []}});

    const [disableOnSite] = useMutation(gql`mutation ($bundleId: Long!, $siteKeys: [String]!) {
        admin { modulesManagement { bundle(bundleId: $bundleId) { disableOnSites(siteKeys: $siteKeys) } } }
    }`, {variables: {bundleId: bundle.bundleId, siteKeys: []}});

    const [importModuleMutation] = useMutation(gql`mutation ($bundleId: Long!) {
        admin { modulesManagement { importModule(bundleId: $bundleId, force: true) } }
    }`);

    const [installBundleFromJcrMutation] = useMutation(gql`mutation ($jcrPath: String!) {
        admin { modulesManagement { installBundleFromJcr(jcrPath: $jcrPath) } }
    }`);

    const [installBundleFromStoreMutation] = useMutation(gql`mutation ($symbolicName: String!, $version: String!) {
        admin { modulesManagement { installBundleFromStore(symbolicName: $symbolicName, version: $version) } }
    }`);

    const handleSiteDeployment = async (event, value, checked) => {
        try {
            if (checked) {
                await enableOnSite({variables: {bundleId: bundle.bundleId, siteKeys: [value]}});
            } else {
                await disableOnSite({variables: {bundleId: bundle.bundleId, siteKeys: [value]}});
            }

            await refetch();
        } catch (error) {
            console.error('Error updating site deployment:', error);
        }
    };

    const handleForceImport = async () => {
        setImportResult(null);
        try {
            const result = await importModuleMutation({variables: {bundleId: bundle.bundleId}});
            const msg = result?.data?.admin?.modulesManagement?.importModule;
            setImportResult({success: true, message: msg || t('label.importModule.success')});
        } catch (error) {
            setImportResult({success: false, message: t('label.importModule.error')});
            console.error('Error force-importing module:', error);
        }
    };

    const handleReimportClick = () => {
        if (bundle.type === 'system') {
            setConfirmReimport(true);
            focusById(REIMPORT_CONFIRM_CANCEL_ID);
        } else {
            handleForceImport();
        }
    };

    const closeReimportConfirm = () => {
        setConfirmReimport(false);
        focusById(REIMPORT_BUTTON_ID);
    };

    /**
     * Execute the install — dispatches to the correct mutation by source:
     *   source='store'  → provisioning YAML (upgrade-safe, no JAR download)
     *   source='jcr'    → JCR binary install (supports downgrade, version already in JCR)
     */
    const executeInstall = async target => {
        setInstallVersionResult(null);
        try {
            let msg;
            if (target.source === 'store') {
                const result = await installBundleFromStoreMutation({
                    variables: {symbolicName: bundle.symbolicName, version: target.version}
                });
                msg = result?.data?.admin?.modulesManagement?.installBundleFromStore;
            } else {
                const result = await installBundleFromJcrMutation({variables: {jcrPath: target.jcrPath}});
                msg = result?.data?.admin?.modulesManagement?.installBundleFromJcr;
            }

            setInstallVersionResult({success: true, message: msg || t('label.bundle.versions.installSuccess')});
            await refetch();
        } catch (error) {
            setInstallVersionResult({success: false, message: t('label.bundle.versions.installError')});
            console.error('Error installing bundle version:', error);
        }
    };

    /**
     * Initiate an install:
     *  - Store upgrades: execute immediately (provisioning YAML is upgrade-only, safe)
     *  - JCR downgrades: show confirmation dialog first
     *  - Everything else: execute immediately
     */
    const handleInstallClick = target => {
        const isDowngrade = compareOsgiVersions(target.version, bundle.version) < 0;
        const isJcr = target.source !== 'store';
        if (isDowngrade && isJcr) {
            setConfirmInstall(target); // Downgrade via JCR requires explicit confirmation
        } else {
            executeInstall(target);
        }
    };

    const handleBulkSites = async (enable, excludeSystem) => {
        try {
            const siteKeys = bundle.sitesDeployment
                .filter(site => !excludeSystem || site.siteKey !== 'systemsite')
                .map(site => site.siteKey);
            if (enable) {
                await enableOnSite({variables: {bundleId: bundle.bundleId, siteKeys}});
            } else {
                await disableOnSite({variables: {bundleId: bundle.bundleId, siteKeys}});
            }

            await refetch();
        } catch (error) {
            console.error('Error bulk updating sites:', error);
        }
    };

    const visibleTabs = TABS.filter(tab => !tab.condition || tab.condition(bundle));

    // Prefer the human-readable Bundle-Name from the manifest; fall back to symbolic name
    const bundleDisplayName = bundle.manifest?.find(e => e.key === 'Bundle-Name')?.value || bundle.symbolicName;

    // The content of the modal BundleDetailsDialog opens: a header with the title, the badges and an action bar,
    // the tabs and the tab panel
    return (
        <>
            <header className={styles.bundleDetailsHeader}>
                <div className={styles.bundleDetailsTitleRow}>
                    <div className={styles.bundleDetailsTitle}>
                        <Typography id={BUNDLE_DETAILS_TITLE_ID} variant="heading" component="h2" className={styles.bundleDetailsName}>
                            {bundleDisplayName}
                        </Typography>
                        <Chip label={bundle.version} color="default" data-testid="bundle-details-version"/>
                        <Chip label={typeLabel(t, bundle.type)}
                              color="default"
                              data-testid="bundle-details-type"/>
                        <Chip label={stateLabel(t, bundle.state)} color={stateTone(bundle.state)} data-testid="bundle-details-state"/>
                        <Typography variant="caption" className={styles.bundleId}>
                            {t('label.bundle.details.bundleIdShort', {id: bundle.bundleId})}
                        </Typography>
                    </div>
                    <Button id={BUNDLE_DETAILS_CLOSE_ID}
                            variant="ghost"
                            size="default"
                            color="default"
                            icon={<Close/>}
                            label={t('label.close')}
                            onClick={() => close(false)}/>
                </div>
                <div role="group"
                     aria-label={t('label.bundle.details.actions')}
                     className={styles.bundleDetailsActions}
                     data-testid="bundle-details-actions"
                >
                    <Button variant="ghost"
                            size="default"
                            color="default"
                            icon={<Reload/>}
                            label={t('label.refresh')}
                            onClick={() => refetch()}/>
                    {REIMPORT_TYPES.includes(bundle.type) && (
                        <>
                            <Button id={REIMPORT_BUTTON_ID}
                                    variant="ghost"
                                    size="default"
                                    color="default"
                                    icon={<CloudUpload/>}
                                    label={t('label.importModule.button')}
                                    title={t('label.importModule.tooltip')}
                                    aria-describedby={REIMPORT_HINT_ID}
                                    onClick={handleReimportClick}/>
                            <span id={REIMPORT_HINT_ID} className={styles.srOnly}>{t('label.importModule.tooltip')}</span>
                        </>
                    )}
                </div>
            </header>

            {confirmReimport && (
                <div role="alertdialog"
                     aria-labelledby={REIMPORT_CONFIRM_TITLE_ID}
                     aria-describedby={REIMPORT_CONFIRM_DESC_ID}
                     className={styles.reimportConfirm}
                     data-testid="reimport-confirm"
                >
                    <Typography id={REIMPORT_CONFIRM_TITLE_ID} variant="subheading" weight="semiBold" component="h3">
                        {t('label.importModule.confirm.title', {name: bundleDisplayName, interpolation: {escapeValue: false}})}
                    </Typography>
                    <Typography id={REIMPORT_CONFIRM_DESC_ID} variant="body">
                        {t('label.importModule.confirm.system')}
                    </Typography>
                    <div className={styles.reimportConfirmActions}>
                        <Button id={REIMPORT_CONFIRM_CANCEL_ID}
                                variant="ghost"
                                size="default"
                                label={t('label.cancel')}
                                onClick={closeReimportConfirm}/>
                        <Button variant="default"
                                size="default"
                                color="danger"
                                className={menuStyles.dangerButton}
                                label={t('label.importModule.button')}
                                data-testid="reimport-confirm-ok"
                                onClick={() => {
                                    closeReimportConfirm();
                                    handleForceImport();
                                }}/>
                    </div>
                </div>
            )}

            <ResultMessage result={importResult}
                           onDismiss={() => {
                               setImportResult(null);
                               focusById(REIMPORT_BUTTON_ID);
                           }}/>

            <Separator variant="horizontal" spacing="none"/>

            {/* A11y A-007 / C-007 / C-012: moonstone tablist (role="tab", aria-selected)
                 with Arrow-key / Home / End keyboard navigation (roving tabindex) */}
            <Tab aria-label={t('label.bundle.tabs.label')}
                 className={styles.bundleDetailsTabs}
                 onKeyDown={e => {
                     const idx = visibleTabs.findIndex(tab => tab.id === activeTab);
                     let nextId = null;
                     if (e.key === 'ArrowRight') {
                         nextId = visibleTabs[(idx + 1) % visibleTabs.length].id;
                     } else if (e.key === 'ArrowLeft') {
                         nextId = visibleTabs[(idx - 1 + visibleTabs.length) % visibleTabs.length].id;
                     } else if (e.key === 'Home') {
                         nextId = visibleTabs[0].id;
                     } else if (e.key === 'End') {
                         nextId = visibleTabs[visibleTabs.length - 1].id;
                     }

                     if (nextId) {
                         e.preventDefault();
                         setActiveTab(nextId);
                         // A11y HIGH-6: move DOM focus to the newly-activated tab button
                         e.currentTarget.querySelector('#tab-' + nextId)?.focus();
                     }
                 }}
            >
                {visibleTabs.map(tab => {
                    const isActive = activeTab === tab.id;
                    const severity = tab.getSeverity?.(bundle);
                    // The selected tab takes the dark accent colour of moonstone
                    let colorClass = styles.tabSelected;
                    if (!isActive) {
                        colorClass = severity === 'danger' ? styles.tabDanger :
                            severity === 'warning' ? styles.tabWarning : styles.tabDefault;
                    }

                    // The colour is not the only cue: an icon and a hidden suffix name the severity
                    const label = severity ? (
                        <>
                            {t(tab.labelKey)}
                            <span className={styles.srOnly}>{` ${t(`label.bundle.tab.severity.${severity}`)}`}</span>
                        </>
                    ) : t(tab.labelKey);
                    return (
                        <TabItem
                            key={tab.id}
                            id={`tab-${tab.id}`}
                            label={label}
                            icon={severity ? <Warning aria-hidden="true"/> : null}
                            isSelected={isActive}
                            tabIndex={isActive ? 0 : -1}
                            aria-controls={isActive ? `tabpanel-${tab.id}` : undefined}
                            className={`${styles.tabItem} ${colorClass}`}
                            onClick={() => setActiveTab(tab.id)}
                        />
                    );
                })}
            </Tab>

            <Separator variant="horizontal" spacing="none"/>

            {/* A11y A-007: tabpanel role with labelledby */}
            <ModalBody id={`tabpanel-${activeTab}`}
                       className={styles.bundleDetailsPanel}
                       role="tabpanel"
                       aria-labelledby={`tab-${activeTab}`}
            >
                {activeTab === 'details' && (
                    <BundleInfo bundle={bundle}/>
                )}

                {activeTab === 'sites' && (
                    <div>
                        <div role="group"
                             aria-label={t('label.bundle.sites.actions.title')}
                             className={styles.siteActions}
                             data-testid="bundle-sites-actions"
                        >
                            <Button variant="ghost"
                                    size="default"
                                    color="default"
                                    icon={<Check/>}
                                    label={t('label.bundle.sites.actions.enableAllSites')}
                                    onClick={() => handleBulkSites(true, false)}/>
                            <Button variant="ghost"
                                    size="default"
                                    color="default"
                                    icon={<Check/>}
                                    label={t('label.bundle.sites.actions.enableAllSitesExceptSystem')}
                                    onClick={() => handleBulkSites(true, true)}/>
                            <Button variant="ghost"
                                    size="default"
                                    color="default"
                                    icon={<Cancel/>}
                                    label={t('label.bundle.sites.actions.disableAllSites')}
                                    onClick={() => handleBulkSites(false, false)}/>
                            <Button variant="ghost"
                                    size="default"
                                    color="default"
                                    icon={<Cancel/>}
                                    label={t('label.bundle.sites.actions.disableAllSitesExceptSystem')}
                                    onClick={() => handleBulkSites(false, true)}/>
                        </div>
                        <ul className={styles.siteList}>
                            {bundle.sitesDeployment.map(site => (
                                <li key={site.siteKey} className={styles.siteItem}>
                                    <Typography variant="subheading" weight="semiBold" className={styles.siteName}>
                                        {site.siteKey}
                                    </Typography>
                                    <div className={styles.siteControl}>
                                        <Chip label={site.deployed ? t('label.bundle.sites.enabled') : t('label.bundle.sites.disabled')}
                                              color={site.deployed ? 'success' : 'default'}/>
                                        <Switch checked={site.deployed}
                                                value={site.siteKey}
                                                aria-label={t('label.bundle.sites.toggleAriaLabel', {site: site.siteKey, interpolation: {escapeValue: false}})}
                                                onChange={handleSiteDeployment}/>
                                    </div>
                                </li>
                            ))}
                        </ul>
                    </div>
                )}

                {activeTab === 'versions' && (() => {
                    // Build a fast lookup: version string → JCR entry (path + metadata)
                    const jcrByVersion = {};
                    (bundle.previousVersions || []).forEach(v => {
                        jcrByVersion[v.version] = v;
                    });
                    // JCR versions NOT in the store catalogue (legacy / non-store sources)
                    const storeVersionStrings = new Set((bundle.storeVersions || []).map(v => v.version));
                    const jcrOnlyVersions = (bundle.previousVersions || [])
                        .filter(v => !storeVersionStrings.has(v.version));

                    return (
                        <div className={styles.versionsTab}>
                            <ResultMessage result={installVersionResult}
                                           onDismiss={() => {
                                               setInstallVersionResult(null);
                                               focusTitle();
                                           }}/>

                            {/* ── Store catalogue versions ── */}
                            {bundle.storeVersions?.length > 0 && (
                                <>
                                    <Typography variant="subheading" weight="semiBold" className={styles.versionSectionTitle}>
                                        {t('label.bundle.versions.storeSection')}
                                    </Typography>
                                    <Typography variant="caption" className={styles.versionHistoryHint}>
                                        {t('label.bundle.versions.storeHint')}
                                    </Typography>
                                    <ul className={styles.versionList}>
                                        {bundle.storeVersions.map(v => {
                                            const isCurrent = v.version === bundle.version;
                                            const isUpgrade = compareOsgiVersions(v.version, bundle.version) > 0;
                                            const jcrEntry = jcrByVersion[v.version];
                                            return (
                                                <li key={v.version} className={styles.versionItem}>
                                                    <div className={styles.versionItemInfo}>
                                                        <div className={styles.versionItemHeader}>
                                                            <Chip label={v.version} color={isCurrent ? 'default' : 'accent'}/>
                                                            {isCurrent ? (
                                                                <Chip label={t('label.bundle.versions.current')} color="success"/>
                                                            ) : (
                                                                <Chip
                                                                    label={isUpgrade ? t('label.bundle.versions.upgrade') : t('label.bundle.versions.downgrade')}
                                                                    color={isUpgrade ? 'accent' : 'warning'}
                                                                />
                                                            )}
                                                            {jcrEntry && (
                                                                <Chip label={t('label.bundle.versions.inJcr')} color="default"/>
                                                            )}
                                                        </div>
                                                    </div>
                                                    {!isCurrent && isUpgrade && (
                                                        // Upgrade: provisioning YAML via store (safe, no downgrade risk)
                                                        <Button
                                                            variant="outlined"
                                                            size="small"
                                                            color="accent"
                                                            icon={<Replay/>}
                                                            label={t('label.bundle.versions.install')}
                                                            onClick={() => handleInstallClick({source: 'store', version: v.version})}
                                                        />
                                                    )}
                                                    {!isCurrent && !isUpgrade && jcrEntry && (
                                                        // Downgrade in JCR: use JCR binary (only path that supports downgrade)
                                                        <Button
                                                            variant="outlined"
                                                            size="small"
                                                            color="danger"
                                                            icon={<Replay/>}
                                                            label={t('label.bundle.versions.install')}
                                                            onClick={() => handleInstallClick({source: 'jcr', version: v.version, jcrPath: jcrEntry.jcrPath})}
                                                        />
                                                    )}
                                                    {!isCurrent && !isUpgrade && !jcrEntry && v.storeUrl && (
                                                        // Downgrade not in JCR: link to store page (cannot install without JCR binary)
                                                        <Button
                                                            variant="ghost"
                                                            size="small"
                                                            color="default"
                                                            label={t('label.bundle.versions.viewOnStore')}
                                                            onClick={() => window.open(v.storeUrl, '_blank', 'noopener,noreferrer')}
                                                        />
                                                    )}
                                                </li>
                                            );
                                        })}
                                    </ul>
                                </>
                            )}

                            {/* ── JCR-only versions (not in store catalogue) ── */}
                            {jcrOnlyVersions.length > 0 && (
                                <>
                                    <Typography
                                        variant="subheading"
                                        weight="semiBold"
                                        className={styles.versionSectionTitle}
                                        style={{marginTop: bundle.storeVersions?.length > 0 ? '16px' : 0}}
                                    >
                                        {t('label.bundle.versions.jcrSection')}
                                    </Typography>
                                    <Typography variant="caption" className={styles.versionHistoryHint}>
                                        {t('label.bundle.versions.jcrHint')}
                                    </Typography>
                                    <ul className={styles.versionList}>
                                        {jcrOnlyVersions.map(v => {
                                            const sizeKb = v.size ? (v.size / (1024 * 1024)).toFixed(2) + ' MB' : '—';
                                            const date = v.lastModified ? new Date(v.lastModified).toLocaleString() : '—';
                                            const isUpgrade = compareOsgiVersions(v.version, bundle.version) > 0;
                                            return (
                                                <li key={v.jcrPath} className={styles.versionItem}>
                                                    <div className={styles.versionItemInfo}>
                                                        <div className={styles.versionItemHeader}>
                                                            <Chip label={v.version} color="accent"/>
                                                            <Chip
                                                                label={isUpgrade ? t('label.bundle.versions.upgrade') : t('label.bundle.versions.downgrade')}
                                                                color={isUpgrade ? 'accent' : 'warning'}
                                                            />
                                                            <Chip label={t('label.bundle.versions.inJcr')} color="default"/>
                                                        </div>
                                                        <Typography variant="caption" className={styles.versionMeta}>
                                                            {v.fileName} &nbsp;·&nbsp; {sizeKb} &nbsp;·&nbsp; {date}
                                                        </Typography>
                                                    </div>
                                                    <Button
                                                        variant="outlined"
                                                        size="small"
                                                        color="accent"
                                                        icon={<Replay/>}
                                                        label={t('label.bundle.versions.install')}
                                                        onClick={() => handleInstallClick({source: 'jcr', version: v.version, jcrPath: v.jcrPath})}
                                                    />
                                                </li>
                                            );
                                        })}
                                    </ul>
                                </>
                            )}
                        </div>
                    );
                })()}

                {activeTab === 'bundleDeps' && (
                    <Mermaid ariaLabel={t('label.bundle.graph.bundleDeps')} onError={logGraphError}>{bundle.dependenciesGraph}</Mermaid>
                )}

                {activeTab === 'moduleDeps' && (
                    <Mermaid ariaLabel={t('label.bundle.graph.moduleDeps')} onError={logGraphError}>{bundle.moduleDependenciesGraph}</Mermaid>
                )}

                {activeTab === 'unresolvedReqs' && (
                    <UnresolvedRequirementsTab bundle={bundle}/>
                )}
            </ModalBody>

            {/* A11y A-023: aria-labelledby/describedby on downgrade confirm dialog */}
            <Modal isOpen={Boolean(confirmInstall)}
                   size="medium"
                   role="alertdialog"
                   aria-labelledby="confirm-install-title"
                   aria-describedby="confirm-install-desc"
                   onOpenChange={open => !open && setConfirmInstall(null)}
            >
                <>
                    <ModalHeader id="confirm-install-title" title={t('label.bundle.versions.confirm.title')}/>
                    <ModalBody id="confirm-install-desc" className={styles.confirmBody}>
                        <Warning color="yellow" aria-hidden="true" className={styles.confirmIcon}/>
                        <Typography variant="body">
                            {t('label.bundle.versions.confirm.message')}
                        </Typography>
                    </ModalBody>
                    <ModalFooter>
                        <Button variant="ghost"
                                size="big"
                                label={t('label.cancel')}
                                onClick={() => setConfirmInstall(null)}/>
                        <Button variant="default"
                                size="big"
                                color="danger"
                                icon={<Replay/>}
                                label={t('label.bundle.versions.confirm.proceed')}
                                onClick={() => {
                                    const target = confirmInstall;
                                    setConfirmInstall(null);
                                    executeInstall(target);
                                }}/>
                    </ModalFooter>
                </>
            </Modal>
        </>
    );
};

BundleDetails.propTypes = {
    bundle: PropTypes.object.isRequired,
    close: PropTypes.func.isRequired,
    refetch: PropTypes.func.isRequired
};

export default BundleDetails;
