/**
 * End-to-end tests for the details dialog of a module:
 *
 *  - A system module offers Force reimport content, behind an inline confirmation.
 */

describe('Module Management Community — rows and dialogs', () => {
    const adminPath = '/jahia/administration/module-management-community';
    const root = '#module-management-community-root';
    const testBundle = 'module-management-community';
    const systemBundle = 'jcontent';
    const nameFilterPlaceholder = 'Filter by bundle symbolic name';
    const detailsDialog = '[data-testid="bundle-details-dialog"]';
    const reimportButton = () => cy.contains(`${detailsDialog} [data-testid="bundle-details-actions"] button`, 'Force reimport content');
    const reimportConfirm = '[data-testid="reimport-confirm"]';

    const visitPage = () => {
        cy.login();
        cy.visit(adminPath);
        cy.get(root, {timeout: 10000}).should('be.visible');
    };

    const operationsOf = (body: unknown) => (Array.isArray(body) ? body : [body]);
    const selectsField = (operation: {query?: string}, field: string) => new RegExp(`\\b${field}\\b`).test(operation?.query || '');

    /** Answers each request that selects importModule, so no content is imported again; the request takes the alias importModule */
    const stubImportModule = (message: string) => {
        cy.intercept('POST', '**/modules/graphql', req => {
            const operations = operationsOf(req.body);
            if (operations.some(operation => selectsField(operation, 'importModule'))) {
                req.alias = 'importModule';
                const results = operations.map(operation => (selectsField(operation, 'importModule') ?
                    {data: {admin: {modulesManagement: {importModule: message}}}} :
                    {errors: [{message: 'Not sent by the test'}]}));
                req.reply(Array.isArray(req.body) ? results : results[0]);
            }
        });
    };

    /** Opens the details of the bundle of this exact symbolic name from its ⋮ menu */
    const openDetails = (name: string) => {
        cy.get(`input[placeholder="${nameFilterPlaceholder}"]`).clear();
        cy.get(`input[placeholder="${nameFilterPlaceholder}"]`).type(name);
        // The filter re-renders the table: a click before it settles lands on a row that is replaced
        cy.get('[data-testid="modules-table"] tbody tr', {timeout: 20000}).should($rows => {
            expect($rows.toArray().every(row => row.textContent.includes(name)), `rows filtered on ${name}`).to.equal(true);
        });
        cy.contains('[data-testid="modules-table"] tr', new RegExp(`^${name}\\b`), {timeout: 20000})
            .find('[data-testid="row-actions-menu-btn"]').click();
        cy.get('[data-testid="row-menu-details"]').click();
        cy.contains(detailsDialog, name, {timeout: 15000}).should('be.visible');
        cy.get('[data-testid="bundle-details-version"]', {timeout: 15000}).should('be.visible');
    };

    const focusIsOn = (getElement: () => Cypress.Chainable<JQuery<HTMLElement>>, what: string) => {
        getElement().then($element => {
            cy.focused().should($focused => {
                expect($focused.get(0), `focus on ${what}`).to.equal($element.get(0));
            });
        });
    };

    // ===========================================================================
    // 1. FORCE REIMPORT — system modules
    // ===========================================================================

    describe('Force reimport content of a system module', () => {
        beforeEach(visitPage);

        it('offers Force reimport content for a system module', () => {
            openDetails(systemBundle);
            cy.get('[data-testid="bundle-details-type"]').should('have.text', 'System');
            reimportButton().should('be.visible');
        });

        it('asks first, focuses Cancel, and Cancel gives focus back with nothing imported', () => {
            const importRequests: string[] = [];
            cy.intercept('POST', '**/modules/graphql', req => {
                if (operationsOf(req.body).some(operation => selectsField(operation, 'importModule'))) {
                    importRequests.push('importModule');
                }
            });
            openDetails(systemBundle);
            reimportButton().click();
            cy.get(reimportConfirm).should('have.attr', 'role', 'alertdialog')
                .and('contain.text', 'system module');
            focusIsOn(() => cy.contains(`${reimportConfirm} button`, 'Cancel'), 'the Cancel button of the confirmation');
            cy.focused().click();
            cy.get(reimportConfirm).should('not.exist');
            focusIsOn(reimportButton, 'Force reimport content');
            cy.get(detailsDialog).should('be.visible');
            cy.wrap(importRequests).should('have.length', 0);
        });

        it('reimports once confirmed, and Dismiss gives focus back to Force reimport content', () => {
            stubImportModule('Stubbed system reimport');
            openDetails(systemBundle);
            reimportButton().click();
            cy.get('[data-testid="reimport-confirm-ok"]').click();
            cy.wait('@importModule');
            cy.contains(`${detailsDialog} [role="status"]`, 'Stubbed system reimport').should('be.visible');
            cy.get(`${detailsDialog} button[aria-label="Dismiss message"]`).focus().click();
            cy.contains(`${detailsDialog} [role="status"]`, 'Stubbed system reimport').should('not.exist');
            focusIsOn(reimportButton, 'Force reimport content');
        });

        it('reimports a module at once, as before', () => {
            stubImportModule('Stubbed module reimport');
            openDetails(testBundle);
            reimportButton().click();
            cy.get(reimportConfirm).should('not.exist');
            cy.wait('@importModule');
            cy.contains(`${detailsDialog} [role="status"]`, 'Stubbed module reimport').should('be.visible');
        });
    });
});
