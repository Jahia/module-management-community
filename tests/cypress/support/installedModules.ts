/**
 * Reads the installed versions of a bundle through GraphQL, and waits until they reach a state.
 *
 * A deployment answers before the bundle has started: right after a "deployed successfully"
 * answer the bundle can still be INSTALLED or RESOLVED. The admin shell also reloads its page when
 * the set of bundles changes, which can cut off a GraphQL request in flight, so one read can come
 * back empty. `.should()` cannot re-run the query, so the read is repeated until the entries equal
 * the expected ones, and that repeated read is the assertion.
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

/** Re-reads the installed entries of a bundle until they equal `expected`; fails after WAIT_TIMEOUT */
export const waitForInstalledVersions = (symbolicName: string, expected: string[]): Cypress.Chainable<string[]> =>
    cy.waitUntil(() => installedVersions(symbolicName).then(versions => (Cypress._.isEqual(versions, expected) ? versions : false)), {
        timeout: WAIT_TIMEOUT,
        interval: WAIT_INTERVAL,
        errorMsg: `${symbolicName} did not reach ${JSON.stringify(expected)} within ${WAIT_TIMEOUT} ms`
    });
