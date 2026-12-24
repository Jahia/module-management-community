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

    type Installed = {name: string, version: string, type: string};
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

    /** The modules and plain bundles that have one installed version, whose version starts with three numbers */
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
            const installed: Installed[] = (modulesManagement?.installedModules ?? []).map((entry: string) => {
                const name = entry.substring(0, entry.indexOf('/'));
                return {name, version: entry.substring(entry.indexOf('/') + 1, entry.indexOf(':')), type: types.get(name)};
            });
            return installed.filter(module => ['module', 'bundle'].includes(module.type) &&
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
    let older: Update;
    let plainBundle: Update;
    const allUpdates = () => [major, minor, patch, unknown, older, plainBundle];
    const updatesChip = '[data-testid="filter-chip"][data-filter="updates"]';

    before(() => {
        installedModules().then(installed => {
            const modules = installed.filter(module => module.type === 'module');
            const self = modules.find(module => module.name === testBundle);
            const others = modules.filter(module => module.name !== testBundle);
            // A version with a number above zero, so a lower version exists
            const lowerable = others.slice(3).find(module => numbersOf(module.version).some(number => number > 0));
            const bundle = installed.find(module => module.type === 'bundle');
            expect(self, `${testBundle} installed once`).to.exist;
            expect(others.length, 'other modules installed once').to.be.at.least(4);
            expect(lowerable, 'a module whose version can go down').to.exist;
            expect(bundle, 'a plain bundle installed once').to.exist;
            major = {...self, available: nextVersion(self.version, 'major')};
            minor = {...others[0], available: nextVersion(others[0].version, 'minor')};
            patch = {...others[1], available: nextVersion(others[1].version, 'patch')};
            // The same numbers, as from a snapshot to its release: an update of no kind
            unknown = {...others[2], available: numbersOf(others[2].version).join('.')};
            // A lower version: an update of no kind, which no major chip announces
            const numbers = numbersOf(lowerable.version);
            const last = numbers.map(number => number > 0).lastIndexOf(true);
            older = {...lowerable, available: numbers.map((number, position) => (position === last ? number - 1 : number)).join('.')};
            plainBundle = {...bundle, available: nextVersion(bundle.version, 'patch')};
        });
    });

    it('counts the updates and each kind of update', () => {
        withUpdates(allUpdates);
        visitPage();
        cy.wait('@AvailableUpdatesResult');
        cy.get('[data-testid="update-summary-total"]').should('have.text', 'Updates available: 6');
        cy.get('[data-testid="update-summary-jump"]').should('have.length', 3);
        cy.get('[data-testid="update-summary-jump"][data-jump="major"]')
            .should('have.text', '1 major')
            // The accessible name starts with the visible text, so a voice command that reads the button finds it
            .and('have.attr', 'aria-label', '1 major: show the modules with a major update');
        cy.get('[data-testid="update-summary-jump"][data-jump="minor"]').should('have.text', '1 minor');
        cy.get('[data-testid="update-summary-jump"][data-jump="patch"]').should('have.text', '2 patch');
        // The time of the check shows next to Refresh, and not twice
        cy.get('[data-testid="update-summary"]').should('not.contain.text', 'Latest updates checked at');
    });

    it('names the kind of each update in the Available version column, a major one in the warning color', () => {
        withUpdates(allUpdates);
        visitPage();
        const kinds = [
            {update: major, jump: 'major', tone: 'warning'},
            {update: minor, jump: 'minor', tone: 'default'},
            {update: patch, jump: 'patch', tone: 'default'}
        ];
        kinds.forEach(({update, jump, tone}) => {
            filterByName(update.name);
            rows().filter(`:contains("${update.available}")`).first()
                .find('[data-testid="update-jump"]')
                .should('have.attr', 'data-jump', jump)
                .and('have.attr', 'data-tone', tone);
        });
        [unknown, older].forEach(update => {
            filterByName(update.name);
            rows().filter(`:contains("${update.available}")`).first().find('[data-testid="update-jump"]').should('not.exist');
        });
    });

    it('a kind of update in the summary shows its modules and fills the Updates filter', () => {
        withUpdates(allUpdates);
        visitPage();
        filterByName(patch.name);
        cy.get('[data-testid="update-summary-jump"][data-jump="major"]').click();
        rows().should('have.length', 1).and('contain.text', major.name);
        cy.get(`input[placeholder="${nameFilterPlaceholder}"]`).should('have.value', '');
        cy.get(updatesChip).should('contain.text', 'major');
    });

    it('a kind of update in the summary shows each module it counted, a plain bundle included', () => {
        withUpdates(allUpdates);
        visitPage();
        cy.get('[data-testid="update-summary-jump"][data-jump="patch"]').click();
        rows().should('have.length', 2).and('contain.text', patch.name).and('contain.text', plainBundle.name);
    });

    it('the kinds of update in the Updates filter keep their modules, and its clear button drops them', () => {
        withUpdates(allUpdates);
        visitPage();
        cy.get(`${updatesChip} [data-testid="filter-chip-edit"]`).click();
        cy.get('[data-testid="filter-jump"][data-jump="minor"]').click();
        cy.get('[data-testid="filter-jump"][data-jump="patch"]').click();
        cy.get('[data-testid="filter-updates"]').click();
        cy.get('[data-testid="filter-updates"] input').should('be.checked');
        cy.get('[data-testid="filter-editor-close"]').click();
        // The default Type filter hides the plain bundle
        rows().should('have.length', 2).and('contain.text', minor.name).and('contain.text', patch.name);
        cy.get(updatesChip).should('contain.text', 'minor, patch');

        cy.get(`${updatesChip} [data-testid="filter-chip-clear"]`).click();
        rows().should('have.length.greaterThan', 2).and('contain.text', major.name);
        cy.get(`${updatesChip} [data-testid="filter-chip-clear"]`).should('not.exist');
        cy.get(`${updatesChip} [data-testid="filter-chip-edit"]`).click();
        cy.get('[data-testid="filter-jump"] input').each(box => expect(box, 'a kind of update').not.to.be.checked);
        cy.get('[data-testid="filter-updates"] input').should('not.be.checked');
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
        cy.get('[data-testid="refresh-btn"]', {timeout: 15000}).should('not.have.attr', 'aria-busy');
        cy.get('[data-testid="refresh-btn"]').click();
        cy.wait('@AvailableUpdatesResult');
        // The forced check answers first, and the page shows the result of the query that follows it
        cy.get('[data-testid="refresh-btn"]', {timeout: 30000}).should('not.have.attr', 'aria-busy');
        cy.get('[data-testid="update-summary"]').should('not.exist');
    });
});

