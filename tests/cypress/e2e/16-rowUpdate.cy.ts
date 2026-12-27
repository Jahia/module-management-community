/**
 * End-to-end test for the update of one row, which also updates the modules that depend on it.
 *
 * Two modules can depend on each other. The test makes the page believe that two installed modules do, and answers
 * the update itself, so nothing is installed.
 */
describe('Module Management Community — update of one module', () => {
    const adminPath = '/jahia/administration/module-management-community';
    const root = '#module-management-community-root';
    const first = 'jcontent';
    const second = 'module-management-community';

    /** The installed version of a module, as "name/version", in the entries "name/version:state" of the server */
    const installedVersion = (installed: string[], name: string) => {
        const entry = installed.find(module => module.startsWith(`${name}/`));
        return entry.substring(0, entry.lastIndexOf(':'));
    };

    /** Gives the page a major update of both modules, and a dependency of each one on the other */
    const patchAnswer = (operation, modulesManagement, updates: string[]) => {
        const dependencies = {[first]: [`${second} [1.0,2.0)`], [second]: [`${first} [1.0,99.0)`]};
        if (operation?.operationName === 'AvailableUpdates' && modulesManagement) {
            modulesManagement.availableUpdates = updates;
        }

        if (operation?.operationName === 'ModuleRow' && modulesManagement?.bundle && dependencies[operation.variables.module]) {
            modulesManagement.bundle.moduleDependencies = dependencies[operation.variables.module];
        }
    };

    const patchAnswers = (operations, body, updates: string[]) => {
        const results = Array.isArray(body) ? body : [body];
        operations.forEach((operation, index) => patchAnswer(operation, results[index]?.data?.admin?.modulesManagement, updates));
    };

    const updateAnswer = {data: {admin: {modulesManagement: {
        updateModules: {modules: [first, second], yamlScript: null, skipped: [], unchecked: [], limitWarning: null}
    }}}};

    it('updates two modules that depend on each other', () => {
        let updates: string[] = [];
        cy.apollo({queryFile: 'graphql/query/getInstalledModules.graphql'}).then(response => {
            const installed: string[] = response.data.admin.modulesManagement.installedModules;
            updates = [first, second].map(name => `${installedVersion(installed, name)}:99.0.0`);
        });
        cy.intercept('POST', '**/modules/graphql', req => {
            const operations = Array.isArray(req.body) ? req.body : [req.body];
            if (operations.some(operation => operation?.query?.includes('updateModules('))) {
                req.alias = 'UpdateModules';
                req.reply(Array.isArray(req.body) ? operations.map(() => updateAnswer) : updateAnswer);
                return;
            }

            req.continue(res => patchAnswers(operations, res.body, updates));
        });
        cy.login();
        cy.visit(adminPath);
        cy.get(root, {timeout: 10000}).should('be.visible');

        // The summary keeps the two modules alone, so the page has read the dependencies of both
        cy.get('[data-testid="update-summary-jump"][data-jump="major"]', {timeout: 20000}).click();
        cy.get('[data-testid="modules-table"] tbody tr').should('have.length', 2);
        cy.get('[data-testid="row-actions-menu-btn"]', {timeout: 20000}).should('have.length', 2);
        cy.contains('[data-testid="modules-table"] tr', new RegExp(`^${first}\\b`))
            .find('[data-testid="row-actions-menu-btn"]').click();
        cy.get('[data-testid="row-menu-update"]').click();

        cy.wait('@UpdateModules').its('request.body').should(body => {
            const [operation] = (Array.isArray(body) ? body : [body]).filter(({query}) => query.includes('updateModules('));
            expect(operation.variables.filter).to.deep.equal([first, second]);
        });
    });
});
