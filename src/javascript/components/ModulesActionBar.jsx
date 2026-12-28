import React, {useId, useState} from 'react';
import * as PropTypes from 'prop-types';
import {Trans, useTranslation} from 'react-i18next';
import {Button, Close, CloudDownload, MoreVert, Reload, Typography, Upload, Visibility, Warning} from '@jahia/moonstone';
import dayjs from 'dayjs';
import {ActionMenuItem, CheckMenuItem} from './menu/MenuItems';
import {AccessibleMenu, MenuGroup} from './menu/AccessibleMenu';
import {isNonDefault, UpdateOptionsPopover} from './UpdateOptionsPopover';
import {ForceUpdateAllDialog} from './ForceUpdateAllDialog';
import {ScheduledUpdatesDialog} from './ScheduledUpdatesDialog';
import styles from './ModuleManagementCommunityApp.module.scss';
import menuStyles from './menu/menus.module.scss';
import {useMenuButton, useReturnFocus} from '../hooks/useMenuButton';

const CLUSTER_OPERATIONS = [
    {key: 'synchronize', labelKey: 'label.table.actions.sync'},
    {key: 'push', labelKey: 'label.table.actions.push'},
    {key: 'pull', labelKey: 'label.table.actions.pull'}
];

// A check that could not reach the store keeps the time of the previous check, or has none, and shows no update
// once the store is down for too long
const lastUpdateKey = (lastUpdateTime, storeUnreachable, storeUnreachableTooLong) => {
    if (storeUnreachableTooLong) {
        return 'label.storeUnreachableTooLong';
    }

    if (!storeUnreachable) {
        return 'label.lastUpdate';
    }

    return lastUpdateTime ? 'label.lastUpdateStoreUnreachable' : 'label.storeUnreachable';
};

/**
 * The time of the last store check, or why there is none.
 */
const LastUpdate = ({id, lastUpdateTime, isStoreUnreachable, isStoreUnreachableTooLong}) => {
    const {t} = useTranslation('module-management-community');
    return (
        <Typography variant="caption" component="span" id={id} className={styles.lastUpdate} data-testid="last-update" data-store-unreachable={isStoreUnreachable || undefined} data-store-unreachable-too-long={isStoreUnreachableTooLong || undefined}>
            <Trans t={t}
                   i18nKey={lastUpdateKey(lastUpdateTime, isStoreUnreachable, isStoreUnreachableTooLong)}
                   values={{date: lastUpdateTime ? dayjs(lastUpdateTime).format('DD/MM/YYYY HH:mm') : ''}}
                   tOptions={{interpolation: {escapeValue: false}}}
                   components={{time: <time dateTime={lastUpdateTime}/>}}/>
        </Typography>
    );
};

LastUpdate.propTypes = {
    id: PropTypes.string.isRequired,
    lastUpdateTime: PropTypes.string,
    isStoreUnreachable: PropTypes.bool,
    isStoreUnreachableTooLong: PropTypes.bool
};

const updateAllClassName = (isUnavailable, isLive) => {
    if (isUnavailable) {
        return styles.unavailableButton;
    }

    return isLive ? menuStyles.dangerButton : undefined;
};

/**
 * The Update all button, with the hidden texts that describe its mode, why it has nothing to update and the limit.
 */
