/** The kinds of update in the order the page lists them, from the one that may break the most to the least. */
export const UPDATE_JUMPS = ['major', 'minor', 'patch'];

/** The kind of update that a change of each number of a version gives, by the position of the number. */
const JUMP_BY_POSITION = ['major', 'minor', 'patch'];

// An OSGi version writes its qualifier after a dot, a Maven version after a dash: both keep the numbers in front.
const VERSION_NUMBERS = /^(\d+)(?:\.(\d+))?(?:\.(\d+))?/;

const numbersOf = version => {
    const match = VERSION_NUMBERS.exec(version || '');
    return match ? [1, 2, 3].map(index => Number(match[index] || 0)) : null;
};

/**
 * The kind of update from the installed version to the available one: the first of major, minor and patch that
 * changes. Null when a version has no number in front, or when the numbers do not go up, as from 1.2.0-SNAPSHOT to 1.2.0.
 */
export const updateJump = (installed, available) => {
    const from = numbersOf(installed);
    const to = numbersOf(available);
    if (!from || !to) {
        return null;
    }

    const index = from.findIndex((number, position) => number !== to[position]);
    return index >= 0 && to[index] > from[index] ? JUMP_BY_POSITION[index] : null;
};
