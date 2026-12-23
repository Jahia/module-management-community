import React, {createContext, useContext, useEffect} from 'react';
import {useTranslation} from 'react-i18next';
import {Chip, Loader, Typography} from '@jahia/moonstone';
import * as PropTypes from 'prop-types';
import {dependentUpdatesOf, useBundleRow} from '../hooks/useBundleRow';
import {stateLabel, stateTone, typeLabel} from '../utils/moduleStates';
import {UPDATE_JUMPS} from '../utils/updateJump';
import {NO_STATUS, supportLabel} from '../utils/supportStatus';
import ClusterDeploymentStatus from './ClusterDeploymentStatus';
import RowActions from './RowActions';
import StatusDot from './StatusDot';
import styles from './ModuleManagementCommunityApp.module.scss';

const moduleShape = PropTypes.shape({
    name: PropTypes.string.isRequired,
    version: PropTypes.string.isRequired,
    state: PropTypes.string,
    type: PropTypes.string,
    support: PropTypes.string,
    available: PropTypes.string,
    jump: PropTypes.oneOf([...UPDATE_JUMPS, null])
});

/**
 * What the cells read that changes while the page runs: the updates, the cluster mode and the handlers.
 * The cells read it here and not from the columns, so a new value renders the cells again without
 * mounting them again, and an open ⋮ menu of a row stays open during a refetch.
 */
export const ModuleColumnsContext = createContext({
    updates: [],
    isClustered: false,
    onDependentUpdates: () => {},
    onUpdate: () => {},
    refreshAllModules: () => {}
});

const NameCell = ({module}) => {
    const {bundle} = useBundleRow(module);
    return (
        <Typography variant="body" className={styles.moduleName} title={module.name}>
            {module.name}
            {bundle && <Typography component="span" variant="caption" className={styles.bundleId}> [{bundle.bundleId}]</Typography>}
        </Typography>
    );
};

NameCell.propTypes = {module: moduleShape.isRequired};

const AvailableCell = ({module}) => {
    const {t} = useTranslation('module-management-community');
    const {updates} = useContext(ModuleColumnsContext);
    const {bundle} = useBundleRow(module);
    const dependents = dependentUpdatesOf(bundle, updates);
    // A major update may break a site: its chip takes the warning color
    const jumpTone = module.jump === 'major' ? 'warning' : 'default';
    return (
        <div className={styles.badges}>
            {module.available && <Chip label={module.available} color="accent"/>}
            {module.jump && (
                <Chip label={t(`label.updateJump.${module.jump}`)}
                      color={jumpTone}
                      data-testid="update-jump"
                      data-jump={module.jump}
                      data-tone={jumpTone}/>
            )}
            {dependents.length > 0 && (
                <Chip label={t('label.table.cells.dependent', {modules: dependents.join(', '), interpolation: {escapeValue: false}})} color="accent"/>
            )}
        </div>
    );
};

AvailableCell.propTypes = {module: moduleShape.isRequired};

const StateCell = ({module}) => {
    const {t} = useTranslation('module-management-community');
    const {isClustered} = useContext(ModuleColumnsContext);
    const {bundle} = useBundleRow(module);
    const clusterState = isClustered ? bundle?.clusterState : undefined;
    // The cluster state shows only when it differs from the state of this node.
    return (
        <div className={styles.states}>
            <StatusDot tone={stateTone(module.state)}>{stateLabel(t, module.state)}</StatusDot>
            {clusterState && clusterState !== 'UNKNOWN' && clusterState !== module.state && (
                <StatusDot tone={stateTone(clusterState)}>
                    <span className={styles.srOnly}>{t('label.table.cells.clusterStatePrefix')} </span>
                    {stateLabel(t, clusterState)}
                </StatusDot>
            )}
            {clusterState === 'UNKNOWN' && (
                <>
                    <Chip label={t('label.cluster.state.not.sync.short')}
                          color="accent"
                          title={t('label.cluster.state.not.sync.long')}/>
                    <span className={styles.srOnly}>{t('label.cluster.state.not.sync.long')}</span>
                </>
            )}
        </div>
    );
};

StateCell.propTypes = {module: moduleShape.isRequired};

const ClusterNodesCell = ({module}) => {
    const {bundle, loading} = useBundleRow(module);
    if (!bundle) {
        // The table carries aria-busy and the page has one status message, so the Loader of a cell stays silent.
        return loading ? <Loader size="small" role="presentation" aria-hidden="true"/> : null;
    }

    return (
        <ClusterDeploymentStatus clusterDeployment={bundle.clusterDeployment}
                                 bundleKey={`${bundle.symbolicName}/${bundle.version}`}/>
    );
};

ClusterNodesCell.propTypes = {module: moduleShape.isRequired};

