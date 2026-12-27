import React, {useRef, useState} from 'react';
import {useTranslation} from 'react-i18next';
import {Chip, Typography, Warning} from '@jahia/moonstone';
import * as PropTypes from 'prop-types';
import styles from './BundleDetails.module.scss';

const NAMESPACE_SHORT = {
    'osgi.wiring.package': 'label.bundle.unresolvedReqs.ns.package',
    'osgi.wiring.bundle': 'label.bundle.unresolvedReqs.ns.bundle',
    'osgi.wiring.host': 'label.bundle.unresolvedReqs.ns.host',
    'com.jahia.modules.dependencies': 'label.bundle.unresolvedReqs.ns.module',
    'com.jahia.services.content': 'label.bundle.unresolvedReqs.ns.nodeType'
};

const extractName = (ns, filter) => {
    if (!filter) {
        return '—';
    }

    const escaped = ns.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    const m = filter.match(new RegExp(`\\(${escaped}=([^)]+)\\)`));
    return m ? m[1] : filter;
};

const extractVersion = filter => {
    if (!filter) {
        return null;
    }

    const lower = filter.match(/version>=([^)]+)/)?.[1];
    const upper = filter.match(/!\(version>=([^)]+)\)/)?.[1];
    if (lower && upper) {
        return `[${lower}, ${upper})`;
    }

    if (lower) {
        return `≥ ${lower}`;
    }

    return null;
};

// A11y C-006: stable counter-based ID — works in React 16/17/18, avoids duplicate IDs
let reqTabIdCounter = 0;

