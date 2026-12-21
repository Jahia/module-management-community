/**
 * An update is never proposed for a module when a higher version of that module is installed next to it.
 *
 * Digitall installs legacy-default-components 1.0.0. The spec installs 1.3.0 next to it, not started, then checks the
 * updates against the store again: 1.0.0 must not be offered the latest version of the store, which is not higher
 * than 1.3.0.
 */
import {BUNDLE_ACTIVE, installedVersions, waitForInstalledVersions} from '../support/installedModules';

describe('Updates of a module with a higher version installed next to it', () => {
    const moduleName = 'legacy-default-components';
    const lowVersion = '1.0.0';
    const highVersion = '1.3.0';
    const nexus = 'https://devtools.jahia.com/nexus/content/groups/public/@id=Public';

    const availableUpdates = (): Cypress.Chainable<string[]> => {
        cy.executeGroovy('groovy/refreshAvailableUpdates.groovy', {});
        return cy.apollo({queryFile: 'graphql/query/getAvailableUpdates.graphql'})
            .then(response => (response?.data?.admin?.modulesManagement?.availableUpdates ?? []) as string[]);
    };

    const updatesOfLowVersion = (updates: string[]) => updates.filter(update => update.startsWith(`${moduleName}/${lowVersion} `));

    const uninstallHighVersion = () => {
        cy.apollo({
            queryFile: 'graphql/query/getBundleDetails.graphql',
            variables: {name: moduleName, version: highVersion}
        }).then(response => {
            const bundleId = response?.data?.admin?.modulesManagement?.bundle?.bundleId;
            if (bundleId !== null && bundleId !== undefined) {
                cy.apollo({queryFile: 'graphql/mutation/uninstallBundle.graphql', variables: {bundleId}});
            }
        });
    };

    before(() => {
        uninstallHighVersion();
        waitForInstalledVersions(moduleName, [`${lowVersion}:${BUNDLE_ACTIVE}`]);
    });

    after(() => {
        uninstallHighVersion();
        waitForInstalledVersions(moduleName, [`${lowVersion}:${BUNDLE_ACTIVE}`]);
        availableUpdates();
    });

    it(`proposes an update of ${moduleName} ${lowVersion} when it is the only version installed`, () => {
        availableUpdates().then(updates => {
            expect(updatesOfLowVersion(updates), `an update of ${moduleName} ${lowVersion}`).to.have.length(1);
        });
    });

    it(`proposes no update of ${lowVersion} once ${highVersion} is installed next to it`, () => {
        cy.runProvisioningScript({
            script: [
                {addMavenRepository: nexus},
                {installBundle: `mvn:org.jahia.modules/${moduleName}/${highVersion}`, autoStart: false}
            ]
        });
        cy.waitUntil(() => installedVersions(moduleName).then(versions => versions.some(entry => entry.startsWith(`${highVersion}:`))), {
            timeout: 60000,
            interval: 2000,
            errorMsg: `${moduleName} ${highVersion} was not installed`
        });
        installedVersions(moduleName).then(versions => {
            expect(versions, `${lowVersion} still active`).to.include(`${lowVersion}:${BUNDLE_ACTIVE}`);
        });
        availableUpdates().then(updates => {
            expect(updatesOfLowVersion(updates), `updates of ${moduleName} ${lowVersion}`).to.deep.equal([]);
        });
    });
});
