/**
 * End-to-end tests for the Upload/Deploy and Export/Snapshot functionality
 * in the Module Management Community admin app.
 *
 * Upload dialog  — Deploy a single .jar module or import a .zip snapshot archive.
 * Export dialog  — Export a snapshot ZIP of currently-installed Jahia modules.
 * Generate script dialog — Generate a provisioning YAML/cURL script.
 * DryRun result dialog  — YAML ↔ cURL view toggle after generating a script.
 *
 * Section 12 deploys two versions of one small sample Jahia module, built in the browser by
 * support/snapshotArchive.ts, through the Upload dialog.
 */
import {buildArchive, sampleBundle} from '../support/snapshotArchive';
import {deployFromUploadDialog, forceRetryFromUploadDialog} from '../support/moduleUpload';
import {BUNDLE_ACTIVE, manifestHeader, waitForInstalledVersions, waitForManifestHeader} from '../support/installedModules';

describe('Upload / Download module functionality', () => {
    const adminPath = '/jahia/administration/module-management-community';
    const root = '#module-management-community-root';
    const nameFilterPlaceholder = 'Filter by bundle symbolic name';

    const SAMPLE_MODULE = 'org.jahia.test.upload-sample';
    const SAMPLE_VERSION_1 = '3.4.0';
    const SAMPLE_VERSION_2 = '3.3.0';

    // ---------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------

    const visitPage = () => {
        cy.login();
        cy.visit(adminPath);
        cy.get(root, {timeout: 10000}).should('be.visible');
    };

    /** Open the ⋮ more-actions menu of the action bar */
    const openMoreActionsMenu = () => {
        cy.get('[data-testid="more-actions-btn"]').click();
    };

    /** Type a name in the name filter, which is always open in the filter row */
    const filterByName = (name: string) => {
        cy.get(`input[placeholder="${nameFilterPlaceholder}"]`).clear();
        cy.get(`input[placeholder="${nameFilterPlaceholder}"]`).type(name);
    };

    const openUploadDialog = () => {
        cy.get('[data-testid="upload-module-btn"]').click();
        cy.get('[data-testid="upload-module-dialog"]').should('be.visible');
    };

    const openExportDialog = () => {
        openMoreActionsMenu();
        cy.contains('Export snapshot').click();
        cy.get('[data-testid="export-modules-dialog"]').should('be.visible');
    };

    const openGenerateScriptDialog = () => {
        openMoreActionsMenu();
        cy.contains('Generate provisioning script').click();
        cy.get('[data-testid="generate-script-dialog"]').should('be.visible');
    };

    const uninstallModule = (moduleName: string, version: string) => {
        cy.apollo({
            queryFile: 'graphql/query/getBundleDetails.graphql',
            variables: {name: moduleName, version}
        }).then(response => {
            const bundleId = response?.data?.admin?.modulesManagement?.bundle?.bundleId;
            if (bundleId !== null && bundleId !== undefined) {
                cy.apollo({
                    queryFile: 'graphql/mutation/uninstallBundle.graphql',
                    variables: {bundleId}
                });
            }
        });
    };

    // ===========================================================================
    // 11. UPLOAD / DEPLOY MODULE DIALOG — UI structure
    // ===========================================================================

    describe('Deploy Module dialog — UI structure', () => {
        beforeEach(visitPage);

        it('renders the "Upload module" button in the action bar', () => {
            cy.get('[role="toolbar"]').contains('button', 'Upload module').should('be.visible');
        });

        it('opens the "Deploy / Import module" dialog via the action bar', () => {
            openUploadDialog();
            cy.get('[data-testid="upload-module-dialog"]').within(() => {
                cy.contains('Deploy / Import module').should('be.visible');
            });
        });

        it('defaults to JAR mode with "Deploy single module (.jar / .tgz)" selected', () => {
            openUploadDialog();
            cy.get('[data-testid="upload-module-dialog"]').within(() => {
                cy.get('input[type="radio"][value="jar"]').should('be.checked');
                // Label key label.upload.mode.jar — covers .tgz too, since JS modules ship as tarballs
                cy.contains('Deploy single module (.jar / .tgz)').should('be.visible');
            });
        });

        it('shows both JAR and ZIP mode radio buttons', () => {
            openUploadDialog();
            cy.get('[data-testid="upload-module-dialog"]').within(() => {
                cy.get('input[type="radio"][value="jar"]').should('exist');
                cy.get('input[type="radio"][value="zip"]').should('exist');
            });
        });

        it('shows a drop zone with JAR/TGZ hint text in JAR mode', () => {
            openUploadDialog();
            cy.get('[data-testid="upload-module-dialog"]').within(() => {
                // Label key label.upload.dialog.dropzone
                cy.contains('Drag & drop a .jar or .tgz file here').should('be.visible');
            });
        });

        it('"Deploy" button is disabled when no file is selected', () => {
            openUploadDialog();
            cy.get('[data-testid="upload-module-dialog"]').within(() => {
                cy.contains('button', 'Deploy').should('be.disabled');
            });
        });

        it('"Cancel" button closes the dialog without deploying', () => {
            openUploadDialog();
            cy.get('[data-testid="upload-module-dialog"]').within(() => {
                cy.contains('button', 'Cancel').click();
            });
            cy.get('[data-testid="upload-module-dialog"]').should('not.exist');
        });

        it('switching to ZIP mode changes the drop zone hint and button label to "Import"', () => {
            openUploadDialog();
            cy.get('[data-testid="upload-module-dialog"]').within(() => {
                cy.get('input[type="radio"][value="zip"]').click();
                cy.contains('Drag & drop a snapshot archive (.zip)').should('be.visible');
                cy.contains('button', 'Import').should('be.disabled');
            });
        });

        it('switching back to JAR mode restores the "Deploy" button label', () => {
            openUploadDialog();
            cy.get('[data-testid="upload-module-dialog"]').within(() => {
                cy.get('input[type="radio"][value="zip"]').click();
                cy.get('input[type="radio"][value="jar"]').click();
                cy.contains('button', 'Deploy').should('be.disabled');
            });
        });

        it('ZIP mode shows "Import" button (disabled) and hint text', () => {
            openUploadDialog();
            cy.get('[data-testid="upload-module-dialog"]').within(() => {
                cy.get('input[type="radio"][value="zip"]').click();
                cy.contains('Upload a .zip archive previously generated by').should('be.visible');
            });
        });

        it('file input accepts .jar and .tgz files in JAR mode', () => {
            openUploadDialog();
            cy.get('[data-testid="upload-module-dialog"]')
                .find('input[type="file"]')
                .should('have.attr', 'accept', '.jar,.tgz');
        });

        it('file input accepts only .zip files in ZIP mode', () => {
            openUploadDialog();
            cy.get('[data-testid="upload-module-dialog"]').within(() => {
                cy.get('input[type="radio"][value="zip"]').click();
                cy.get('input[type="file"]').should('have.attr', 'accept', '.zip');
            });
        });
    });

    // ===========================================================================
    // 12. DEPLOY TWO VERSIONS OF ONE MODULE FROM THE UPLOAD DIALOG
    // ===========================================================================

    describe(`Deploy two versions of ${SAMPLE_MODULE} from the Upload dialog`, () => {
        /** Deploys a version from the Upload dialog and checks the answer of the server */
        const uploadSample = (version: string, expectedMessage: string) => {
            const fileName = `${SAMPLE_MODULE}-${version}.jar`;
            openUploadDialog();
            deployFromUploadDialog(fileName, sampleBundle(SAMPLE_MODULE, version)).then(answer => {
                expect(answer.status).to.equal(200);
                expect(answer.message).to.equal(expectedMessage);
            });
        };

        const removeSample = () => {
            uninstallModule(SAMPLE_MODULE, SAMPLE_VERSION_1);
            uninstallModule(SAMPLE_MODULE, SAMPLE_VERSION_2);
        };

        before(removeSample);
        after(removeSample);

        it(`deploys ${SAMPLE_MODULE} v${SAMPLE_VERSION_1} via the Upload dialog and starts it`, () => {
            visitPage();
            uploadSample(SAMPLE_VERSION_1, `Module ${SAMPLE_MODULE}-${SAMPLE_VERSION_1}.jar deployed successfully`);
            waitForInstalledVersions(SAMPLE_MODULE, [`${SAMPLE_VERSION_1}:${BUNDLE_ACTIVE}`]);
        });

        it(`lists ${SAMPLE_MODULE} v${SAMPLE_VERSION_1} in the installed modules table`, () => {
            visitPage();
            filterByName(SAMPLE_MODULE);
            cy.contains('tr', SAMPLE_MODULE, {timeout: 15000}).should('be.visible');
            cy.get('tbody').should('contain.text', SAMPLE_VERSION_1);
        });

        it(`answers that ${SAMPLE_MODULE} is already installed when v${SAMPLE_VERSION_2} is uploaded after v${SAMPLE_VERSION_1}`, () => {
            visitPage();
            uploadSample(SAMPLE_VERSION_2,
                `Module ${SAMPLE_MODULE}-${SAMPLE_VERSION_2}.jar is already installed in this version or a more recent one`);
        });

        it(`keeps ${SAMPLE_MODULE} v${SAMPLE_VERSION_1} and does not install v${SAMPLE_VERSION_2}`, () => {
            waitForInstalledVersions(SAMPLE_MODULE, [`${SAMPLE_VERSION_1}:${BUNDLE_ACTIVE}`]);
            visitPage();
            filterByName(SAMPLE_MODULE);
            cy.contains('tr', SAMPLE_MODULE, {timeout: 15000}).should('be.visible');
            cy.get('tbody').should('contain.text', SAMPLE_VERSION_1);
            cy.get('tbody').should('not.contain.text', SAMPLE_VERSION_2);
        });
    });

    // ===========================================================================
    // 12b. UPLOAD AN INSTALLED VERSION: SKIPPED AS A WARNING, THEN FORCED
    // ===========================================================================

    describe('Upload of an installed version: skipped as a warning, reinstalled with Force update', () => {
        const REUPLOAD_MODULE = 'org.jahia.test.upload-again';
        const REUPLOAD_VERSION = '2.0.0';
        const FILE_NAME = `${REUPLOAD_MODULE}-${REUPLOAD_VERSION}.jar`;
        // Two builds of the same version, told apart by a manifest header
        const BUILD_HEADER = 'X-Upload-Build';
        const build = (name: string) => sampleBundle(REUPLOAD_MODULE, REUPLOAD_VERSION, 'module', [`${BUILD_HEADER}: ${name}`]);

        const removeReuploadModule = () => uninstallModule(REUPLOAD_MODULE, REUPLOAD_VERSION);

        before(removeReuploadModule);
        after(removeReuploadModule);

        it('deploys the first build of the version', () => {
            visitPage();
            openUploadDialog();
            deployFromUploadDialog(FILE_NAME, build('first')).then(answer => {
                expect(answer.status).to.equal(200);
                expect(answer.skipped).to.equal(false);
            });
            waitForInstalledVersions(REUPLOAD_MODULE, [`${REUPLOAD_VERSION}:${BUNDLE_ACTIVE}`]);
            waitForManifestHeader(REUPLOAD_MODULE, REUPLOAD_VERSION, BUILD_HEADER, 'first');
        });

        it('answers skipped and shows a warning, not a success, when the same version is uploaded again', () => {
            visitPage();
            openUploadDialog();
            deployFromUploadDialog(FILE_NAME, build('second')).then(answer => {
                expect(answer.status).to.equal(200);
                expect(answer.skipped).to.equal(true);
                expect(answer.message).to.equal(`Module ${FILE_NAME} is already installed in this version or a more recent one`);
            });
            cy.get('[data-testid="upload-module-dialog"]').within(() => {
                cy.get('[role="status"]').should('have.attr', 'data-status', 'skipped')
                    .and('contain.text', 'Not deployed:')
                    .and('not.contain.text', '✅');
                cy.get('[role="status"] [role="img"]').should('have.attr', 'aria-label', 'Warning');
                cy.get('[role="alert"]').should('not.contain.text', 'Not deployed:');
                cy.get('[data-focus="close"]').should('have.focus').click();
            });
            cy.get('[data-testid="upload-module-dialog"]').should('not.exist');
            cy.contains('Not deployed:').should('be.visible');
            cy.contains('Module deployed successfully').should('not.exist');
            // The installed bundle is still the first build
            manifestHeader(REUPLOAD_MODULE, REUPLOAD_VERSION, BUILD_HEADER).should('equal', 'first');
        });

        it('offers Force update in the jar and zip modes only, unchecked after a mode change', () => {
            visitPage();
            openUploadDialog();
            cy.get('[data-testid="upload-module-dialog"]').within(() => {
                cy.get('[data-testid="upload-force-update"]').should('not.be.checked').check();
                cy.get('[data-testid="upload-force-update"]').should('have.attr', 'aria-describedby').then(id => {
                    cy.get(`#${id}`).should('contain.text', 'Redeploys even when this version is already installed');
                });
                cy.contains('label', 'Force update (reinstall the same version)').should('be.visible');
                cy.get('input[type="radio"][value="zip"]').click();
                cy.get('[data-testid="upload-force-update"]').should('not.be.checked');
                cy.get('input[type="radio"][value="yaml"]').click();
                cy.get('[data-testid="upload-force-update"]').should('not.exist');
                cy.contains('set forceUpdate: true in the script').should('be.visible');
            });
        });

        it('reinstalls the same version when Force update is checked', () => {
            visitPage();
            openUploadDialog();
            deployFromUploadDialog(FILE_NAME, build('second'), true).then(answer => {
                expect(answer.status).to.equal(200);
                expect(answer.skipped).to.equal(false);
                expect(answer.message).to.equal(`Module ${FILE_NAME} deployed successfully`);
            });
            // The bundle now holds the second build, and runs
            waitForManifestHeader(REUPLOAD_MODULE, REUPLOAD_VERSION, BUILD_HEADER, 'second');
            waitForInstalledVersions(REUPLOAD_MODULE, [`${REUPLOAD_VERSION}:${BUNDLE_ACTIVE}`]);
        });

        /** Uploads a build that is skipped, then presses "Force update and retry" in the result */
        const skipThenForceRetry = (fileName: string, contents: Buffer, deployedMessage: string) => {
            visitPage();
            openUploadDialog();
            deployFromUploadDialog(fileName, contents).then(answer => {
                expect(answer.skipped).to.equal(true);
            });
            cy.get('[data-testid="upload-module-dialog"]').within(() => {
                cy.get('[role="status"]').should('have.attr', 'data-status', 'skipped');
                cy.contains('button', 'Force update and retry').should('be.visible')
                    .and('have.attr', 'data-testid', 'upload-force-retry')
                    .and('not.have.attr', 'disabled');
                cy.get('[role="status"]').should('contain.text', 'use Force update and retry');
            });
            forceRetryFromUploadDialog().then(answer => {
                expect(answer.status).to.equal(200);
                expect(answer.skipped).to.equal(false);
                expect(answer.message).to.equal(deployedMessage);
            });
            // The result is announced in the status region, and focus moves to its Close button
            cy.get('[data-testid="upload-module-dialog"]').within(() => {
                cy.get('[role="status"]').should('have.attr', 'data-status', 'success')
                    .and('contain.text', deployedMessage);
                cy.get('[data-testid="upload-force-retry"]').should('not.exist');
                cy.get('[data-focus="close"]').should('have.focus').click();
            });
        };

        it('offers Force update and retry after a skipped jar upload, and reinstalls the same file with it', () => {
            skipThenForceRetry(FILE_NAME, build('third'), `Module ${FILE_NAME} deployed successfully`);
            waitForManifestHeader(REUPLOAD_MODULE, REUPLOAD_VERSION, BUILD_HEADER, 'third');
            waitForInstalledVersions(REUPLOAD_MODULE, [`${REUPLOAD_VERSION}:${BUNDLE_ACTIVE}`]);
        });

        it('offers Force update and retry after a skipped archive import, and reimports the same archive with it', () => {
            const archiveName = 'upload-again-snapshot.zip';
            const archive = buildArchive([
                {name: `bundles/${FILE_NAME}`, data: build('fourth')},
                {name: 'provisioning.yaml', data: ['- installBundle:', `  - url: '\${archiveRoot}/bundles/${FILE_NAME}'`, '  autoStart: true', ''].join('\n')}
            ]);
            skipThenForceRetry(archiveName, archive, `Archive '${archiveName}' imported successfully (1 bundle(s) deployed, 0 already installed)`);
            waitForManifestHeader(REUPLOAD_MODULE, REUPLOAD_VERSION, BUILD_HEADER, 'fourth');
            waitForInstalledVersions(REUPLOAD_MODULE, [`${REUPLOAD_VERSION}:${BUNDLE_ACTIVE}`]);
        });
    });

    // ===========================================================================
    // 13. EXPORT / SNAPSHOT DIALOG — UI structure
    // ===========================================================================

    describe('Export Snapshot dialog — UI structure', () => {
        beforeEach(visitPage);

        it('shows "Export snapshot" option in the more-actions menu', () => {
            openMoreActionsMenu();
            cy.contains('Export snapshot').should('be.visible');
        });

        it('opens the "Export module snapshot" dialog via the more-actions menu', () => {
            openExportDialog();
            cy.get('[data-testid="export-modules-dialog"]').within(() => {
                cy.contains('Export module snapshot').should('be.visible');
            });
        });

        it('shows "Bundle types to include" section with three checkboxes', () => {
            openExportDialog();
            cy.get('[data-testid="export-modules-dialog"]').within(() => {
                cy.contains('Bundle types to include').should('be.visible');
                cy.contains('Modules').should('be.visible');
                cy.contains('System modules').should('be.visible');
                cy.contains('Template sets').should('be.visible');
            });
        });

        it('all three type checkboxes are checked by default', () => {
            openExportDialog();
            cy.get('[data-testid="export-modules-dialog"]').within(() => {
                cy.contains('label', 'Modules').find('input[type="checkbox"]').should('be.checked');
                cy.contains('label', 'System modules').find('input[type="checkbox"]').should('be.checked');
                cy.contains('label', 'Template sets').find('input[type="checkbox"]').should('be.checked');
            });
        });

        it('cannot deselect all checkboxes — last checked one remains checked', () => {
            openExportDialog();
            cy.get('[data-testid="export-modules-dialog"]').within(() => {
                cy.contains('label', 'Modules').click();
                cy.contains('label', 'System modules').click();
                // The last checked type is disabled, and moonstone sets pointer-events: none on it
                cy.contains('label', 'Template sets').click({force: true});
                cy.contains('label', 'Template sets').find('input[type="checkbox"]').should('be.checked');
            });
        });

        it('shows the "Embed all JAR files in the archive" toggle', () => {
            openExportDialog();
            cy.get('[data-testid="export-modules-dialog"]').within(() => {
                cy.contains('Embed all JAR files in the archive').should('be.visible');
            });
        });

        it('shows "Preview YAML", "Cancel", and "Download archive" action buttons', () => {
            openExportDialog();
            cy.get('[data-testid="export-modules-dialog"]').within(() => {
                cy.contains('button', 'Preview YAML').should('be.visible').and('not.be.disabled');
                cy.contains('button', 'Cancel').should('be.visible');
                cy.contains('button', 'Download archive').should('be.visible').and('not.be.disabled');
            });
        });

        it('"Cancel" button closes the export dialog', () => {
            openExportDialog();
            cy.get('[data-testid="export-modules-dialog"]').within(() => {
                cy.contains('button', 'Cancel').click();
            });
            cy.get('[data-testid="export-modules-dialog"]').should('not.exist');
        });

        it('"Preview YAML" fetches and displays generated provisioning.yaml content', () => {
            openExportDialog();
            cy.get('[data-testid="export-modules-dialog"]').within(() => {
                cy.contains('button', 'Preview YAML').click();
                cy.contains('Generated provisioning.yaml', {timeout: 30000}).should('be.visible');
                cy.get('pre').should('be.visible').and('not.be.empty');
            });
        });
    });

    // ===========================================================================
    // 14. EXPORT — download integration tests
    // ===========================================================================

    describe('Export Snapshot — download', () => {
        const stubExport = () => {
            cy.intercept('GET', '**/modules/module-management-community/export*', {
                statusCode: 200,
                headers: {
                    'Content-Type': 'application/zip',
                    'Content-Disposition': 'attachment; filename="module-snapshot-test.zip"'
                },
                body: 'stub'
            }).as('exportRequest');
        };

        it('"Download archive" triggers a GET request to the export endpoint', () => {
            visitPage();
            stubExport();
            openExportDialog();
            cy.get('[data-testid="export-modules-dialog"]').within(() => {
                cy.contains('button', 'Download archive').click();
            });
            cy.wait('@exportRequest').then(interception => {
                expect(interception.request.url).to.include('types=');
                expect(interception.request.url).to.include('embedAll=');
                expect(interception.response.statusCode).to.be.oneOf([200, 204]);
            });
            // The dialog closes once the browser has saved the download, which can take longer than the default wait
            cy.get('[data-testid="export-modules-dialog"]', {timeout: 60000}).should('not.exist');
        });

        it('export URL includes all three types when all checkboxes are checked', () => {
            visitPage();
            stubExport();
            openExportDialog();
            cy.get('[data-testid="export-modules-dialog"]').within(() => {
                cy.contains('button', 'Download archive').click();
            });
            cy.wait('@exportRequest').then(interception => {
                const url = decodeURIComponent(interception.request.url);
                expect(url).to.include('module');
                expect(url).to.include('system');
                expect(url).to.include('templatesSet');
            });
        });

        it('unchecking "System modules" removes "system" from the export URL', () => {
            visitPage();
            stubExport();
            openExportDialog();
            cy.get('[data-testid="export-modules-dialog"]').within(() => {
                cy.contains('label', 'System modules').click();
                cy.contains('button', 'Download archive').click();
            });
            cy.wait('@exportRequest').then(interception => {
                const url = decodeURIComponent(interception.request.url);
                expect(url).to.not.include('system');
            });
        });

        it('export URL contains embedAll=true when embed toggle is on (default)', () => {
            visitPage();
            stubExport();
            openExportDialog();
            cy.get('[data-testid="export-modules-dialog"]').within(() => {
                cy.contains('button', 'Download archive').click();
            });
            cy.wait('@exportRequest').then(interception => {
                expect(interception.request.url).to.include('embedAll=true');
            });
        });

        it('"Download archive" downloads a non-empty archive from the server', () => {
            visitPage();
            cy.intercept('GET', '**/modules/module-management-community/export*').as('exportDownload');
            openExportDialog();
            cy.get('[data-testid="export-modules-dialog"]').within(() => {
                // Without the JAR files the archive stays small
                cy.get('[data-testid="embed-all-toggle"]').click({force: true});
                cy.contains('button', 'Download archive').click();
            });
            cy.wait('@exportDownload', {timeout: 60000}).its('response.statusCode').should('equal', 200);
            cy.get('[data-testid="export-modules-dialog"]', {timeout: 60000}).should('not.exist');
            const fileName = `module-snapshot-${new Date().toISOString().split('T')[0]}.zip`;
            cy.readFile(`${Cypress.config('downloadsFolder')}/${fileName}`, 'binary', {timeout: 30000}).should(archive => {
                expect(archive.length, 'size of the archive').to.be.greaterThan(22);
                // A zip file starts with the local file header signature
                expect(archive.slice(0, 2), 'zip signature').to.equal('PK');
            });
        });

        it('export URL contains embedAll=false when embed toggle is turned off', () => {
            visitPage();
            stubExport();
            openExportDialog();
            cy.get('[data-testid="export-modules-dialog"]').within(() => {
                cy.get('[data-testid="embed-all-toggle"]').click({force: true});
                cy.contains('button', 'Download archive').click();
            });
            cy.wait('@exportRequest').then(interception => {
                expect(interception.request.url).to.include('embedAll=false');
            });
        });
    });

    // ===========================================================================
    // 15. GENERATE PROVISIONING SCRIPT DIALOG — UI structure
    // ===========================================================================

    describe('Generate provisioning script dialog — UI structure', () => {
        beforeEach(visitPage);

        it('shows "Generate provisioning script" option in the more-actions menu', () => {
            openMoreActionsMenu();
            cy.contains('Generate provisioning script').should('be.visible');
        });

        it('opens the generate script dialog via the more-actions menu', () => {
            openGenerateScriptDialog();
            cy.get('[data-testid="generate-script-dialog"]').within(() => {
                cy.contains('Generate provisioning script').should('be.visible');
            });
        });

        it('shows type filter checkboxes for Modules, System and Template sets', () => {
            openGenerateScriptDialog();
            cy.get('[data-testid="generate-script-dialog"]').within(() => {
                cy.contains('Modules').should('be.visible');
                cy.contains('System').should('be.visible');
                cy.contains('Template sets').should('be.visible');
            });
        });

        it('shows a module list with at least one entry after loading', () => {
            openGenerateScriptDialog();
            cy.get('[data-testid="generate-script-dialog"]').within(() => {
                // The module list renders checkboxes — wait for content to load
                cy.get('input[type="checkbox"]', {timeout: 15000}).should('have.length.at.least', 1);
            });
        });

        it('shows "Select all" and "Clear all" buttons', () => {
            openGenerateScriptDialog();
            cy.get('[data-testid="generate-script-dialog"]').within(() => {
                cy.contains('button', 'Select all').should('be.visible');
                cy.contains('button', 'Clear all').should('be.visible');
            });
        });

        it('shows a selection summary line with counts', () => {
            openGenerateScriptDialog();
            cy.get('[data-testid="generate-script-dialog"]').within(() => {
                cy.contains(/\d+ of \d+ modules selected/, {timeout: 15000}).should('be.visible');
            });
        });

        it('"Generate script" button is enabled when modules are selected', () => {
            openGenerateScriptDialog();
            cy.get('[data-testid="generate-script-dialog"]').within(() => {
                // Default: all non-SNAPSHOT modules pre-selected
                cy.contains('button', 'Generate script', {timeout: 15000}).should('not.be.disabled');
            });
        });

        it('"Generate script" button is disabled after "Clear all" is clicked', () => {
            openGenerateScriptDialog();
            cy.get('[data-testid="generate-script-dialog"]').within(() => {
                cy.contains('button', 'Clear all', {timeout: 15000}).click();
                cy.contains('button', 'Generate script').should('be.disabled');
            });
        });

        it('"Select all" re-enables the "Generate script" button', () => {
            openGenerateScriptDialog();
            cy.get('[data-testid="generate-script-dialog"]').within(() => {
                cy.contains('button', 'Clear all', {timeout: 15000}).click();
                cy.contains('button', 'Generate script').should('be.disabled');
                cy.contains('button', 'Select all').click();
                cy.contains('button', 'Generate script').should('not.be.disabled');
            });
        });

        it('shows a search input to filter modules by name', () => {
            openGenerateScriptDialog();
            cy.get('[data-testid="generate-script-dialog"]').within(() => {
                cy.get('input[type="text"]').should('be.visible');
            });
        });

        it('"Cancel" button closes the dialog', () => {
            openGenerateScriptDialog();
            cy.get('[data-testid="generate-script-dialog"]').within(() => {
                cy.contains('button', 'Cancel').click();
            });
            cy.get('[data-testid="generate-script-dialog"]').should('not.exist');
        });
    });

    // ===========================================================================
    // 16. DRYRUN RESULT DIALOG — YAML and cURL views (via Generate script)
    // ===========================================================================

    describe('DryRun result dialog — YAML and cURL views', () => {
        /**
         * Opens the Generate script dialog, waits for modules to load, generates
         * the script and waits for the result dialog. Requires at least one
         * non-SNAPSHOT module installed on the Jahia instance.
         */
        const openResultDialog = () => {
            visitPage();
            openGenerateScriptDialog();
            cy.get('[data-testid="generate-script-dialog"]').within(() => {
                cy.contains('button', 'Generate script', {timeout: 15000}).should('not.be.disabled').click();
            });
            cy.get('[data-testid="dryrun-result-dialog"]', {timeout: 30000}).should('be.visible');
        };

        it('clicking "Generate script" opens the result dialog', () => {
            openResultDialog();
            cy.get('[data-testid="dryrun-result-dialog"]').should('be.visible');
        });

        it('result dialog defaults to YAML view with provisioning content in a <pre>', () => {
            openResultDialog();
            cy.get('[data-testid="dryrun-result-dialog"]').within(() => {
                cy.contains('YAML').should('be.visible');
                cy.get('pre').scrollIntoView();
                cy.get('pre').should('exist').and('not.be.empty');
            });
        });

        it('result dialog has a cURL tab button', () => {
            openResultDialog();
            cy.get('[data-testid="dryrun-result-dialog"]').within(() => {
                cy.contains('cURL').should('be.visible');
            });
        });

        it('switching to cURL view shows a curl command in the <pre>', () => {
            openResultDialog();
            cy.get('[data-testid="dryrun-result-dialog"]').within(() => {
                cy.contains('cURL').click();
                cy.get('pre').should('contain.text', 'curl');
            });
        });

        it('switching back from cURL to YAML restores provisioning YAML content', () => {
            openResultDialog();
            cy.get('[data-testid="dryrun-result-dialog"]').within(() => {
                cy.contains('cURL').click();
                cy.contains('YAML').click();
                cy.get('pre').should('contain.text', 'installOrUpgradeBundle');
            });
        });

        it('shows a "Copy YAML" action button in YAML view', () => {
            openResultDialog();
            cy.get('[data-testid="dryrun-result-dialog"]').within(() => {
                cy.contains('button', 'Copy YAML').should('be.visible');
            });
        });

        it('shows a "Download .yaml" button in YAML view', () => {
            openResultDialog();
            cy.get('[data-testid="dryrun-result-dialog"]').within(() => {
                cy.contains('button', 'Download .yaml').should('be.visible');
            });
        });

        it('download button label changes to ".sh" when in cURL view', () => {
            openResultDialog();
            cy.get('[data-testid="dryrun-result-dialog"]').within(() => {
                cy.contains('cURL').click();
                cy.contains('button', 'Download .sh').should('be.visible');
            });
        });

        it('"Close" button closes the result dialog', () => {
            openResultDialog();
            cy.get('[data-testid="dryrun-result-dialog"]').within(() => {
                cy.contains('button', 'Close').click();
            });
            cy.get('[data-testid="dryrun-result-dialog"]').should('not.exist');
        });
    });
});
