/**
 * The download buttons of the result dialog of a dry run save the script as a file, say so in the status region of
 * the dialog, and keep the focus. The dialog opens from "Generate provisioning script", which needs no update.
 */
describe('Module Management Community — download of a dry run script', () => {
    const adminPath = '/jahia/administration/module-management-community';
    const root = '#module-management-community-root';
    const dialog = '[data-testid="dryrun-result-dialog"]';

    const openResultDialog = () => {
        cy.login();
        cy.visit(adminPath);
        cy.get(root, {timeout: 10000}).should('be.visible');
        cy.get('[data-testid="more-actions-btn"]').click();
        cy.contains('Generate provisioning script').click();
        cy.get('[data-testid="generate-script-dialog"]').within(() => {
            cy.contains('button', 'Select all', {timeout: 15000}).click();
            cy.contains('button', 'Generate script').should('not.be.disabled').click();
        });
        cy.get(dialog, {timeout: 30000}).should('be.visible');
    };

    it('"Download .yaml" saves provisioning.yaml, says so and keeps the focus', () => {
        openResultDialog();
        cy.get(dialog).contains('button', 'Download .yaml').click();
        cy.readFile(`${Cypress.config('downloadsFolder')}/provisioning.yaml`, {timeout: 10000})
            .should('contain', 'installOrUpgradeBundle');
        cy.get(`${dialog} [role="status"]`).should('have.text', 'provisioning.yaml downloaded');
        cy.focused().should('have.text', 'Download .yaml');
    });

    it('"Download .sh" saves deploy.sh with the curl command', () => {
        openResultDialog();
        cy.get(dialog).contains('cURL').click();
        cy.get(dialog).contains('button', 'Download .sh').click();
        cy.readFile(`${Cypress.config('downloadsFolder')}/deploy.sh`, {timeout: 10000})
            .should('contain', 'curl');
        cy.get(`${dialog} [role="status"]`).should('have.text', 'deploy.sh downloaded');
    });
});
