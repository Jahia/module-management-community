/**
 * Reads the installed versions of a bundle through GraphQL, and waits until they reach a state.
 *
 * A deployment answers before the bundle has started: right after a "deployed successfully"
 * answer the bundle can still be INSTALLED or RESOLVED. A single read can therefore see an
 * intermediate state, and `.should()` cannot re-run the GraphQL query. So the read is repeated
 * until the entries equal the expected ones, or the time is up.
 */

/** OSGi Bundle.ACTIVE, as installedModules reports it after the version */
export const BUNDLE_ACTIVE = 32;

const WAIT_TIMEOUT = 60000;
const WAIT_INTERVAL = 2000;

/** Installed "version:state" entries of a bundle, e.g. "1.0.0:32" */
export const installedVersions = (symbolicName: string): Cypress.Chainable<string[]> =>
    cy.apollo({queryFile: 'graphql/query/getInstalledModules.graphql'})
        .then(response => ((response?.data?.admin?.modulesManagement?.installedModules ?? []) as string[])
            .filter(entry => entry.startsWith(`${symbolicName}/`))
            .map(entry => entry.substring(symbolicName.length + 1)));

/** Re-reads the installed entries of a bundle until they equal `expected`, then asserts them */
export const waitForInstalledVersions = (symbolicName: string, expected: string[]): Cypress.Chainable<string[]> => {
    const deadline = Date.now() + WAIT_TIMEOUT;
    const read = (): Cypress.Chainable<string[]> => installedVersions(symbolicName).then(versions => {
        if (Cypress._.isEqual(versions, expected) || Date.now() > deadline) {
            return cy.wrap(versions, {log: false});
        }

        return cy.wait(WAIT_INTERVAL, {log: false}).then(read);
    });
    return read().should('deep.equal', expected);
};
