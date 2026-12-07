/**
 * End-to-end tests for the update summary and the kind of each update:
 *
 *  - The summary above the filters counts the installed modules that have an update, and each kind of update.
 *  - The Available version column names the kind of an update: major, minor or patch.
 *  - A kind of update in the summary, or in the Updates filter, keeps the modules with that kind of update.
 *
 * The store decides which updates exist, so each test rewrites the answer of the AvailableUpdates query with
 * updates of the installed modules that it chose.
 */

describe('Module Management Community — update summary', () => {
    const adminPath = '/jahia/administration/module-management-community';
    const root = '#module-management-community-root';
    const testBundle = 'module-management-community';
    const nameFilterPlaceholder = 'Filter by bundle symbolic name';

    type Installed = {name: string, version: string};
    type Update = Installed & {available: string};

    const visitPage = () => {
        cy.login();
        cy.visit(adminPath);
        cy.get(root, {timeout: 10000}).should('be.visible');
    };

    const filterByName = (name: string) => {
        cy.get(`input[placeholder="${nameFilterPlaceholder}"]`).clear();
        cy.get(`input[placeholder="${nameFilterPlaceholder}"]`).type(name);
    };

    const rows = () => cy.get('[data-testid="modules-table"] tbody tr', {timeout: 15000});

    /** The modules of type "module" that have one installed version, whose version starts with three numbers */
    const installedModules = (): Cypress.Chainable<Installed[]> =>
        cy.fixture('graphql/query/getInstalledModules.graphql').then(query => cy.request({
            method: 'POST',
            url: '/modules/graphql',
            auth: {user: 'root', pass: Cypress.env('SUPER_USER_PASSWORD')},
            // The GraphQL API scope applies to requests whose Origin names the server, as the page's own do
            headers: {Origin: new URL(Cypress.config('baseUrl')).origin},
            body: {query},
            log: false
        })).then(response => {
            const modulesManagement = response.body?.data?.admin?.modulesManagement;
            const types = new Map((modulesManagement?.installedBundleTypes ?? [])
                .map((entry: string) => entry.split(':') as [string, string]));
            const installed: Installed[] = (modulesManagement?.installedModules ?? []).map((entry: string) => ({
                name: entry.substring(0, entry.indexOf('/')),
                version: entry.substring(entry.indexOf('/') + 1, entry.indexOf(':'))
            }));
            return installed.filter(module => types.get(module.name) === 'module' &&
                /^\d+\.\d+\.\d+/.test(module.version) &&
                installed.filter(other => other.name === module.name).length === 1);
        });

    const numbersOf = (version: string) => version.match(/^(\d+)\.(\d+)\.(\d+)/).slice(1, 4).map(Number);

    /** The version after the installed one, for a major, minor or patch update */
    const nextVersion = (version: string, jump: 'major' | 'minor' | 'patch') => {
        const [major, minor, patch] = numbersOf(version);
        return {
            major: `${major + 1}.0.0`,
            minor: `${major}.${minor + 1}.0`,
            patch: `${major}.${minor}.${patch + 1}`
        }[jump];
    };

    /** Answers the AvailableUpdates query of the page with these updates, as "name/version:available" entries */
    const withUpdates = (updates: () => Update[]) => {
        cy.intercept('POST', '**/modules/graphql', req => {
            const operations = Array.isArray(req.body) ? req.body : [req.body];
            const index = operations.findIndex(operation => operation?.operationName === 'AvailableUpdates');
            if (index >= 0) {
                req.alias = 'AvailableUpdatesResult';
                req.continue(res => {
                    const result = Array.isArray(res.body) ? res.body[index] : res.body;
                    if (result?.data) {
                        result.data.admin.modulesManagement.availableUpdates = updates()
                            .map(update => `${update.name}/${update.version}:${update.available}`);
                    }
                });
            }
        });
    };

    let major: Update;
    let minor: Update;
    let patch: Update;
    let unknown: Update;

    before(() => {
        installedModules().then(modules => {
            const self = modules.find(module => module.name === testBundle);
            const others = modules.filter(module => module.name !== testBundle);
            expect(self, `${testBundle} installed once`).to.exist;
            expect(others.length, 'other modules installed once').to.be.at.least(3);
            major = {...self, available: nextVersion(self.version, 'major')};
            minor = {...others[0], available: nextVersion(others[0].version, 'minor')};
            patch = {...others[1], available: nextVersion(others[1].version, 'patch')};
            // The same numbers, as from a snapshot to its release: an update of no kind
            unknown = {...others[2], available: numbersOf(others[2].version).join('.')};
        });
    });

    it('counts the updates and each kind of update', () => {
        withUpdates(() => [major, minor, patch, unknown]);
        visitPage();
        cy.wait('@AvailableUpdatesResult');
        cy.get('[data-testid="update-summary-total"]').should('have.text', 'Updates available: 4');
        cy.get('[data-testid="update-summary-jump"]').should('have.length', 3);
        cy.get('[data-testid="update-summary-jump"][data-jump="major"]')
            .should('have.text', '1 major')
            // The accessible name starts with the visible text, so a voice command that reads the button finds it
            .and('have.attr', 'aria-label', '1 major: show the modules with a major update');
        cy.get('[data-testid="update-summary-jump"][data-jump="minor"]').should('have.text', '1 minor');
        cy.get('[data-testid="update-summary-jump"][data-jump="patch"]').should('have.text', '1 patch');
        cy.get('[data-testid="update-summary"]').should('contain.text', 'Latest updates checked at');
    });

    it('names the kind of each update in the Available version column', () => {
        withUpdates(() => [major, minor, patch, unknown]);
        visitPage();
        [major, minor, patch].forEach(update => {
            filterByName(update.name);
            rows().filter(`:contains("${update.available}")`).first()
                .find('[data-testid="update-jump"]')
                .should('have.attr', 'data-jump', update === major ? 'major' : update === minor ? 'minor' : 'patch');
        });
        filterByName(unknown.name);
        rows().filter(`:contains("${unknown.available}")`).first().find('[data-testid="update-jump"]').should('not.exist');
    });

    it('a kind of update in the summary shows its modules and fills the Updates filter', () => {
        withUpdates(() => [major, minor, patch, unknown]);
        visitPage();
        filterByName(patch.name);
        cy.get('[data-testid="update-summary-jump"][data-jump="major"]').click();
        rows().should('have.length', 1).and('contain.text', major.name);
        cy.get(`input[placeholder="${nameFilterPlaceholder}"]`).should('have.value', '');
        cy.get('[data-testid="filter-chip"][data-filter="updates"]').should('contain.text', 'major');
    });

    it('the kinds of update in the Updates filter keep their modules', () => {
        withUpdates(() => [major, minor, patch, unknown]);
        visitPage();
        cy.get('[data-testid="filter-chip"][data-filter="updates"] [data-testid="filter-chip-edit"]').click();
        cy.get('[data-testid="filter-jump"][data-jump="minor"]').click();
        cy.get('[data-testid="filter-jump"][data-jump="patch"]').click();
        cy.get('[data-testid="filter-editor-close"]').click();
        rows().should('have.length', 2).and('contain.text', minor.name).and('contain.text', patch.name);
        cy.get('[data-testid="filter-chip"][data-filter="updates"]').should('contain.text', 'minor, patch');
    });

    it('says so when no update is available', () => {
        withUpdates(() => []);
        visitPage();
        cy.wait('@AvailableUpdatesResult');
        cy.get('[data-testid="update-summary-total"]').should('have.text', 'No update available');
        cy.get('[data-testid="update-summary-jump"]').should('not.exist');
    });

    it('says nothing when the server checked no update', () => {
        let checked = true;
        cy.intercept('POST', '**/modules/graphql', req => {
            const operations = Array.isArray(req.body) ? req.body : [req.body];
            const index = operations.findIndex(operation => operation?.operationName === 'AvailableUpdates');
            if (index >= 0) {
                req.alias = 'AvailableUpdatesResult';
                req.continue(res => {
                    const result = Array.isArray(res.body) ? res.body[index] : res.body;
                    if (result?.data) {
                        result.data.admin.modulesManagement.availableUpdates = [];
                        result.data.admin.modulesManagement.lastUpdateTime = checked ? new Date().toISOString() : null;
                    }
                });
            }
        });
        visitPage();
        cy.get('[data-testid="update-summary-total"]').should('have.text', 'No update available');

        // The same answer with no time of check: the server checked nothing, so the line goes
        cy.then(() => {
            checked = false;
        });
        cy.get('[data-testid="refresh-btn"]').click();
        cy.wait('@AvailableUpdatesResult');
        cy.get('[data-testid="update-summary"]').should('not.exist');
    });
});
