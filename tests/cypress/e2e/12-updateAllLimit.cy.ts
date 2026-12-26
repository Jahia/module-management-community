/**
 * Update all above the update limit, the setting maxModulesToUpdate:
 *
 *  - The server refuses a real update of more modules than the limit, and only a super administrator can force it:
 *    root, or a member of the server group administrators, and not an administrator through a role only.
 *  - A dry run above the limit runs for every administrator, and warns that the real run will be refused.
 *  - The page warns that the limit is too low and names the setting, with a text that stays on screen.
 *  - Update all is refused and says why, and root gets "Force update all" behind a confirmation.
 *
 * The spec lowers the limit below the number of updates that the store offers on this server, through the
 * configuration of the service, and restores it at the end. A forced update runs as a dry run only: the live run
 * is answered by a stub, so no module changes. A real run is sent only where the limit refuses it.
 */
import {addUserToGroup, createUser, deleteUser, grantRoles} from '@jahia/cypress';

describe('Module Management Community — Update all above the update limit', () => {
    const adminPath = '/jahia/administration/module-management-community';
    const root = '#module-management-community-root';
    const configPid = 'org.jahia.support.modulemanagement.services.ModuleManagementCommunityService';
    const serverAdmin = {username: 'mmc-limit-server-admin', password: 'Mmc-limit-server-admin1!'};
    const admin = {username: 'mmc-limit-admin', password: 'Mmc-limit-admin-1'};

    type Auth = {user: string, pass: string};
    const asRoot = (): Auth => ({user: 'root', pass: Cypress.env('SUPER_USER_PASSWORD')});
    const asAdmin = (): Auth => ({user: admin.username, pass: admin.password});
    const asServerAdmin = (): Auth => ({user: serverAdmin.username, pass: serverAdmin.password});

    let originalLimit: number;
    let updateCount: number;
    let limit: number;

    /** A GraphQL request sent by Cypress itself, so a GraphQL error is read and not thrown */
    const graphql = (auth: Auth, query: string, variables: Record<string, unknown> = {}) => cy.request({
        method: 'POST',
        url: '/modules/graphql',
        auth,
        // The GraphQL API scope applies to requests whose Origin names the server, as the page's own do
        headers: {Origin: new URL(Cypress.config('baseUrl')).origin},
        body: {query, variables},
        log: false
    }).its('body');

    /**
     * The limit and the updates, with the messages of the GraphQL errors: the service answers an error while it restarts.
     * The limit is read first, so when it is the new one, the updates come from the restarted service too.
     */
    const requestLimit = (auth: Auth) => graphql(auth, '{ admin { modulesManagement { maxModulesToUpdate canForceUpdateAll } } }')
        .then(limits => graphql(auth, '{ admin { modulesManagement { availableUpdates } } }')
            .then(updates => ({
                errors: [limits, updates].flatMap(body => (body.errors ?? []).map(error => error.message as string)),
                availableUpdates: (updates.data?.admin?.modulesManagement?.availableUpdates ?? []) as string[],
                maxModulesToUpdate: limits.data?.admin?.modulesManagement?.maxModulesToUpdate as number,
                canForceUpdateAll: limits.data?.admin?.modulesManagement?.canForceUpdateAll as boolean
            })));

    /** The limit and the updates of a service that runs: a GraphQL error fails the test */
    const readLimit = (auth: Auth) => requestLimit(auth).then(state => {
        expect(state.errors, 'GraphQL errors of the limit and the updates').to.deep.equal([]);
        return state;
    });

    const updateAll = (auth: Auth, force: boolean, dryRun = true) => graphql(auth,
        `mutation ($force: Boolean, $dryRun: Boolean) { admin { modulesManagement {
            updateModules(jahiaOnly: true, dryRun: $dryRun, forceUpdateAll: $force) { modules limitWarning }
        } } }`,
        {force, dryRun});

    const switchToLiveMode = () => {
        openMoreActionsMenu();
        cy.get('[data-testid="update-options-btn"]').click();
        cy.contains('Apply now').click();
        cy.get('body').type('{esc}');
    };

    /** Writes the limit in the configuration of the service, which restarts it, and waits for its updates */
    const setLimit = (value: number) => {
        cy.runProvisioningScript({
            script: [{editConfiguration: configPid, properties: {maxModulesToUpdate: String(value)}}]
        });
        cy.waitUntil(() => requestLimit(asRoot()).then(state =>
            state.errors.length === 0 && state.maxModulesToUpdate === value && state.availableUpdates.length > 0), {
            timeout: 60000,
            interval: 2000,
            errorMsg: `the limit did not become ${value}, or the service found no update`
        });
    };

    const visitPage = (user?: {username: string, password: string}) => {
        if (user) {
            cy.login(user.username, user.password);
        } else {
            cy.login();
        }

        cy.visit(adminPath);
        cy.get(root, {timeout: 10000}).should('be.visible');
    };

    const openMoreActionsMenu = () => {
        cy.get('[data-testid="more-actions-btn"]').click();
        cy.get('[data-testid="more-actions-menu"]').should('be.visible');
    };

    /** The limit text of the Update all button of the toolbar, which its aria-describedby names */
    const limitDescription = () => cy.get('[data-testid="update-all-limit"]').invoke('attr', 'id')
        .then(id => cy.get('[data-testid="update-all-btn"]').should('have.attr', 'aria-describedby').and('contain', id))
        .then(() => cy.get('[data-testid="update-all-limit"]').invoke('text'));

    before(() => {
        readLimit(asRoot()).then(state => {
            originalLimit = state.maxModulesToUpdate;
            updateCount = state.availableUpdates.length;
            expect(updateCount, 'updates that the store offers on this server').to.be.greaterThan(1);
            limit = updateCount - 1;
            setLimit(limit);
        });
        createUser(admin.username, admin.password);
        grantRoles('/', ['server-administrator'], admin.username, 'USER');
        createUser(serverAdmin.username, serverAdmin.password);
        addUserToGroup(serverAdmin.username, 'administrators');
    });

    after(() => {
        deleteUser(admin.username);
        deleteUser(serverAdmin.username);
        cy.then(() => setLimit(originalLimit));
    });

    describe('GraphQL API', () => {
        it('refuses a real update of more modules than the limit, and names the setting', () => {
            updateAll(asRoot(), false, false).then(body => {
                expect(body.errors?.[0]?.message).to.contain(`Found ${updateCount} modules with updates, more than the limit of ${limit} (maxModulesToUpdate)`);
            });
        });

        it('runs a dry run above the limit for an administrator who is not root, and warns that the real run will be refused', () => {
            updateAll(asAdmin(), false).then(body => {
                expect(body.errors, 'GraphQL errors').to.be.undefined;
                const result = body.data.admin.modulesManagement.updateModules;
                expect(result.modules.length).to.be.greaterThan(0);
                expect(result.limitWarning).to.match(/^Warning: the real run will be refused\./);
                expect(result.limitWarning).to.contain(`Found ${updateCount} modules with updates, more than the limit of ${limit} (maxModulesToUpdate)`);
                expect(result.limitWarning).to.contain('raise the limit');
            });
        });

        it('lets root force the update above the limit', () => {
            updateAll(asRoot(), true).then(body => {
                expect(body.errors, 'GraphQL errors').to.be.undefined;
                expect(body.data.admin.modulesManagement.updateModules.modules.length).to.be.greaterThan(0);
                expect(body.data.admin.modulesManagement.updateModules.limitWarning).to.equal(null);
            });
        });

        it('lets a member of the server group administrators force the update, as a super administrator', () => {
            readLimit(asServerAdmin()).then(state => {
                expect(state.canForceUpdateAll).to.equal(true);
            });
            updateAll(asServerAdmin(), true).then(body => {
                expect(body.errors, 'GraphQL errors').to.be.undefined;
                expect(body.data.admin.modulesManagement.updateModules.modules.length).to.be.greaterThan(0);
            });
        });

        it('refuses the force to an administrator who is not root', () => {
            readLimit(asAdmin()).then(state => {
                expect(state.maxModulesToUpdate, 'the administrator reads the limit').to.equal(limit);
                expect(state.canForceUpdateAll).to.equal(false);
            });
            // The administrator reaches the service: without the force, the limit refuses the real update
            updateAll(asAdmin(), false, false).then(body => {
                expect(body.errors?.[0]?.message).to.contain('more than the limit');
            });
            updateAll(asAdmin(), true).then(body => {
                expect(body.errors?.[0]?.message).to.equal('Only a super administrator (root, or a member of the server group administrators) can force the update of more modules than the limit');
                expect(body.data?.admin?.modulesManagement?.updateModules ?? null).to.equal(null);
            });
        });
    });

    describe('Modules screen', () => {
        it('warns that the limit must be raised, and names the setting', () => {
            visitPage();
            cy.get('[data-testid="update-limit-banner"]')
                .should('be.visible')
                .and('contain.text', `Warning: ${updateCount} modules to update exceed the update limit of ${limit}`)
                .and('contain.text', 'maxModulesToUpdate')
                .and('contain.text', 'org.jahia.support.modulemanagement.services.ModuleManagementCommunityService.cfg')
                .and('contain.text', 'As a super administrator (root, or a member of the server group administrators), you can also force the update');
            cy.get('[data-testid="operation-status"]').should('contain.text', `${updateCount} modules to update exceed the update limit of ${limit}`);
        });

        it('refuses Update all in live mode and says why in its description', () => {
            visitPage();
            switchToLiveMode();
            cy.get('[data-testid="update-all-btn"]').should('have.attr', 'aria-disabled', 'true');
            limitDescription().should('contain', `Refused: ${updateCount} modules exceed the update limit of ${limit}`);
        });

        it('lets root force a dry run of Update all after a confirmation', () => {
            visitPage();
            openMoreActionsMenu();
            cy.get('[data-testid="force-update-all-btn"]').should('contain.text', 'Force update all (DRY)').click();
            cy.get('[data-testid="force-update-all-dialog"]').should('have.attr', 'role', 'alertdialog').within(() => {
                cy.contains(`Force the update of ${updateCount} modules?`).should('be.visible');
                cy.contains(`Dry run: the update of ${updateCount} modules, above the update limit of ${limit}`).should('be.visible');
            });
            cy.focused().should('have.attr', 'data-testid', 'force-update-all-cancel');
            cy.get('[data-testid="force-update-all-cancel"]').click();
            cy.get('[data-testid="force-update-all-dialog"]').should('not.exist');
            cy.focused().should('have.attr', 'data-testid', 'more-actions-btn');

            openMoreActionsMenu();
            cy.get('[data-testid="force-update-all-btn"]').click();
            cy.get('[data-testid="force-update-all-confirm"]').should('have.text', `Force update ${updateCount} modules`).click();
            cy.get('[data-testid="dryrun-result-dialog"]', {timeout: 60000}).should('be.visible')
                .find('pre').should('contain.text', 'installOrUpgradeBundle');
        });

        it('sends the force in a live run after the confirmation', () => {
            cy.intercept('POST', '**/modules/graphql', req => {
                const operations = Array.isArray(req.body) ? req.body : [req.body];
                if (operations.some(operation => operation?.query?.includes('updateModules('))) {
                    req.alias = 'updateModules';
                    const reply = {data: {admin: {modulesManagement: {updateModules: {
                        modules: [], yamlScript: null, skipped: [], unchecked: [], __typename: 'GqlUpdateModulesResult'
                    }, __typename: 'ModuleManagementMutationResult'}, __typename: 'AdminMutation'}}};
                    req.reply(Array.isArray(req.body) ? [reply] : reply);
                }
            });
            visitPage();
            switchToLiveMode();
            openMoreActionsMenu();
            cy.get('[data-testid="force-update-all-btn"]').should('contain.text', 'Force update all (LIVE)').click();
            cy.contains(`Live mode: ${updateCount} modules will be updated now on this server`).should('be.visible');
            cy.get('[data-testid="force-update-all-confirm"]').click();
            cy.wait('@updateModules').then(interception => {
                const operations = Array.isArray(interception.request.body) ? interception.request.body : [interception.request.body];
                const variables = operations.find(operation => operation.query.includes('updateModules(')).variables;
                expect(variables.force).to.equal(true);
                expect(variables.dryRun).to.equal(false);
            });
        });

        it('shows the warning without the force to an administrator who is not root', () => {
            visitPage(admin);
            cy.get('[data-testid="update-limit-banner"]')
                .should('be.visible')
                .and('contain.text', `exceed the update limit of ${limit}`)
                .and('not.contain.text', 'As a super administrator');
            openMoreActionsMenu();
            cy.get('[data-testid="force-update-all-btn"]').should('not.exist');
        });

        it('lets an administrator who is not root run a dry run of Update all, with a warning in the result', () => {
            visitPage(admin);
            limitDescription().should('contain', `Dry run only: ${updateCount} modules exceed the update limit of ${limit}`);
            cy.get('[data-testid="update-all-btn"]')
                .should('not.have.attr', 'aria-disabled', 'true')
                .click();
            cy.get('[data-testid="dryrun-result-dialog"]', {timeout: 60000}).should('be.visible').within(() => {
                cy.get('[data-testid="dryrun-limit-warning"]')
                    .should('be.visible')
                    .and('contain.text', 'Warning: the real run will be refused')
                    .and('contain.text', `more than the limit of ${limit} (maxModulesToUpdate)`);
                cy.get('pre').should('contain.text', 'installOrUpgradeBundle');
            });
            cy.get('[data-testid="dryrun-result-dialog"]').invoke('attr', 'aria-describedby')
                .should('contain', 'dryrun-result-dialog-limit-warning');
        });

        it('refuses Update all in live mode to an administrator who is not root', () => {
            visitPage(admin);
            switchToLiveMode();
            cy.get('[data-testid="update-all-btn"]').should('have.attr', 'aria-disabled', 'true');
        });
    });
});