const UpdateAllButton = ({isLive, hasUpdates, updateLimit, modeDescription, onUpdateAll}) => {
    const {t} = useTranslation('module-management-community');
    const updateAllModeId = useId();
    const noUpdateId = useId();
    const limitId = useId();

    // Above the limit, a live run is refused and says why; a dry run runs, and says that the real run will not
    const limitRefusal = updateLimit && isLive && t('label.updateAllLimit.refused', {count: updateLimit.count, limit: updateLimit.limit});
    const limitDryRun = updateLimit && !isLive && t('label.updateAllLimit.dryRunOnly', {count: updateLimit.count, limit: updateLimit.limit});
    const limitText = limitRefusal || limitDryRun;
    const isUpdateAllUnavailable = !hasUpdates || Boolean(limitRefusal);

    // Update all stays focusable when it cannot run, as after a live run, so the focus does not drop to the page.
    const handleUpdateAll = () => {
        if (!isUpdateAllUnavailable) {
            onUpdateAll();
        }
    };

    const liveProps = isLive ? {
        color: 'danger',
        icon: <Warning/>,
        label: t('label.updateAllLive'),
        'data-mode': 'live'
    } : {
        color: 'default',
        icon: <Visibility/>,
        label: t('label.updateAllDryRun'),
        'data-mode': 'dry-run'
    };

    const updateAllDescription = [updateAllModeId, hasUpdates ? undefined : noUpdateId, limitText ? limitId : undefined]
        .filter(Boolean)
        .join(' ');

    return (
        <>
            <Button variant="outlined"
                    {...liveProps}
                    className={updateAllClassName(isUpdateAllUnavailable, isLive)}
                    aria-describedby={updateAllDescription}
                    aria-disabled={isUpdateAllUnavailable || undefined}
                    data-testid="update-all-btn"
                    onClick={handleUpdateAll}/>
            <span id={updateAllModeId} className={menuStyles.srOnly}>{modeDescription}</span>
            <span id={noUpdateId} className={menuStyles.srOnly}>{t('label.summary.none')}</span>
            <span id={limitId} className={menuStyles.srOnly} data-testid="update-all-limit">{limitText || ''}</span>
        </>
    );
};

UpdateAllButton.propTypes = {
    isLive: PropTypes.bool.isRequired,
    hasUpdates: PropTypes.bool.isRequired,
    updateLimit: PropTypes.shape({
        count: PropTypes.number.isRequired,
        limit: PropTypes.number.isRequired
    }),
    modeDescription: PropTypes.string.isRequired,
    onUpdateAll: PropTypes.func.isRequired
};

/**
 * The action bar of the modules screen: the frequent actions as buttons, and every other action in a ⋮ menu.
 */