const UnresolvedRequirementsTab = ({bundle}) => {
    const {t} = useTranslation('module-management-community');

    // Stable unique prefix for this component instance
    const uidRef = useRef(null);
    if (uidRef.current === null) {
        uidRef.current = `req-${++reqTabIdCounter}`;
    }

    const uid = uidRef.current;
    const [nsFilter, setNsFilter] = useState('');
    const [statusFilter, setStatusFilter] = useState('');
    const [reqSearch, setReqSearch] = useState('');

    const allReqsRaw = (bundle.unresolvedRequirements || []).filter(r => !r.optional);

    // Deduplicate by namespace + logical name: multiple OSGi wires can exist for the
    // same logical dependency (e.g. one com.jahia.modules.dependencies entry per package
    // imported from a Jahia module). Keep the first occurrence of each unique pair.
    const allReqs = allReqsRaw.reduce((acc, req) => {
        const key = `${req.namespace}::${extractName(req.namespace, req.filter)}`;
        if (!acc.seen.has(key)) {
            acc.seen.add(key);
            acc.list.push(req);
        }

        return acc;
    }, {seen: new Set(), list: []}).list;
    const namespaces = [...new Set(allReqs.map(r => r.namespace))].sort();
    const missing = allReqs.filter(r => !r.hasProviders);
    const conflicting = allReqs.filter(r => r.hasProviders);

    const nsLabel = ns => t(NAMESPACE_SHORT[ns] || ns.split('.').pop());

    const reqs = allReqs.filter(r => {
        if (nsFilter && r.namespace !== nsFilter) {
            return false;
        }

        if (statusFilter === 'missing' && r.hasProviders) {
            return false;
        }

        if (statusFilter === 'conflict' && !r.hasProviders) {
            return false;
        }

        if (reqSearch) {
            const name = extractName(r.namespace, r.filter);
            const search = reqSearch.toLowerCase();
            if (!name.toLowerCase().includes(search) && !(r.filter || '').toLowerCase().includes(search)) {
                return false;
            }
        }

        return true;
    });

    const hasActiveFilter = Boolean(nsFilter || statusFilter || reqSearch);

    return (
        <div className={styles.unresolvedReqsTab}>
            {/* A11y HIGH-11: banners present at mount — use polite status, not assertive alert */}
            {missing.length > 0 && (
                <div role="status" aria-live="polite" className={styles.unresolvedAlertDanger}>
                    <Warning aria-hidden="true"/>
                    <Typography variant="body">
                        {t('label.bundle.unresolvedReqs.alertMissing', {count: missing.length})}
                    </Typography>
                </div>
            )}
            {conflicting.length > 0 && (
                <div role="status" aria-live="polite" className={styles.unresolvedAlertWarning}>
                    <Warning aria-hidden="true"/>
                    <Typography variant="body">
                        {t('label.bundle.unresolvedReqs.alertConflict', {count: conflicting.length})}
                    </Typography>
                </div>
            )}

            {/* A11y B-008: all filter controls have programmatic labels with unique IDs */}
            <div className={styles.unresolvedFilterBar}>
                <label htmlFor={`${uid}-ns-filter`} className={styles.srOnly}>
                    {t('label.bundle.unresolvedReqs.filter.byType')}
                </label>
                <select
                    id={`${uid}-ns-filter`}
                    className={styles.unresolvedFilterSelect}
                    value={nsFilter}
                    onChange={e => setNsFilter(e.target.value)}
                >
                    <option value="">{t('label.bundle.unresolvedReqs.filter.allTypes')}</option>
                    {namespaces.map(ns => (
                        <option key={ns} value={ns}>{nsLabel(ns)}</option>
                    ))}
                </select>

                <label htmlFor={`${uid}-search`} className={styles.srOnly}>
                    {t('label.bundle.unresolvedReqs.filter.searchReq')}
                </label>
                <input
                    id={`${uid}-search`}
                    type="text"
                    className={styles.unresolvedFilterSearch}
                    placeholder={t('label.bundle.unresolvedReqs.filter.searchReq')}
                    value={reqSearch}
                    onChange={e => setReqSearch(e.target.value)}
                />

                <label htmlFor={`${uid}-status-filter`} className={styles.srOnly}>
                    {t('label.bundle.unresolvedReqs.filter.byStatus')}
                </label>
                <select
                    id={`${uid}-status-filter`}
                    className={styles.unresolvedFilterSelect}
                    value={statusFilter}
                    onChange={e => setStatusFilter(e.target.value)}
                >
                    <option value="">{t('label.bundle.unresolvedReqs.filter.allStatuses')}</option>
                    <option value="missing">{t('label.bundle.unresolvedReqs.status.missing')}</option>
                    <option value="conflict">{t('label.bundle.unresolvedReqs.status.conflict')}</option>
                </select>

                {hasActiveFilter && (
                    <button
                        className={styles.unresolvedFilterClear}
                        type="button"
                        onClick={() => {
                            setNsFilter('');
                            setStatusFilter('');
                            setReqSearch('');
                        }}
                    >
                        {t('label.bundle.unresolvedReqs.filter.clear')}
                    </button>
                )}

                {/* Always rendered, so a change of the count after a filter change is announced */}
                <Typography variant="caption" role="status" className={styles.unresolvedFilterCount}>
                    {t('label.bundle.unresolvedReqs.filter.showingCount', {count: reqs.length, total: allReqs.length})}
                </Typography>
            </div>

            {/* ── Table ── */}
            {reqs.length === 0 ? (
                <Typography variant="body" className={styles.emptyState}>
                    {t('label.bundle.unresolvedReqs.filter.noResults')}
                </Typography>
            ) : (
                /* A11y B-009: table with aria-label and scope="col" headers */
                <table className={styles.unresolvedTable}
                       aria-label={t('label.bundle.unresolvedReqs.tableLabel')}
                >
                    <thead>
                        <tr>
                            <th scope="col" className={styles.unresolvedThNs}>{t('label.bundle.unresolvedReqs.col.namespace')}</th>
                            <th scope="col" className={styles.unresolvedThReq}>{t('label.bundle.unresolvedReqs.col.requirement')}</th>
                            <th scope="col" className={styles.unresolvedThStatus}>{t('label.bundle.unresolvedReqs.col.status')}</th>
                        </tr>
                    </thead>
                    <tbody>
                        {reqs.map(req => {
                            const name = extractName(req.namespace, req.filter);
                            const version = extractVersion(req.filter);
                            const rowKey = `${req.namespace}::${req.filter}`;
                            return (
                                <tr key={rowKey} className={styles.unresolvedRow}>
                                    <td className={styles.unresolvedCellNs}>
                                        <Chip label={nsLabel(req.namespace)} color="default"/>
                                        <span className={styles.srOnly}>{` (${req.namespace})`}</span>
                                    </td>
                                    <td className={styles.unresolvedCellReq}>
                                        <div className={styles.unresolvedReqContent}>
                                            <span className={styles.unresolvedReqName}>{name}</span>
                                            {version && (
                                                <span className={styles.unresolvedReqVersion}>{version}</span>
                                            )}
                                            <code className={styles.unresolvedFilter}>{req.filter}</code>
                                        </div>
                                    </td>
                                    {/* The banners above the filters explain both statuses on screen */}
                                    <td className={styles.unresolvedCellStatus}>
                                        <Chip label={req.hasProviders ?
                                                  t('label.bundle.unresolvedReqs.status.conflict') :
                                                  t('label.bundle.unresolvedReqs.status.missing')}
                                              color={req.hasProviders ? 'warning' : 'danger'}/>
                                        <span className={styles.srOnly}>
                                            {` ${req.hasProviders ?
                                                t('label.bundle.unresolvedReqs.status.conflictHint') :
                                                t('label.bundle.unresolvedReqs.status.missingHint')}`}
                                        </span>
                                    </td>
                                </tr>
                            );
                        })}
                    </tbody>
                </table>
            )}
        </div>
    );
};

UnresolvedRequirementsTab.propTypes = {
    bundle: PropTypes.object.isRequired
};

export default UnresolvedRequirementsTab;

