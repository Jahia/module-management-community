/**
 * The dialog of the scheduled updates, in the ⋮ menu of the Modules screen:
 *
 *  - It saves the settings updateModulesInBackgroundCron and updateModulesInBackgroundSecurityOnly in the configuration
 *    file of the module, whose comments and other settings stay, and the scheduler of Jahia follows.
 *  - It shows the next runs, and refuses an expression that is not valid: nothing is saved.
 *  - It warns about a schedule that installs major updates, one that installs nothing without security-updates, and a
 *    configuration that installs every update at each change.
 *  - The API answers an error to a user who is not an administrator.
 *
 * No test leaves a schedule that can run during the suite: each expression fires at 3 or 4 AM, once a week.
 */
import {createUser, deleteUser} from '@jahia/cypress';

describe('Module Management Community — dialog of the scheduled updates', () => {
    const adminPath = '/jahia/administration/module-management-community';
    const root = '#module-management-community-root';
    const configPid = 'org.jahia.support.modulemanagement.services.ModuleManagementCommunityService';
    const everySunday = '0 0 3 ? * SUN';
    const everyMonday = '0 0 4 ? * MON';
    const user = {username: 'mmc-schedule-user', password: 'mmc-schedule-Pwd1'};

    const byId = (name: string) => cy.get(`[data-testid="scheduled-updates-${name}"]`);
    const cronInput = () => byId('dialog').contains('label', 'Cron expression').invoke('attr', 'for')
        .then(id => cy.get(`[id="${id}"]`));
    const switchOf = (label: string) => byId('dialog').contains('label', label).find('input, [role="switch"]').first();

    const readCrons = () => cy.executeGroovy('groovy/scheduledUpdateJobs.groovy', {})
        .then(result => (JSON.parse(result as unknown as string) as {crons: string[]}[]).flatMap(job => job.crons));
    const waitForCrons = (expected: string[]) => cy.waitUntil(() => readCrons().then(crons => Cypress._.isEqual(crons, expected)), {
        timeout: 60000,
        interval: 2000,
        errorMsg: `the scheduler did not hold the expressions [${expected}]`
    });
    const readConfiguration = () => cy.executeGroovy('groovy/moduleConfiguration.groovy', {})
        .then(result => (result as unknown as string).split('\n').map(line => line.trimEnd()));

    const configure = (cron: string, securityOnly: boolean) => {
        cy.runProvisioningScript({script: [{
            editConfiguration: configPid,
            properties: {updateModulesInBackgroundCron: cron, updateModulesInBackgroundSecurityOnly: String(securityOnly)}
        }]});
        waitForCrons(cron ? [cron] : []);
    };

    const openDialog = () => {
        cy.get('[data-testid="more-actions-btn"]').click();
        byId('btn').click();
        cy.get('[data-testid="scheduled-updates-enabled"]', {timeout: 15000}).should('exist');
    };

    const visitAndOpen = () => {
        cy.login();
        cy.visit(adminPath);
        cy.get(root, {timeout: 10000}).should('be.visible');
        // The browser shows nothing else while it draws the rows, which is long on a busy server
        cy.get('[data-testid="row-actions-menu-btn"]', {timeout: 30000}).should('have.length.greaterThan', 0);
        openDialog();
    };

    beforeEach(() => configure('', false));

    after(() => configure('', false));

    it('is off by default, saves a schedule of security updates, shows it again, and turns it off', () => {
        readConfiguration().then(original => {
            visitAndOpen();
            switchOf('Install updates on a schedule').should('not.be.checked');
            byId('cron').should('not.exist');

            switchOf('Install updates on a schedule').click();
            byId('presetWeekly').click();
            cronInput().should('have.value', everySunday);
            byId('next-runs').find('li').should('have.length', 3).each(run => {
                expect(run.text()).to.match(/^Sunday,? .* 03:00$/);
            });
            switchOf('Security updates only').click();
            byId('save').should('not.have.attr', 'aria-disabled');
            byId('save').click();

            byId('dialog').should('not.exist');
            cy.get('[data-testid="notification"]').should('contain.text', 'Scheduled updates are saved. Next run: Sunday');
            waitForCrons([everySunday]);
            readConfiguration().then(saved => {
                const changed = saved.filter(line => !original.includes(line));
                expect(changed, 'changed lines of the configuration file').to.deep.equal([
                    `updateModulesInBackgroundCron = ${everySunday}`,
                    'updateModulesInBackgroundSecurityOnly = true'
                ]);
                expect(saved.length, 'lines of the configuration file').to.equal(original.length);
            });

            openDialog();
            switchOf('Install updates on a schedule').should('be.checked');
            cronInput().should('have.value', everySunday);
            switchOf('Security updates only').should('be.checked');
            switchOf('Install updates on a schedule').click();
            byId('save').click();
            cy.get('[data-testid="notification"]').should('contain.text', 'Scheduled updates are turned off');
            waitForCrons([]);
        });
    });

    it('refuses an expression that is not valid, says why, and saves nothing', () => {
        configure(everyMonday, false);
        visitAndOpen();
        cronInput().clear();
        cronInput().type('0 0 4 * * MON');
        byId('cron-error').should('contain.text', 'This is not a valid cron expression');
        cronInput().should('have.attr', 'aria-invalid', 'true');
        byId('next-runs').find('li').should('not.exist');

        byId('save').click();
        cy.focused().should('have.value', '0 0 4 * * MON');
        byId('dialog').should('be.visible');

        // Quartz accepts this one, then looks for its next date without end: the server must still answer
        cronInput().clear();
        cronInput().type('0 0 4 0W * ?');
        byId('cron-error').should('have.text', 'This is not a valid cron expression');

        byId('cancel').click();
        byId('dialog').should('not.exist');
        waitForCrons([everyMonday]);
    });

    it('warns about major updates, and about security updates without the module security-updates', () => {
        configure(everyMonday, false);
        visitAndOpen();
        byId('warning-allUpdates').scrollIntoView();
        byId('warning-allUpdates').should('be.visible').and(warning => {
            expect(warning[0].scrollWidth, 'width of the text').to.be.at.most(warning[0].clientWidth);
            expect(warning[0].scrollHeight, 'height of the text').to.be.at.most(warning[0].clientHeight);
        });
        byId('warning-allUpdates').parent().should('have.attr', 'role', 'status');
        byId('warning-allUpdates').should('contain.text', 'excludedModules').and('contain.text', 'not even for security').and('contain.text', 'Version history tab');
        byId('warning-securityMissing').should('not.exist');
        byId('warning-startup').should('not.exist');

        switchOf('Security updates only').click();
        byId('warning-allUpdates').should('not.exist');
        byId('warning-securityMissing').should('be.visible');
        byId('dialog').should('contain.text', 'The modules listed in excludedModules, in the configuration file, get no scheduled update');
    });

    it('warns that a change installs every update when updateOnModuleStartup is true', () => {
        // The answer is changed on its way: with the real setting, the server would install the updates
        cy.intercept('POST', '**/modules/graphql', request => {
            if (JSON.stringify(request.body).includes('query ScheduledUpdates')) {
                request.continue(response => {
                    response.body = JSON.parse(JSON.stringify(response.body).replace('"updateOnModuleStartup":false', '"updateOnModuleStartup":true'));
                });
            }
        });
        visitAndOpen();
        byId('warning-startup').should('be.visible').and('contain.text', 'updateOnModuleStartup');
    });

    it('is named by its title, describes its controls, and gives focus back to the ⋮ button', () => {
        configure(everyMonday, false);
        visitAndOpen();
        byId('dialog').should('have.attr', 'aria-labelledby').then(id => {
            cy.get(`[id="${id}"]`).should('contain.text', 'Scheduled updates');
        });
        cronInput().should('have.attr', 'aria-describedby').then(ids => {
            cy.get(`[id="${String(ids).split(' ')[0]}"]`).should('contain.text', 'The time zone is that of the server');
        });
        // The form takes the focus from the loading state that it replaces
        cy.focused().should('have.attr', 'data-testid', 'scheduled-updates-enabled');
        cy.focused().type('{esc}');
        byId('dialog').should('not.exist');
        cy.focused().should('have.attr', 'data-testid', 'more-actions-btn');
    });

    it('answers an error to a user who is not an administrator, and saves nothing', () => {
        createUser(user.username, user.password);
        const queries = [
            `mutation { admin { modulesManagement { saveScheduledUpdates(cron: "${everySunday}", securityOnly: false) { cron } } } }`,
            '{ admin { modulesManagement { scheduledUpdates { cron } } } }',
            `{ admin { modulesManagement { schedulePreview(cron: "${everySunday}") { nextRuns } } } }`
        ];
        queries.forEach(query => {
            cy.request({
                method: 'POST',
                url: '/modules/graphql',
                auth: {user: user.username, pass: user.password},
                headers: {Origin: new URL(Cypress.config('baseUrl')).origin},
                body: {query}
            }).its('body').then(body => {
                expect(body.errors.map(error => error.errorType), `errors of ${query}`).to.deep.equal(['GqlAccessDeniedException']);
            });
        });
        readCrons().should('deep.equal', []);
        deleteUser(user.username);
    });
});