export const ModulesActionBar = ({
    isLoading,
    isFiltered,
    isClustered,
    hasUpdates,
    updateLimit,
    lastUpdateTime,
    isStoreUnreachable,
    isStoreUnreachableTooLong,
    preferences,
    onPreferencesChange,
    onRefresh,
    onClearFilters,
    onUpload,
    onInstallFromStore,
    onUpdateAll,
    onForceUpdateAll,
    onExport,
    onGenerateScript,
    onCleanupJcr,
    onClusterOperation
}) => {
    const {t} = useTranslation('module-management-community');
    const menu = useMenuButton();
    const [isOptionsOpen, setIsOptionsOpen] = useState(false);
    const optionsFocus = useReturnFocus(menu.getButton);
    const [isForceOpen, setIsForceOpen] = useState(false);
    const forceFocus = useReturnFocus(menu.getButton);
    const [isScheduleOpen, setIsScheduleOpen] = useState(false);
    const scheduleFocus = useReturnFocus(menu.getButton);
    const lastUpdateId = useId();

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

    const openSchedule = () => {
        scheduleFocus.remember();
        setIsScheduleOpen(true);
    };

    const closeSchedule = () => {
        setIsScheduleOpen(false);
        scheduleFocus.restore();
    };

    const openForce = () => {
        forceFocus.remember();
        setIsForceOpen(true);
    };

    const cancelForce = () => {
        setIsForceOpen(false);
        forceFocus.restore();
    };

    const confirmForce = () => {
        setIsForceOpen(false);
        forceFocus.restore();
        onForceUpdateAll();
    };

    const isLive = !preferences.dryRun;
    const liveProps = isLive ? {
        updateMode: t('label.updateAllBadgeLive'),
        modeDescription: t('label.updateAllLiveTooltip')
    } : {
        updateMode: t('label.updateAllBadgeDry'),
        modeDescription: t('label.updateAllDryRunTooltip')
    };
    const {updateMode, modeDescription} = liveProps;
    const hasLastUpdate = Boolean(lastUpdateTime || isStoreUnreachable);

    return (
        <>
            <Button variant="ghost"
                    icon={<Reload/>}
                    label={t('label.refresh')}
                    aria-label={t('label.refreshNow')}
                    aria-describedby={hasLastUpdate ? lastUpdateId : undefined}
                    aria-busy={isLoading || undefined}
                    data-testid="refresh-btn"
                    onClick={onRefresh}/>
            {hasLastUpdate && (
                <LastUpdate id={lastUpdateId}
                            lastUpdateTime={lastUpdateTime}
                            isStoreUnreachable={isStoreUnreachable}
                            isStoreUnreachableTooLong={isStoreUnreachableTooLong}/>
            )}
            <UpdateAllButton isLive={isLive}
                             hasUpdates={hasUpdates}
                             updateLimit={updateLimit}
                             modeDescription={modeDescription}
                             onUpdateAll={onUpdateAll}/>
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
                    {updateLimit?.canForce && (
                        <ActionMenuItem isDescriptionHidden
                                        label={`${t('label.updateAllForce')} (${updateMode})`}
                                        description={modeDescription}
                                        tabIndex={-1}
                                        data-testid="force-update-all-btn"
                                        onClick={fromMenu(openForce)}/>
                    )}
                    <ActionMenuItem label={isNonDefault(preferences) ? t('label.menu.updateOptionsModified') : t('label.menu.updateOptions')}
                                    tabIndex={-1}
                                    data-testid="update-options-btn"
                                    onClick={fromMenu(openOptions)}/>
                    <CheckMenuItem label={t('label.autoRefresh.menu')}
                                   isChecked={preferences.autoRefresh}
                                   tabIndex={-1}
                                   data-testid="auto-refresh-toggle"
                                   onToggle={() => onPreferencesChange({...preferences, autoRefresh: !preferences.autoRefresh})}/>
                    <ActionMenuItem label={t('label.scheduledUpdates.menuItem')}
                                    tabIndex={-1}
                                    data-testid="scheduled-updates-btn"
                                    onClick={fromMenu(openSchedule)}/>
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
            <ScheduledUpdatesDialog isOpen={isScheduleOpen} onClose={closeSchedule}/>
            {updateLimit?.canForce && (
                <ForceUpdateAllDialog isOpen={isForceOpen}
                                      count={updateLimit.count}
                                      limit={updateLimit.limit}
                                      isDryRun={preferences.dryRun}
                                      onCancel={cancelForce}
                                      onConfirm={confirmForce}/>
            )}
        </>
    );
};

ModulesActionBar.propTypes = {
    isLoading: PropTypes.bool.isRequired,
    isFiltered: PropTypes.bool.isRequired,
    isClustered: PropTypes.bool.isRequired,
    hasUpdates: PropTypes.bool.isRequired,
    // Set when more modules have an update than Update all accepts
    updateLimit: PropTypes.shape({
        count: PropTypes.number.isRequired,
        limit: PropTypes.number.isRequired,
        canForce: PropTypes.bool.isRequired
    }),
    lastUpdateTime: PropTypes.string,
    isStoreUnreachable: PropTypes.bool,
    isStoreUnreachableTooLong: PropTypes.bool,
    preferences: PropTypes.object.isRequired,
    onPreferencesChange: PropTypes.func.isRequired,
    onRefresh: PropTypes.func.isRequired,
    onClearFilters: PropTypes.func.isRequired,
    onUpload: PropTypes.func.isRequired,
    onInstallFromStore: PropTypes.func.isRequired,
    onUpdateAll: PropTypes.func.isRequired,
    onForceUpdateAll: PropTypes.func.isRequired,
    onExport: PropTypes.func.isRequired,
    onGenerateScript: PropTypes.func.isRequired,
    onCleanupJcr: PropTypes.func.isRequired,
    onClusterOperation: PropTypes.func.isRequired
};
