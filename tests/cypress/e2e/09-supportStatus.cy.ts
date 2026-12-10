/**
 * End-to-end tests for the support status that the store gives each installed module:
 *
 *  - The server answers the status of each installed bundle that the store lists with one.
 *  - The Support column shows the status of each module, and stays empty for a module that the store does not list.
 *  - The Support filter keeps the modules of the checked statuses.
 *  - A sort on the Support column follows the order of the filter, with no status last.
 *  - With no status, the page shows neither the column nor the filter.
 *
 * The store decides each status, so each test of the page rewrites the store statuses in the answer of the
 * InstalledModules query with statuses that it chose for installed modules.
 */

describe('Module Management Community — support status', () => {
    const adminPath = '/jahia/administration/module-management-community';
    const root = '#module-management-community-root';
    const nameFilterPlaceholder = 'Filter by bundle symbolic name';
    const supportChip = '[data-testid="filter-chip"][data-filter="support"]';

    const graphql = (query: string) => cy.request({
        method: 'POST',
        url: '/modules/graphql',
        auth: {user: 'root', pass: Cypress.env('SUPER_USER_PASSWORD')},
        // The GraphQL API scope applies to requests whose Origin names the server, as the page's own do
        headers: {Origin: new URL(Cypress.config('baseUrl')).origin},
        body: {query},
        log: false
    }).then(response => response.body?.data?.admin?.modulesManagement);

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

    /** Asserts the support statuses of the first rows, with none for an empty cell */
    const expectFirstSupports = (expected: string[]) => rows().should(trs => {
        const supports = [...trs].slice(0, expected.length)
            .map(tr => tr.querySelector('[data-testid="support-status"]')?.getAttribute('data-support') ?? 'none');
        expect(supports, 'the support statuses of the first rows').to.deep.equal(expected);
    });

    const editorSupports = () => cy.get('[data-testid="filter-support"]')
        .then(boxes => [...boxes].map(box => box.getAttribute('data-support')));

    /** Answers the InstalledModules query of the page with these store statuses, as "name:status" entries */
    const withStatuses = (statuses: () => Record<string, string>) => {
        cy.intercept('POST', '**/modules/graphql', req => {
            const operations = Array.isArray(req.body) ? req.body : [req.body];
            const index = operations.findIndex(operation => operation?.operationName === 'InstalledModules');
            if (index >= 0) {
                req.alias = 'InstalledModulesResult';
                req.continue(res => {
                    const result = Array.isArray(res.body) ? res.body[index] : res.body;
                    if (result?.data) {
                        result.data.admin.modulesManagement.storeStatuses = Object.entries(statuses())
                            .map(([name, status]) => `${name}:${status}`);
                    }
                });
            }
        });
    };

    let supported: string;
    let legacy: string;
    let notInStore: string;

    before(() => {
        graphql('{ admin { modulesManagement { installedModules installedBundleTypes } } }').then(modulesManagement => {
            const types = new Map((modulesManagement?.installedBundleTypes ?? [])
                .map((entry: string) => entry.split(':') as [string, string]));
            const names: string[] = (modulesManagement?.installedModules ?? [])
                .map((entry: string) => entry.substring(0, entry.indexOf('/')));
            const modules = [...new Set(names)].filter(name => types.get(name) === 'module').sort();
            expect(modules.length, 'installed modules').to.be.at.least(3);
            [supported, legacy, notInStore] = modules;
        });
    });

    it('the server gives a status only to installed bundles', function () {
        graphql('{ admin { modulesManagement { installedModules storeStatuses } } }').then(modulesManagement => {
            if ((modulesManagement.storeStatuses as string[]).length === 0) {
                // The bundled copy of the index, an index that still loads or a failed download gives no status.
                // Cypress.log writes at once, while a queued cy.log is dropped by the skip.
                Cypress.log({name: 'skip', message: 'The store index gives no status, so the test has nothing to check'});
                this.skip();
            }

            const installed = new Set((modulesManagement.installedModules as string[])
                .map(entry => entry.substring(0, entry.indexOf('/'))));
            (modulesManagement.storeStatuses as string[]).forEach(entry => {
                expect(entry, 'a symbolicName:status entry').to.match(/^[^:]+:[^:]+$/);
                expect(installed.has(entry.split(':')[0]), `${entry} names an installed bundle`).to.be.true;
            });
        });
    });

    it('shows the support status of each module, and no status for a module that the store does not list', () => {
        withStatuses(() => ({[supported]: 'supported', [legacy]: 'legacy'}));
        visitPage();
        cy.wait('@InstalledModulesResult');
        cy.get('[data-testid="sort-button"][data-column="support"]').should('have.text', 'Support');

        filterByName(supported);
        rows().filter(`:contains("${supported}")`).first()
            .find('[data-testid="support-status"]').should('have.attr', 'data-support', 'supported').and('contain.text', 'Supported');
        filterByName(legacy);
        rows().filter(`:contains("${legacy}")`).first()
            .find('[data-testid="support-status"]').should('contain.text', 'Legacy');
        filterByName(notInStore);
        rows().filter(`:contains("${notInStore}")`).first()
            .find('[data-testid="support-status"]').should('not.exist');
    });

    it('keeps the label of a status that the page does not know, and lists it before no status', () => {
        withStatuses(() => ({[supported]: 'deprecated', [legacy]: 'legacy'}));
        visitPage();
        cy.wait('@InstalledModulesResult');
        filterByName(supported);
        rows().filter(`:contains("${supported}")`).first()
            .find('[data-testid="support-status"]').should('have.text', 'deprecated');

        cy.get(`${supportChip} [data-testid="filter-chip-edit"]`).click();
        editorSupports().should('deep.equal', ['legacy', 'deprecated', 'none']);
    });

    it('sorts the Support column in the order of the filter, with no status last in both directions', () => {
        withStatuses(() => ({[supported]: 'supported', [legacy]: 'legacy', [notInStore]: 'deprecated'}));
        visitPage();
        cy.wait('@InstalledModulesResult');
        const sortBySupport = '[data-testid="sort-button"][data-column="support"]';

        cy.get(sortBySupport).click();
        expectFirstSupports(['supported', 'legacy', 'deprecated', 'none']);
        cy.get(sortBySupport).click();
        expectFirstSupports(['deprecated', 'legacy', 'supported', 'none']);
    });

    it('the Support filter keeps the modules of each checked status, and its clear button drops them', () => {
        withStatuses(() => ({[supported]: 'supported', [legacy]: 'legacy'}));
        visitPage();
        cy.wait('@InstalledModulesResult');
        cy.get(`${supportChip} [data-testid="filter-chip-edit"]`).click();
        editorSupports().should('deep.equal', ['supported', 'legacy', 'none']);
        cy.get('[data-testid="filter-support"][data-support="legacy"]').click();
        cy.get('[data-testid="filter-editor-close"]').click();
        rows().should('have.length', 1).and('contain.text', legacy);
        cy.get(supportChip).should('contain.text', 'Legacy');

        cy.get(`${supportChip} [data-testid="filter-chip-edit"]`).click();
        cy.get('[data-testid="filter-support"][data-support="none"]').click();
        cy.get('[data-testid="filter-editor-close"]').click();
        rows().should('have.length.greaterThan', 1).and('contain.text', legacy).and('contain.text', notInStore);
        cy.get('[data-testid="support-status"][data-support="supported"]').should('not.exist');

        cy.get(`${supportChip} [data-testid="filter-chip-clear"]`).click();
        rows().should('contain.text', supported);
        cy.get(`${supportChip} [data-testid="filter-chip-edit"]`).click();
        cy.get('[data-testid="filter-support"] input').each(box => expect(box, 'a status').not.to.be.checked);
    });

    it('shows neither the column nor the filter when the store gives no status', () => {
        withStatuses(() => ({}));
        visitPage();
        cy.wait('@InstalledModulesResult');
        rows().should('have.length.greaterThan', 0);
        cy.get('[data-testid="sort-button"][data-column="support"]').should('not.exist');
        cy.get(supportChip).should('not.exist');
    });
});