const ActionsCell = ({module}) => {
    const {t} = useTranslation('module-management-community');
    const {updates, onDependentUpdates, onUpdate, refreshAllModules} = useContext(ModuleColumnsContext);
    const {bundle, error, loading, refetch} = useBundleRow(module);

    // The parent needs the dependent updates of a row for the updates filter and for Update all.
    // An empty list is reported too, so a row leaves the map once its dependency is updated.
    useEffect(() => {
        if (bundle) {
            onDependentUpdates(bundle.symbolicName, dependentUpdatesOf(bundle, updates));
        }
    }, [bundle, updates, onDependentUpdates]);

    if (error) {
        return <Typography variant="caption">{t('label.errors.loadingModuleData')}</Typography>;
    }

    if (!bundle) {
        return loading ? <Loader size="small" role="presentation" aria-hidden="true"/> : null;
    }

    return (
        <RowActions bundle={bundle}
                    state={module.state}
                    refetch={refetch}
                    refreshAllModules={refreshAllModules}
                    hasUpdateAvailable={Boolean(module.available)}
                    onUpdate={onUpdate}/>
    );
};

ActionsCell.propTypes = {module: moduleShape.isRequired};

/**
 * The label of a sortable column header: a button, as the DataTable header cell answers only a mouse click.
 * Its name gives the column, the sort state and what a press does; the header cell carries aria-sort.
 */
const SortButton = ({columnKey, label, sortBy, sortDirection, onSort}) => {
    const {t} = useTranslation('module-management-community');
    const isActive = sortBy === columnKey;
    const next = isActive && sortDirection === 'ascending' ? 'descending' : 'ascending';
    const name = t(isActive ? `label.table.sort.${sortDirection}` : 'label.table.sort.none', {
        column: label,
        interpolation: {escapeValue: false}
    });
    return (
        <button type="button"
                className={styles.sortButton}
                aria-label={name}
                data-testid="sort-button"
                data-column={columnKey}
                onClick={event => {
                    // The header cell would toggle the sort a second time.
                    event.stopPropagation();
                    onSort(columnKey, next);
                }}
        >
            {label}
        </button>
    );
};

SortButton.propTypes = {
    columnKey: PropTypes.string.isRequired,
    label: PropTypes.string.isRequired,
    sortBy: PropTypes.string.isRequired,
    sortDirection: PropTypes.oneOf(['ascending', 'descending']).isRequired,
    onSort: PropTypes.func.isRequired
};

/** The support status that the store gives a module. A module that the store does not list, or lists with no status, has an empty cell. */
const SupportCell = ({module}) => {
    const {t} = useTranslation('module-management-community');
    if (module.support === NO_STATUS) {
        return null;
    }

    return <Chip label={supportLabel(t, module.support)} data-testid="support-status" data-support={module.support}/>;
};

SupportCell.propTypes = {module: moduleShape.isRequired};

const TypeCell = ({value}) => {
    const {t} = useTranslation('module-management-community');
    return <Typography variant="body">{typeLabel(t, value)}</Typography>;
};

TypeCell.propTypes = {value: PropTypes.string};

// The DataTable may render a cell function as a component, so each one is defined once: a new
// function at each render would be a new component type, and React would mount the cell again.
const renderName = cell => <NameCell module={cell.data}/>;
const renderType = cell => <TypeCell value={cell.value}/>;
const renderSupport = cell => <SupportCell module={cell.data}/>;
const renderVersion = cell => <Typography variant="body">{cell.value}</Typography>;
const renderAvailable = cell => <AvailableCell module={cell.data}/>;
const renderState = cell => <StateCell module={cell.data}/>;
const renderClusterNodes = cell => <ClusterNodesCell module={cell.data}/>;
const renderActions = cell => <ActionsCell module={cell.data}/>;

/** The DataTable columns of the modules table. The Support, Available and Cluster columns show only when they hold data. */
export const buildModuleColumns = ({t, hasUpdates, isClustered, hasSupport, sort}) => [
    {
        key: 'name',
        label: t('label.table.cells.name'),
        isSortable: true,
        render: renderName
    },
    {
        key: 'type',
        label: t('label.table.cells.type'),
        isSortable: true,
        width: '140px',
        render: renderType
    },
    hasSupport && {
        key: 'support',
        label: t('label.table.cells.support'),
        isSortable: true,
        width: '140px',
        render: renderSupport
    },
    {
        key: 'version',
        label: t('label.table.cells.version'),
        isSortable: true,
        width: '180px',
        render: renderVersion
    },
    hasUpdates && {
        key: 'available',
        label: t('label.table.cells.available'),
        isSortable: true,
        width: '240px',
        render: renderAvailable
    },
    {
        key: 'state',
        label: isClustered ? t('label.table.cells.clusterstate') : t('label.table.cells.state'),
        isSortable: true,
        width: '200px',
        render: renderState
    },
    isClustered && {
        key: 'clusterNodes',
        label: t('label.table.cells.cluster.nodes.state'),
        width: '300px',
        isScrollable: true,
        render: renderClusterNodes
    },
    {
        key: 'actions',
        label: t('label.table.actions.title'),
        width: '240px',
        align: 'right',
        render: renderActions
    }
].filter(Boolean).map(column => (column.isSortable ? {
    ...column,
    label: <SortButton columnKey={column.key} label={column.label} {...sort}/>
} : column));
