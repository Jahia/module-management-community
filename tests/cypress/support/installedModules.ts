/**
 * Reads the installed versions of a bundle through GraphQL, and waits until they reach a state.
 *
 * A deployment answers before the bundle has started: right after a "deployed successfully"
 * answer the bundle can still be INSTALLED or RESOLVED, so the read is repeated until the entries
 * equal the expected ones. The admin shell also reloads its page when the set of bundles changes:
 * a cy.apollo() request sent from the page at that moment never resolves and fails the test. So
 * the state is read with cy.request(), which Cypress sends from its own process, not the page.
 */

/** OSGi Bundle.ACTIVE, as installedModules reports it after the version */
export const BUNDLE_ACTIVE = 32;

const WAIT_TIMEOUT = 60000;
const WAIT_INTERVAL = 2000;

/** Sends a GraphQL query as root from the Cypress process */
const rootQuery = (fixture: string, variables: Record<string, unknown> = {}) =>
    cy.fixture(fixture).then(query => cy.request({
        method: 'POST',
        url: '/modules/graphql',
        auth: {user: 'root', pass: Cypress.env('SUPER_USER_PASSWORD')},
        // The GraphQL API scope applies to requests whose Origin names the server, as the page's own do
        headers: {Origin: new URL(Cypress.config('baseUrl')).origin},
        body: {query, variables},
        log: false
    }));

/** Installed "version:state" entries of a bundle, e.g. "1.0.0:32" */
export const installedVersions = (symbolicName: string): Cypress.Chainable<string[]> =>
    rootQuery('graphql/query/getInstalledModules.graphql').then(response => {
        expect(response.body?.errors, 'GraphQL errors').to.be.undefined;
        return (response.body?.data?.admin?.modulesManagement?.installedModules ?? []) as string[];
    }).then(entries => entries
        .filter(entry => entry.startsWith(`${symbolicName}/`))
        .map(entry => entry.substring(symbolicName.length + 1)));

/** Re-reads the installed entries of a bundle until they equal `expected`; fails after WAIT_TIMEOUT */
export const waitForInstalledVersions = (symbolicName: string, expected: string[]): Cypress.Chainable<string[]> =>
    cy.waitUntil(() => installedVersions(symbolicName).then(versions => (Cypress._.isEqual(versions, expected) ? versions : false)), {
        timeout: WAIT_TIMEOUT,
        interval: WAIT_INTERVAL,
        errorMsg: `${symbolicName} did not reach ${JSON.stringify(expected)} within ${WAIT_TIMEOUT} ms`
    });

/** The value of one manifest header of an installed bundle version, null when absent */
export const manifestHeader = (symbolicName: string, version: string, header: string): Cypress.Chainable<string | null> =>
    rootQuery('graphql/query/getBundleManifest.graphql', {name: symbolicName, version, keys: [header]}).then(response => {
        expect(response.body?.errors, 'GraphQL errors').to.be.undefined;
        const headers = (response.body?.data?.admin?.modulesManagement?.bundle?.manifest ?? []) as {key: string; value: string}[];
        return headers.find(entry => entry.key === header)?.value ?? null;
    });

/** Re-reads a manifest header until it equals `expected`; fails after WAIT_TIMEOUT */
export const waitForManifestHeader = (symbolicName: string, version: string, header: string, expected: string): Cypress.Chainable<string> =>
    cy.waitUntil(() => manifestHeader(symbolicName, version, header).then(value => (value === expected ? value : false)), {
        timeout: WAIT_TIMEOUT,
        interval: WAIT_INTERVAL,
        errorMsg: `${header} of ${symbolicName} ${version} did not become ${expected} within ${WAIT_TIMEOUT} ms`
    });
