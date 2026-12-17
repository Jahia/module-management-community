import React, {useId, useState} from 'react';
import * as PropTypes from 'prop-types';
import {Trans, useTranslation} from 'react-i18next';
import {Button, Close, CloudDownload, MoreVert, Reload, Typography, Upload, Visibility, Warning} from '@jahia/moonstone';
import dayjs from 'dayjs';
import {ActionMenuItem, CheckMenuItem} from './menu/MenuItems';
import {AccessibleMenu, MenuGroup} from './menu/AccessibleMenu';
import {isNonDefault, UpdateOptionsPopover} from './UpdateOptionsPopover';
import styles from './ModuleManagementCommunityApp.scss';
import menuStyles from './menu/menus.scss';
import {useMenuButton, useReturnFocus} from '../hooks/useMenuButton';

const CLUSTER_OPERATIONS = [
    {key: 'synchronize', labelKey: 'label.table.actions.sync'},
    {key: 'push', labelKey: 'label.table.actions.push'},
    {key: 'pull', labelKey: 'label.table.actions.pull'}
];

// A forced check that could not reach the store keeps the time of the previous check, or has none
const lastUpdateKey = (lastUpdateTime, storeUnreachable) => {
    if (!storeUnreachable) {
        return 'label.lastUpdate';
    }

    return lastUpdateTime ? 'label.lastUpdateStoreUnreachable' : 'label.storeUnreachable';
};

/**
 * The action bar of the modules screen: the frequent actions as buttons, and every other action in a ⋮ menu.
 */
