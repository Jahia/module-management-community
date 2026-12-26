/**
 * Scheduled updates, the setting updateModulesInBackgroundCron:
 *
 *  - The scheduler of Jahia holds one job with the cron expression of the setting, a new one for each change of the
 *    setting, and none when the setting is empty or invalid.
 *  - The job runs on its own, and installs nothing when it finds more updates than maxModulesToUpdate.
 *  - With updateModulesInBackgroundSecurityOnly, the job installs nothing without the module security-updates.
 *  - A module that excludedModules names exactly gets no update.
 *
 * The other specs need the updates that the store offers on this server, so no run may install one: a cron expression
 * that fires during the spec is set only with a limit below the number of updates, and it is removed before the limit
 * is raised again.
 */
describe('Module Management Community — scheduled updates', () => {
    const configPid = 'org.jahia.support.modulemanagement.services.ModuleManagementCommunityService';
    const defaultExcludedModules = 'org.apache.karaf, org.apache.felix';
    const everySunday = '0 0 3 ? * SUN';
    const everyMonday = '0 0 4 ? * MON';
    const everyTenSeconds = '0/10 * * * * ?';

    type Job = {name: string, crons: string[], ended: string | null, error: string | null};
    type State = {availableUpdates: string[], installedModules: string[], maxModulesToUpdate: number};

    let originalLimit: number;

    /** Sent by Cypress itself: a request of the page is lost when the page reloads */
    const queryState = () => cy.request({
        method: 'POST',
        url: '/modules/graphql',
        auth: {user: 'root', pass: Cypress.env('SUPER_USER_PASSWORD')},
        // The GraphQL API scope applies to requests whose Origin names the server, as the page's own do
        headers: {Origin: new URL(Cypress.config('baseUrl')).origin},
        body: {query: '{ admin { modulesManagement { availableUpdates(force: true) installedModules maxModulesToUpdate } } }'},
        log: false
    }).its('body');

    const readState = (): Cypress.Chainable<State> => queryState().then(body => {
        expect(body.errors, 'GraphQL errors').to.be.undefined;
        return body.data.admin.modulesManagement as State;
    });

    const readJobs = (): Cypress.Chainable<Job[]> => cy.executeGroovy('groovy/scheduledUpdateJobs.groovy', {})
        .then(result => JSON.parse(result as unknown as string) as Job[]);

    /** Writes properties in the configuration of the service, which restarts it */
    const configure = (properties: Record<string, string>) => {
        cy.runProvisioningScript({script: [{editConfiguration: configPid, properties}]});
    };

    const waitForJobs = (description: string, matches: (jobs: Job[]) => boolean): Cypress.Chainable<Job[]> =>
        cy.waitUntil(() => readJobs().then(jobs => (matches(jobs) ? jobs : false)), {
            timeout: 60000,
            interval: 2000,
            errorMsg: `the scheduler did not hold ${description}`
        }) as unknown as Cypress.Chainable<Job[]>;

    const waitForNoJob = () => waitForJobs('no job', jobs => jobs.length === 0);

    /** Sets the cron expression, and waits for the one job that has it */
    const schedule = (cron: string): Cypress.Chainable<Job> => {
        configure({updateModulesInBackgroundCron: cron});
        return waitForJobs(`one job with ${cron}`, jobs => Cypress._.isEqual(jobs.map(job => job.crons), [[cron]]))
            .then(jobs => jobs[0]);
    };

    /** The service answers an error while it restarts, so an error is read again and does not fail the test */
    const waitForState = (description: string, matches: (state: State) => boolean): Cypress.Chainable<State> =>
        cy.waitUntil(() => queryState().then(body => {
            const state = body.errors ? null : body.data.admin.modulesManagement as State;
            return state && matches(state) ? state : false;
        }), {
            timeout: 60000,
            interval: 2000,
            errorMsg: `the service did not reach ${description}`
        }) as unknown as Cypress.Chainable<State>;

    const unschedule = () => {
        configure({updateModulesInBackgroundCron: ''});
        waitForNoJob();
    };

    before(() => {
        readState().then(state => {
            originalLimit = state.maxModulesToUpdate;
        });
    });

    afterEach(() => {
        unschedule();
        cy.then(() => {
            configure({
                maxModulesToUpdate: String(originalLimit),
                excludedModules: defaultExcludedModules,
                updateModulesInBackgroundSecurityOnly: 'false'
            });
            waitForState(`the limit ${originalLimit}`, state => state.maxModulesToUpdate === originalLimit);
        });
    });

    it('schedules no job by default', () => {
        readJobs().should('deep.equal', []);
    });

    it('schedules one job with the cron expression, and replaces it when the expression changes', () => {
        schedule(everySunday).then(first => {
            schedule(everyMonday).then(second => {
                expect(second.name, 'name of the new job').to.not.equal(first.name);
            });
        });
    });

    it('removes the job when the setting is emptied', () => {
        schedule(everySunday);
        unschedule();
    });

    it('schedules no job for an invalid cron expression, and the module still answers', () => {
        schedule(everySunday);
        configure({updateModulesInBackgroundCron: 'not a cron'});
        waitForNoJob();
        waitForState('an answer with the installed modules', state => state.installedModules.length > 0);
    });

    it('runs on its own, and installs nothing when it finds more updates than the limit', () => {
        readState().then(initial => {
            const updateCount = initial.availableUpdates.length;
            // A run would install the updates otherwise
            expect(updateCount, 'updates that the store offers on this server').to.be.greaterThan(1);
            const limit = updateCount - 1;
            configure({maxModulesToUpdate: String(limit)});
            waitForState(`the limit ${limit}`, state => state.maxModulesToUpdate === limit);

            schedule(everyTenSeconds);
            waitForJobs('a job that failed', jobs => Boolean(jobs[0]?.error)).then(jobs => {
                expect(jobs[0].error).to.contain(`Found ${updateCount} modules with updates, more than the limit of ${limit} (maxModulesToUpdate)`);
            });
            unschedule();
            waitForState('an answer', () => true).then(state => {
                expect(state.installedModules, 'installed modules').to.have.members(initial.installedModules);
                expect(state.availableUpdates, 'available updates').to.have.members(initial.availableUpdates);
            });
        });
    });

    it('installs nothing for the security updates alone without the module security-updates, and does not fall back to every update', () => {
        readState().then(initial => {
            const updateCount = initial.availableUpdates.length;
            expect(initial.installedModules.filter(module => module.startsWith('security-updates/')), 'security-updates').to.be.empty;
            expect(updateCount, 'updates that the store offers on this server').to.be.greaterThan(1);
            // A fall back to every update would be above the limit: the job would fail, and install nothing here either
            const limit = updateCount - 1;
            configure({maxModulesToUpdate: String(limit), updateModulesInBackgroundSecurityOnly: 'true'});
            waitForState(`the limit ${limit}`, state => state.maxModulesToUpdate === limit);

            schedule(everyTenSeconds);
            waitForJobs('a job that ran', jobs => Boolean(jobs[0]?.ended)).then(jobs => {
                expect(jobs[0].error, 'error of the job').to.equal(null);
            });
            unschedule();
            waitForState('an answer', () => true).then(state => {
                expect(state.installedModules, 'installed modules').to.have.members(initial.installedModules);
            });
        });
    });

    it('proposes no update of a module that excludedModules names exactly', () => {
        readState().then(({availableUpdates}) => {
            expect(availableUpdates, 'updates that the store offers on this server').to.not.be.empty;
            const excluded = availableUpdates[0].split('/')[0];
            const others = availableUpdates.filter(update => !update.startsWith(`${excluded}/`));
            configure({excludedModules: `${defaultExcludedModules}, ${excluded}`});
            waitForState(`the updates without ${excluded}`, state => Cypress._.isEqual([...state.availableUpdates].sort(), [...others].sort()));
        });
    });
});
