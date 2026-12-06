/**
 * End-to-end tests for the calls that the admin UI makes to the export and upload endpoints.
 *
 * The tests sign in through the browser as root and drive the real dialogs, with no stubbed
 * answer: the export dialog downloads a real archive, the upload dialog deploys a small Jahia
 * module, and a version stored by the module manager is installed again. The answers of the
 * uploads are read from the requests and the installed state from GraphQL, because the admin
 * shell may re-render and close the dialog when the bundles change. A session request is
 * accepted when it is a script call of a page of the server (X-Requested-With header and an
 * Origin that names the server); the last tests check the answers to other session requests.
 */
import {sampleBundle} from '../support/snapshotArchive';
import {deployFromUploadDialog} from '../support/moduleUpload';

describe('Admin UI calls to the module endpoints', () => {
    const adminPath = '/jahia/administration/module-management-community';
    const root = '#module-management-community-root';
    const exportPath = '/modules/module-management-community/export';
    const uploadPath = '/modules/module-management-community/upload';
    const origin = new URL(Cypress.config('baseUrl')).origin;
    const otherOrigin = 'https://other.example.org';

    const UPLOADED = 'org.jahia.test.ui-upload';
    const FIRST = '1.0.0';
    const SECOND = '1.1.0';
    // OSGi Bundle.ACTIVE, as installedModules reports it after the version
    const BUNDLE_ACTIVE = 32;

    const visitPage = () => {
        cy.login();
        cy.visit(adminPath);
        cy.get(root, {timeout: 10000}).should('be.visible');
    };

    /** Installed "version:state" entries of a bundle, e.g. "1.0.0:32" */
    const installedVersions = (symbolicName: string): Cypress.Chainable<string[]> =>
        cy.apollo({queryFile: 'graphql/query/getInstalledModules.graphql'})
            .then(response => ((response?.data?.admin?.modulesManagement?.installedModules ?? []) as string[])
                .filter(entry => entry.startsWith(`${symbolicName}/`))
                .map(entry => entry.substring(symbolicName.length + 1)));

    const started = (version: string) => `${version}:${BUNDLE_ACTIVE}`;

    const bundleDetails = (name: string, version: string) =>
        cy.apollo({queryFile: 'graphql/query/getBundleDetails.graphql', variables: {name, version}})
            .then(response => response?.data?.admin?.modulesManagement?.bundle);

    const removeUploaded = () => {
        [FIRST, SECOND].forEach(version => {
            bundleDetails(UPLOADED, version).then(bundle => {
                if (bundle?.bundleId !== null && bundle?.bundleId !== undefined) {
                    cy.apollo({queryFile: 'graphql/mutation/uninstallBundle.graphql', variables: {bundleId: bundle.bundleId}});
                }
            });
        });
    };

    /** Deploys a version from the Upload dialog and checks the answer of the server */
    const uploadThroughDialog = (version: string) => {
        const fileName = `${UPLOADED}-${version}.jar`;
        cy.get('[data-testid="upload-module-btn"]').click();
        deployFromUploadDialog(fileName, sampleBundle(UPLOADED, version)).then(answer => {
            expect(answer.status).to.equal(200);
            expect(answer.message).to.equal(`Module ${fileName} deployed successfully`);
        });
    };

    before(removeUploaded);
    after(removeUploaded);

    it('downloads a real snapshot archive from the export dialog', () => {
        const fileName = `module-snapshot-${new Date().toISOString().split('T')[0]}.zip`;
        const downloaded = `${Cypress.config('downloadsFolder')}/${fileName}`;
        visitPage();
        cy.get('[data-testid="more-actions-btn"]').click();
        cy.contains('Export snapshot').click();
        cy.get('[data-testid="export-modules-dialog"]').should('be.visible').within(() => {
            // Template sets only, to keep the archive small
            cy.contains('label', /^Modules$/).click();
            cy.contains('label', 'System modules').click();
            cy.contains('button', 'Download archive').click();
        });
        cy.get('[data-testid="export-modules-dialog"]', {timeout: 60000}).should('not.exist');

        cy.readFile(downloaded, null, {timeout: 30000}).then((bytes: Buffer) => {
            const archive = Cypress.Buffer.from(bytes);
            expect(archive.subarray(0, 2).toString('latin1'), 'ZIP signature').to.equal('PK');
            expect(archive.includes('provisioning.yaml'), 'archive holds provisioning.yaml').to.equal(true);
            expect(archive.includes('bundles/templates-system-'), 'archive embeds templates-system').to.equal(true);
        });
    });

    it('deploys a module jar from the upload dialog', () => {
        visitPage();
        uploadThroughDialog(FIRST);
        installedVersions(UPLOADED).should('deep.equal', [started(FIRST)]);
    });

    it('upgrades the module from the upload dialog and removes the older version', () => {
        visitPage();
        uploadThroughDialog(SECOND);
        installedVersions(UPLOADED).should('deep.equal', [started(SECOND)]);
    });

    it('installs a stored version again and removes the other version', () => {
        bundleDetails(UPLOADED, SECOND).then(bundle => {
            const stored = (bundle?.previousVersions ?? []).find(entry => entry.version === FIRST);
            expect(stored, `stored version ${FIRST}`).to.not.equal(undefined);
            cy.apollo({
                mutationFile: 'graphql/mutation/installBundleFromJcr.graphql',
                variables: {jcrPath: stored.jcrPath}
            }).then(response => {
                expect(response?.data?.admin?.modulesManagement?.installBundleFromJcr).to.contain('installed successfully');
            });
        });
        installedVersions(UPLOADED).should('deep.equal', [started(FIRST)]);
    });

    describe('session requests', () => {
        beforeEach(() => {
            cy.login();
        });

        const exportRequest = (headers: Record<string, string>) => cy.request({
            url: `${exportPath}?types=templatesSet`,
            headers,
            encoding: 'binary',
            failOnStatusCode: false
        });

        it('answers 401 to a session request without the X-Requested-With header', () => {
            exportRequest({Origin: origin}).its('status').should('equal', 401);
            cy.request({
                method: 'POST',
                url: uploadPath,
                headers: {Origin: origin},
                failOnStatusCode: false
            }).its('status').should('equal', 401);
        });

        it('answers 401 to a session script call from another origin', () => {
            exportRequest({'X-Requested-With': 'XMLHttpRequest', Origin: otherOrigin}).its('status').should('equal', 401);
        });

        it('answers 401 to a session script call without Origin or Referer', () => {
            exportRequest({'X-Requested-With': 'XMLHttpRequest'}).its('status').should('equal', 401);
        });

        it('answers the archive to a session script call from the server origin', () => {
            exportRequest({'X-Requested-With': 'XMLHttpRequest', Origin: origin}).then(response => {
                expect(response.status).to.equal(200);
                expect(response.headers['content-type']).to.contain('application/zip');
            });
        });
    });
});
