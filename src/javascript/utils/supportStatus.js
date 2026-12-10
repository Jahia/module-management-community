/** The support statuses of the store, in the order of the Support filter and of the Support sort. */
export const SUPPORT_STATUSES = ['supported', 'community', 'labs', 'prereleased', 'legacy'];

/** The status of a module that the store does not list, or lists with no status. */
export const NO_STATUS = 'none';

/** Maps "symbolicName:status" entries to {symbolicName: status}. */
export const parseStoreStatuses = entries => Object.fromEntries((entries || [])
    .map(entry => [entry.substring(0, entry.indexOf(':')), entry.substring(entry.indexOf(':') + 1)])
    .filter(([name, status]) => name && status));

/** The label of a support status, such as "Supported" for supported. A status that the page does not know keeps its value. */
export const supportLabel = (t, status) => t(`label.support.${status}`, {defaultValue: status});

/** The known statuses first, in their order, then the others, then no status. */
const supportRank = status => {
    if (status === NO_STATUS) {
        return SUPPORT_STATUSES.length + 1;
    }

    const index = SUPPORT_STATUSES.indexOf(status);
    return index === -1 ? SUPPORT_STATUSES.length : index;
};

const compareStatuses = (a, b) => supportRank(a) - supportRank(b) || a.localeCompare(b);

/** The statuses to list in the Support filter: the known ones first, in their order, then the others, then no status. */
export const sortSupportStatuses = statuses => [...statuses].sort(compareStatuses);

/** Compares two modules by their support status. A module with no status comes last in both directions, as its cell is empty. */
export const supportComparator = order => (a, b) => {
    if ((a.support === NO_STATUS) !== (b.support === NO_STATUS)) {
        return a.support === NO_STATUS ? 1 : -1;
    }

    const ascending = compareStatuses(a.support, b.support);
    return order === 'desc' ? -ascending : ascending;
};