export const ModulesActionBar = ({
    isLoading,
    isFiltered,
    isClustered,
    hasUpdates,
    lastUpdateTime,
    storeUnreachable,
    preferences,
    onPreferencesChange,
    onRefresh,
    onClearFilters,
    onUpload,
    onInstallFromStore,
    onUpdateAll,
    onExport,
    onGenerateScript,
    onCleanupJcr,
    onClusterOperation
}) => {
    const {t} = useTranslation('module-management-community');
    const menu = useMenuButton();
    const [isOptionsOpen, setIsOptionsOpen] = useState(false);
    const optionsFocus = useReturnFocus(menu.getButton);
    const lastUpdateId = useId();
    const updateAllModeId = useId();
    const noUpdateId = useId();

    // Each menu action closes the menu, which gives focus back to the ⋮ button, before it runs.
    // A dialog that the action opens then returns focus to that button when it closes.
    const fromMenu = action => () => {
        menu.close();
        action();
    };

    const openOptions = () => {
        optionsFocus.remember();
        setIsOptionsOpen(true);
    };

    const closeOptions = () => {
        setIsOptionsOpen(false);
        optionsFocus.restore();
    };

    // The button stays enabled while loading, so it keeps focus during a poll; a click then does nothing.
    const handleRefresh = () => {
        if (!isLoading) {
            onRefresh();
        }
    };

    // Update all stays focusable when no update is left, as after a live run, so the focus does not drop to the page.
    const handleUpdateAll = () => {
        if (hasUpdates) {
            onUpdateAll();
        }
    };

    const isLive = !preferences.dryRun;
    let updateAllClass;
    if (!hasUpdates) {
        updateAllClass = styles.unavailableButton;
    } else if (isLive) {
        updateAllClass = menuStyles.dangerButton;
    }

    return (
        <>
            <Button variant="ghost"
                    icon={<Reload/>}
                    label={t('label.refresh')}
                    aria-label={t('label.refreshNow')}
                    aria-describedby={lastUpdateTime || storeUnreachable ? lastUpdateId : undefined}
                    aria-busy={isLoading || undefined}
                    data-testid="refresh-btn"
                    onClick={handleRefresh}/>
            {(lastUpdateTime || storeUnreachable) && (
                <Typography variant="caption" component="span" id={lastUpdateId} className={styles.lastUpdate} data-testid="last-update" data-store-unreachable={storeUnreachable || undefined}>
                    <Trans t={t}
                           i18nKey={lastUpdateKey(lastUpdateTime, storeUnreachable)}
                           values={{date: lastUpdateTime ? dayjs(lastUpdateTime).format('DD/MM/YYYY HH:mm') : ''}}
                           tOptions={{interpolation: {escapeValue: false}}}
                           components={{time: <time dateTime={lastUpdateTime}/>}}/>
                </Typography>
            )}
            <Button variant="outlined"
                    color={isLive ? 'danger' : 'default'}
                    className={updateAllClass}
                    icon={isLive ? <Warning/> : <Visibility/>}
                    label={isLive ? t('label.updateAllLive') : t('label.updateAllDryRun')}
                    aria-describedby={hasUpdates ? updateAllModeId : `${updateAllModeId} ${noUpdateId}`}
                    aria-disabled={!hasUpdates || undefined}
                    data-testid="update-all-btn"
                    data-mode={isLive ? 'live' : 'dry-run'}
                    onClick={handleUpdateAll}/>
            <span id={updateAllModeId} className={menuStyles.srOnly}>
                {isLive ? t('label.updateAllLiveTooltip') : t('label.updateAllDryRunTooltip')}
            </span>
            <span id={noUpdateId} className={menuStyles.srOnly}>{t('label.summary.none')}</span>
            <Button variant="ghost"
                    icon={<Upload/>}
                    label={t('label.upload.module')}
                    data-testid="upload-module-btn"
                    onClick={onUpload}/>
            <Button variant="ghost"
                    icon={<CloudDownload/>}
                    label={t('label.installFromStore.menuItem')}
                    data-testid="install-from-store-btn"
                    onClick={onInstallFromStore}/>
            <Button variant="ghost"
                    icon={<Close/>}
                    label={t('label.filters.clear')}
                    isDisabled={!isFiltered}
                    data-testid="filter-clear"
                    onClick={onClearFilters}/>
            <span ref={menu.anchorRef} className={styles.menuAnchor}>
                <Button variant="ghost"
                        icon={<MoreVert/>}
                        aria-label={t('label.menu.more')}
                        title={t('label.menu.more')}
                        aria-haspopup="menu"
                        aria-expanded={menu.isOpen}
                        data-testid="more-actions-btn"
                        onKeyDown={menu.onButtonKeyDown}
                        onKeyUp={menu.onButtonKeyUp}
                        onClick={menu.toggle}/>
            </span>
            <AccessibleMenu isOpen={menu.isOpen}
                            initialFocus={menu.initialFocus}
                            anchorRef={menu.anchorRef}
                            label={t('label.menu.more')}
                            minWidth="260px"
                            data-testid="more-actions-menu"
                            onClose={menu.close}
            >
                <MenuGroup title={t('label.menu.section.updates')}>
                    <ActionMenuItem label={isNonDefault(preferences) ? t('label.menu.updateOptionsModified') : t('label.menu.updateOptions')}
                                    tabIndex={-1}
                                    data-testid="update-options-btn"
                                    onClick={fromMenu(openOptions)}/>
                    <CheckMenuItem label={t('label.autoRefresh.menu')}
                                   isChecked={preferences.autoRefresh}
                                   tabIndex={-1}
                                   data-testid="auto-refresh-toggle"
                                   onToggle={() => onPreferencesChange({...preferences, autoRefresh: !preferences.autoRefresh})}/>
                </MenuGroup>
                <MenuGroup title={t('label.menu.section.modules')}>
                    <ActionMenuItem label={t('label.export.snapshot')}
                                    tabIndex={-1}
                                    data-testid="export-snapshot-btn"
                                    onClick={fromMenu(onExport)}/>
                    <ActionMenuItem label={t('label.generateScript.menuItem')}
                                    tabIndex={-1}
                                    data-testid="generate-script-btn"
                                    onClick={fromMenu(onGenerateScript)}/>
                    <ActionMenuItem label={t('label.cleanup.jcr')}
                                    description={t('label.cleanup.jcrDescription')}
                                    tabIndex={-1}
                                    data-testid="cleanup-jcr-btn"
                                    onClick={fromMenu(onCleanupJcr)}/>
                </MenuGroup>
                {isClustered && (
                    <MenuGroup title={t('label.cluster.ops.title')}>
                        {CLUSTER_OPERATIONS.map(({key, labelKey}) => (
                            <ActionMenuItem key={key}
                                            label={t(labelKey)}
                                            tabIndex={-1}
                                            data-testid={`cluster-${key}-btn`}
                                            onClick={fromMenu(() => onClusterOperation(key))}/>
                        ))}
                    </MenuGroup>
                )}
            </AccessibleMenu>
            <UpdateOptionsPopover preferences={preferences}
                                  isOpen={isOptionsOpen}
                                  onPreferencesChange={onPreferencesChange}
                                  onClose={closeOptions}/>
        </>
    );
};

ModulesActionBar.propTypes = {
    isLoading: PropTypes.bool.isRequired,
    isFiltered: PropTypes.bool.isRequired,
    isClustered: PropTypes.bool.isRequired,
    hasUpdates: PropTypes.bool.isRequired,
    lastUpdateTime: PropTypes.string,
    storeUnreachable: PropTypes.bool,
    preferences: PropTypes.object.isRequired,
    onPreferencesChange: PropTypes.func.isRequired,
    onRefresh: PropTypes.func.isRequired,
    onClearFilters: PropTypes.func.isRequired,
    onUpload: PropTypes.func.isRequired,
    onInstallFromStore: PropTypes.func.isRequired,
    onUpdateAll: PropTypes.func.isRequired,
    onExport: PropTypes.func.isRequired,
    onGenerateScript: PropTypes.func.isRequired,
    onCleanupJcr: PropTypes.func.isRequired,
    onClusterOperation: PropTypes.func.isRequired
};
