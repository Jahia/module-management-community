/** The support statuses of the store, in the order of the Support filter. A module that the store does not list has none. */
export const SUPPORT_STATUSES = ['supported', 'community', 'labs', 'prereleased', 'legacy', 'none'];

/** Maps "symbolicName:status" entries to {symbolicName: status}. */
export const parseStoreStatuses = entries => Object.fromEntries((entries || [])
    .map(entry => [entry.substring(0, entry.indexOf(':')), entry.substring(entry.indexOf(':') + 1)])
    .filter(([name, status]) => name && status));

/** The label of a support status, such as "Supported" for supported. A status that the page does not know keeps its value. */
export const supportLabel = (t, status) => t(`label.support.${status}`, {defaultValue: status});

/** The statuses to list in the Support filter: the known ones first, in their order, then the others. */
export const sortSupportStatuses = statuses => [
    ...SUPPORT_STATUSES.filter(status => statuses.includes(status)),
    ...statuses.filter(status => !SUPPORT_STATUSES.includes(status)).sort()
];