/**
 * End-to-end tests for the toolbar of the updates: Refresh checks the store now, the time of the last check shows
 * next to it, Update all is a button of the toolbar, and "Show updates only" outlives a reload.
 */
describe('Module Management Community — updates toolbar', () => {
    const adminPath = '/jahia/administration/module-management-community';
    const root = '#module-management-community-root';

    /** The Apollo client of Jahia batches its operations, so a request body can be an array of them. */
    const operationsOf = (body: unknown) => (Array.isArray(body) ? body : [body]);

    const visitPage = () => {
        cy.login();
        cy.visit(adminPath);
        cy.get(root, {timeout: 10000}).should('be.visible');
    };

    it('Refresh asks the server to check now, and keeps the table while it checks', () => {
        const checks: {force: unknown, lastUpdateTime: string}[] = [];
        let rowsDuringCheck = -1;
        cy.intercept('POST', '**/modules/graphql', req => {
            // A batch can hold the forced check after a plain one, so look for the forced check first
            const checksOf = (forced: boolean) => operationsOf(req.body).findIndex(operation =>
                operation?.operationName === 'AvailableUpdates' && (operation.variables?.force === true) === forced);
            const index = checksOf(true) >= 0 ? checksOf(true) : checksOf(false);
            if (index >= 0) {
                const force = operationsOf(req.body)[index].variables?.force;
                req.alias = force ? 'ForcedCheck' : 'AvailableUpdatesResult';
                req.continue(res => {
                    const result = operationsOf(res.body)[index];
                    checks.push({force, lastUpdateTime: result?.data?.admin?.modulesManagement?.lastUpdateTime});
                    if (force) {
                        // The table stays on screen while the server checks
                        rowsDuringCheck = Cypress.$('[data-testid="modules-table"] tbody tr').length;
                    }

                    res.setDelay(force ? 1500 : 0);
                });
            }
        });
        visitPage();
        cy.wait('@AvailableUpdatesResult');
        cy.get('[data-testid="modules-table"] tbody tr', {timeout: 15000}).should('have.length.greaterThan', 0);
        cy.get('[data-testid="refresh-btn"]', {timeout: 30000}).should('not.have.attr', 'aria-busy');
        cy.get('[data-testid="refresh-btn"]').click();
        cy.wait('@ForcedCheck');
        cy.then(() => {
            expect(rowsDuringCheck, 'rows on screen while the server checks').to.be.greaterThan(0);
            const [first, forced] = [checks[0], checks.find(check => check.force === true)];
            expect(forced, 'a check with force: true').to.exist;
            expect(first.force, 'the page load keeps the cache').to.equal(false);
            expect(forced.lastUpdateTime, 'the time of the forced check').to.be.a('string');
            expect(Date.parse(forced.lastUpdateTime), 'the server checked again').to.be.greaterThan(Date.parse(first.lastUpdateTime ?? '1970-01-01T00:00:00Z'));
        });
        cy.get('[data-testid="modules-count-status"]').should('exist');
    });

    // The intercept below holds the answer of the page load until 1 s after the forced check has answered,
    // and Cypress gives a response handler defaultCommandTimeout to finish. The forced check reads the index
    // of store.jahia.com: 3 s in the Docker harness, and 14 s once, so the 4 s default ends the test before
    // the handler does. 25 s covers the 20 s after which the handler stops waiting for the check.
    it('a Refresh clicked while the page still loads checks the store all the same', {defaultCommandTimeout: 25000}, () => {
        let forcedCheckAnswered: () => void;
        const forcedCheckDone = new Cypress.Promise<void>(resolve => {
            forcedCheckAnswered = resolve;
        });
        let pageLoadHeld = false;
        cy.intercept('POST', '**/modules/graphql', req => {
            const operations = operationsOf(req.body);
            const index = operations.findIndex(operation => operation?.operationName === 'AvailableUpdates');
            if (index < 0) {
                return;
            }

            if (operations[index].variables?.force === true) {
                req.alias = 'ForcedCheck';
                req.continue(() => forcedCheckAnswered());
            } else if (!pageLoadHeld) {
                pageLoadHeld = true;
                // The page load answers after the forced check, so the query that follows the check starts while the page loads.
                // Its answer is older than the check: an earlier time and one more update.
                req.continue(res => Cypress.Promise.race([forcedCheckDone.delay(1000), Cypress.Promise.delay(20000)]).then(() => {
                    const result = operationsOf(res.body)[index]?.data?.admin?.modulesManagement;
                    if (result) {
                        result.lastUpdateTime = '2000-01-01T00:00:00Z';
                        result.availableUpdates = [...(result.availableUpdates ?? []), 'graphql-dxm-provider/0.0.1:99.0.0'];
                    }
                }));
            }
        });
        visitPage();
        cy.get('[data-testid="refresh-btn"]', {timeout: 15000}).should('have.attr', 'aria-busy', 'true');
        cy.get('[data-testid="refresh-btn"]').click();
        cy.wait('@ForcedCheck', {timeout: 30000}).then(({request, response}) => {
            const index = operationsOf(request.body).findIndex(operation =>
                operation?.operationName === 'AvailableUpdates' && operation.variables?.force === true);
            const forcedCheck = operationsOf(response.body)[index]?.data?.admin?.modulesManagement;
            expect(forcedCheck?.lastUpdateTime, 'the time of the forced check').to.be.a('string');
            // The page shows the answer that follows the forced check, not the late answer of the page load
            cy.get('[data-testid="operation-status"]', {timeout: 30000})
                .should('contain.text', `Updates checked with the store: ${forcedCheck.availableUpdates.length} available`);
            cy.get('[data-testid="last-update"] time', {timeout: 30000})
                .should(time => expect(time.attr('datetime'), 'the time of the forced check').to.equal(forcedCheck.lastUpdateTime));
        });
    });

    it('shows the time of the last check next to Refresh, as text that describes the button', () => {
        let lastUpdateTime: string;
        cy.intercept('POST', '**/modules/graphql', req => {
            const index = operationsOf(req.body).findIndex(operation => operation?.operationName === 'AvailableUpdates');
            if (index >= 0) {
                req.alias = 'AvailableUpdatesResult';
                req.continue(res => {
                    lastUpdateTime = operationsOf(res.body)[index]?.data?.admin?.modulesManagement?.lastUpdateTime;
                });
            }
        });
        visitPage();
        cy.wait('@AvailableUpdatesResult').then(() => expect(lastUpdateTime, 'a server that checks the updates').to.be.a('string'));
        cy.get('[data-testid="last-update"]')
            .should('be.visible')
            .and('contain.text', 'Latest updates checked at')
            .find('time')
            .should(time => expect(time.attr('datetime')).to.equal(lastUpdateTime));
        cy.get('[data-testid="last-update"]').invoke('attr', 'id').then(id => {
            cy.get('[data-testid="refresh-btn"]')
                .should('have.attr', 'aria-describedby', id)
                .and('not.have.attr', 'title');
        });
    });

    it('a Refresh that cannot reach the store says so, and keeps the time of the previous check', () => {
        // The lab reaches the store, so the test answers as a server whose store read failed
        let previousCheck: string;
        let forced = false;
        cy.intercept('POST', '**/modules/graphql', req => {
            const operations = operationsOf(req.body);
            // A batch can hold the forced check after a plain one, so look for the forced check first
            const checksOf = (force: boolean) => operations.findIndex(operation =>
                operation?.operationName === 'AvailableUpdates' && (operation.variables?.force === true) === force);
            const index = checksOf(true) >= 0 ? checksOf(true) : checksOf(false);
            if (index >= 0) {
                forced = forced || operations[index].variables?.force === true;
                req.alias = forced ? 'CheckAfterRefresh' : 'AvailableUpdatesResult';
                req.continue(res => {
                    const result = operationsOf(res.body)[index];
                    if (!result?.data) {
                        return;
                    }

                    if (forced) {
                        result.data.admin.modulesManagement.lastUpdateTime = previousCheck;
                        result.data.admin.modulesManagement.storeUnreachable = true;
                    } else {
                        previousCheck = result.data.admin.modulesManagement.lastUpdateTime;
                    }
                });
            }
        });
        visitPage();
        cy.wait('@AvailableUpdatesResult').then(() => expect(previousCheck, 'a server that checks the updates').to.be.a('string'));
        cy.get('[data-testid="last-update"]').should('contain.text', 'Latest updates checked at')
            .and('not.have.attr', 'data-store-unreachable');
        cy.get('[data-testid="refresh-btn"]', {timeout: 15000}).should('not.have.attr', 'aria-busy');

        cy.get('[data-testid="refresh-btn"]').click();
        cy.get('[data-testid="operation-status"]', {timeout: 30000})
            .should('contain.text', 'Warning: the store could not be reached. The updates shown come from the previous check');
        cy.get('[data-testid="last-update"]')
            .should('have.attr', 'data-store-unreachable', 'true')
            .and('contain.text', 'Store unreachable: updates from the check at')
            .find('time')
            .should(time => expect(time.attr('datetime'), 'the time of the previous check').to.equal(previousCheck));
        cy.get('[data-testid="last-update"]').invoke('attr', 'id').then(id => {
            cy.get('[data-testid="refresh-btn"]').should('have.attr', 'aria-describedby', id);
        });
    });

    it('a store unreachable for more than a day shows no update, and says so', () => {
        // The lab reaches the store, so the test answers as a server whose store has been down for more than 24 hours
        let forced = false;
        cy.intercept('POST', '**/modules/graphql', req => {
            const operations = operationsOf(req.body);
            // A batch can hold the forced check after a plain one, so look for the forced check first
            const checksOf = (force: boolean) => operations.findIndex(operation =>
                operation?.operationName === 'AvailableUpdates' && (operation.variables?.force === true) === force);
            const index = checksOf(true) >= 0 ? checksOf(true) : checksOf(false);
            if (index >= 0) {
                forced = forced || operations[index].variables?.force === true;
                req.alias = forced ? 'CheckAfterRefresh' : 'AvailableUpdatesResult';
                req.continue(res => {
                    const result = operationsOf(res.body)[index];
                    if (forced && result?.data) {
                        Object.assign(result.data.admin.modulesManagement,
                            {availableUpdates: [], storeUnreachable: true, storeUnreachableTooLong: true});
                    }
                });
            }
        });
        visitPage();
        cy.wait('@AvailableUpdatesResult');
        cy.get('[data-testid="update-summary"]').should('exist');
        cy.get('[data-testid="refresh-btn"]', {timeout: 15000}).should('not.have.attr', 'aria-busy');

        cy.get('[data-testid="refresh-btn"]').click();
        const warning = 'Warning: the store has been unreachable for more than 24 hours, so no update is shown until it answers again';
        cy.get('[data-testid="operation-status"]', {timeout: 30000}).should('contain.text', warning);
        cy.get('[data-testid="last-update"]')
            .should('have.attr', 'data-store-unreachable-too-long', 'true')
            .and('contain.text', warning)
            .find('time')
            .should('not.exist');
        // No summary line says that every module is up to date
        cy.get('[data-testid="update-summary"]').should('not.exist');
    });

    it('Update all is a toolbar button whose label, icon and colour tell the dry run from a live run', () => {
        let updates = ['module-management-community/0.0.1:99.0.0'];
        const runs: unknown[] = [];
        cy.intercept('POST', '**/modules/graphql', req => {
            const operations = operationsOf(req.body);
            const update = operations.findIndex(operation => String(operation?.query).includes('updateModules('));
            if (update >= 0) {
                req.alias = 'UpdateModules';
                runs.push(operations[update].variables);
                // A live run updates no module of the lab: the test answers it
                const result = {data: {admin: {modulesManagement: {updateModules: {modules: [], yamlScript: null, skipped: [], unchecked: []}}}}};
                req.reply(Array.isArray(req.body) ? operations.map((_, i) => (i === update ? result : {errors: [{message: 'Not sent by the test'}]})) : result);
                return;
            }

            const index = operations.findIndex(operation => operation?.operationName === 'AvailableUpdates');
            if (index >= 0) {
                req.alias = 'AvailableUpdatesResult';
                req.continue(res => {
                    const result = operationsOf(res.body)[index];
                    if (result?.data) {
                        result.data.admin.modulesManagement.availableUpdates = updates;
                    }
                });
            }
        });
        visitPage();
        cy.wait('@AvailableUpdatesResult');

        const button = () => cy.get('[data-testid="update-all-btn"]');
        button().should('be.visible')
            .and('have.text', 'Update all (dry run)')
            .and('have.attr', 'data-mode', 'dry-run')
            .and('not.have.attr', 'aria-disabled');
        let dryRunIcon: string;
        button().find('svg').invoke('prop', 'outerHTML').then(html => {
            dryRunIcon = html as unknown as string;
        });

        cy.get('[data-testid="more-actions-btn"]').click();
        cy.get('[data-testid="update-options-btn"]').click();
        cy.contains('Apply now').click();
        cy.get('body').type('{esc}');

        button().should('have.text', 'Update all now').and('have.attr', 'data-mode', 'live');
        button().find('svg').invoke('prop', 'outerHTML').should(html => expect(html).not.to.equal(dryRunIcon));
        // The live colour is danger_dark, readable on white, and not the accent or warning colour
        cy.document().then(doc => {
            const probe = doc.createElement('span');
            probe.style.color = 'var(--moon-color-danger_dark)';
            doc.body.appendChild(probe);
            const dangerDark = doc.defaultView.getComputedStyle(probe).color;
            probe.remove();
            button().should('have.css', 'color', dangerDark);
        });

        // After the live run no update is left: the button stays focused, unavailable, and says why
        cy.then(() => {
            updates = [];
        });
        cy.get('[data-testid="refresh-btn"]', {timeout: 15000}).should('not.have.attr', 'aria-busy');
        button().focus();
        button().click();
        // Wait for the run itself: a refetch of the updates sent before the click can answer first on a slow runner
        cy.wait('@UpdateModules');
        cy.then(() => expect(runs, 'one live run').to.deep.equal([{filter: [], dryRun: false, autostart: true, uninstall: true, onStartup: false, force: false}]));
        // The button is unavailable once the check of the updates that follows the run has answered
        cy.get('[data-testid="update-all-btn"]', {timeout: 30000}).should('have.attr', 'aria-disabled', 'true');
        cy.focused().should('have.attr', 'data-testid', 'update-all-btn');
        button().click();
        cy.then(() => expect(runs, 'an unavailable button runs nothing').to.have.length(1));
        button().invoke('attr', 'aria-describedby').then(ids => {
            const text = String(ids).split(' ').map(id => Cypress.$(`[id="${id}"]`).text()).join(' ');
            expect(text).to.contain('Live mode').and.to.contain('No update available');
        });
    });

    it('"Show updates only" outlives a reload, and Clear filters forgets it', () => {
        const testBundle = 'module-management-community';
        const updatesChip = '[data-testid="filter-chip"][data-filter="updates"]';
        cy.intercept('POST', '**/modules/graphql', req => {
            const index = operationsOf(req.body).findIndex(operation => operation?.operationName === 'AvailableUpdates');
            if (index >= 0) {
                req.alias = 'AvailableUpdatesResult';
                req.continue(res => {
                    const result = operationsOf(res.body)[index];
                    if (result?.data) {
                        result.data.admin.modulesManagement.availableUpdates = [`${testBundle}/0.0.1:99.0.0`];
                    }
                });
            }
        });
        const rows = () => cy.get('[data-testid="modules-table"] tbody tr', {timeout: 15000});
        visitPage();
        cy.get(`${updatesChip} [data-testid="filter-chip-edit"]`).click();
        cy.get('[data-testid="filter-updates"]').click();
        cy.get('[data-testid="filter-editor-close"]').click();
        rows().should('have.length', 1).and('contain.text', testBundle);

        cy.reload();
        cy.get(root, {timeout: 10000}).should('be.visible');
        rows().should('have.length', 1).and('contain.text', testBundle);
        cy.get(updatesChip).should('contain.text', 'available only');
        cy.get('[data-testid="modules-count-status"]').should('contain.text', 'Modules matching the filters: 1 of');
        cy.get(`${updatesChip} [data-testid="filter-chip-edit"]`).click();
        cy.get('[data-testid="filter-updates"] input').should('be.checked');
        cy.get('[data-testid="filter-editor-close"]').click();

        cy.get('[data-testid="filter-clear"]').click();
        rows().should('have.length.greaterThan', 1);
        cy.reload();
        cy.get(root, {timeout: 10000}).should('be.visible');
        rows().should('have.length.greaterThan', 1);
        cy.get(updatesChip).should('not.contain.text', 'available only');
    });

    it('the availableUpdates field takes force, and a forced check moves the time of the last check forward', () => {
        const query = (force: boolean) => cy.request({
            method: 'POST',
            url: '/modules/graphql',
            auth: {user: 'root', pass: Cypress.env('SUPER_USER_PASSWORD')},
            headers: {Origin: new URL(Cypress.config('baseUrl')).origin},
            body: {query: `{ admin { modulesManagement { availableUpdates(force: ${force}) lastUpdateTime } } }`},
            log: false
        }).then(response => {
            expect(response.body.errors, 'GraphQL errors').to.be.undefined;
            return response.body.data.admin.modulesManagement.lastUpdateTime as string;
        });
        query(false).then(cached => {
            query(false).should('equal', cached);
            query(true).then(forced => expect(Date.parse(forced)).to.be.greaterThan(Date.parse(cached)));
        });
    });
});
