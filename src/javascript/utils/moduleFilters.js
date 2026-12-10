/** Module types that are "Jahia modules" as opposed to plain OSGi bundles. */
export const JAHIA_MODULE_TYPES = ['module', 'system', 'templatesSet'];

export const BUNDLE_TYPES = [...JAHIA_MODULE_TYPES, 'bundle'];

export const DEFAULT_FILTERS = {name: '', types: JAHIA_MODULE_TYPES, states: [], supports: [], updatesOnly: false, jumps: []};

// The installedModules field gives the state as the int of Bundle.getState(), and the bundle field gives its name.
const OSGI_STATE_NAMES = {1: 'UNINSTALLED', 2: 'INSTALLED', 4: 'RESOLVED', 8: 'STARTING', 16: 'STOPPING', 32: 'ACTIVE'};

export const toStateName = state => OSGI_STATE_NAMES[state] || state;

const sameValues = (a, b) => a.length === b.length && a.every(value => b.includes(value));

export const isDefaultFilters = filters =>
    filters.name === DEFAULT_FILTERS.name &&
    sameValues(filters.types, DEFAULT_FILTERS.types) &&
    filters.states.length === 0 &&
    filters.supports.length === 0 &&
    !filters.updatesOnly &&
    filters.jumps.length === 0;

/**
 * Predicate factory for the installed-modules table. An empty list of states or of support statuses keeps every module,
 * and an empty list of types keeps none: the user unchecked every type.
 * Every type checked keeps every module, a type that no checkbox lists included.
 * A module with an update, or with a dependency that has one, passes the updates filter.
 * An empty list of jumps keeps every module, and a jump keeps the modules whose own update is of that kind.
 */
export const buildModuleFilter = ({filters, hasUpdate}) => {
    const needle = filters.name.trim().toLowerCase();
    const allTypes = BUNDLE_TYPES.every(type => filters.types.includes(type));
    return module => (needle === '' || module.name.toLowerCase().includes(needle)) &&
        (allTypes || filters.types.includes(module.type)) &&
        (filters.states.length === 0 || filters.states.includes(module.state)) &&
        (filters.supports.length === 0 || filters.supports.includes(module.support)) &&
        (!filters.updatesOnly || hasUpdate(module.name)) &&
        (filters.jumps.length === 0 || filters.jumps.includes(module.jump));
};
