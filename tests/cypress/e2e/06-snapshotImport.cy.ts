/**
 * End-to-end tests for the snapshot archive import endpoint.
 *
 * An archive produced by the export imports as it is and deploys its bundles again. An archive
 * holds bundle installation entries for the bundles it carries: the import refuses the whole
 * archive when its script holds anything else, and answers an error when a bundle is not deployed.
 *
 * The archives are built in the browser (support/snapshotArchive.ts) and posted by the
 * "postFile" task with HTTP basic authentication, as a provisioning script would post them.
 * The module's API scope applies to requests whose Origin names the Jahia host, so every
 * request sent outside the browser here carries that Origin header.
 */
import {buildArchive, sampleBundle} from '../support/snapshotArchive';

describe('Snapshot archive import', () => {
    const importUrl = `${Cypress.config('baseUrl')}/modules/module-management-community/import`;
    const origin = new URL(Cypress.config('baseUrl')).origin;
    const exportPath = '/modules/module-management-community/export';
    const user = 'root';
    const password: string = Cypress.env('SUPER_USER_PASSWORD');
    const version = '1.0.0';

    const BUNDLE_DEPLOYED = 'org.jahia.test.snapshot-deployed';
    const BUNDLE_WITH_CONFIGURATION = 'org.jahia.test.snapshot-configuration';
    const BUNDLE_WITH_COMMAND = 'org.jahia.test.snapshot-command';
    const BUNDLE_WITH_ESCAPED_COMMAND = 'org.jahia.test.snapshot-escaped-command';
    const BUNDLE_BESIDE_ARCHIVE = 'org.jahia.test.snapshot-beside';
    const BUNDLE_RELATIVE_FILE = 'org.jahia.test.snapshot-relative';
    const BUNDLE_ROUND_TRIP = 'org.jahia.test.snapshot-round-trip';
    const ALL_BUNDLES = [
        BUNDLE_DEPLOYED,
        BUNDLE_WITH_CONFIGURATION,
        BUNDLE_WITH_COMMAND,
        BUNDLE_WITH_ESCAPED_COMMAND,
        BUNDLE_BESIDE_ARCHIVE,
        BUNDLE_RELATIVE_FILE,
        BUNDLE_ROUND_TRIP
    ];

    interface ImportAnswer {
        status: number;
        body: string;
    }

    // ---------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------

    const jarName = (symbolicName: string) => `${symbolicName}-${version}.jar`;

    const installedBundles = (): Cypress.Chainable<string[]> =>
        cy.apollo({queryFile: 'graphql/query/getInstalledModules.graphql'})
            .then(response => (response?.data?.admin?.modulesManagement?.installedBundleTypes ?? []) as string[]);

    const isInstalled = (bundles: string[], symbolicName: string) =>
        bundles.some(entry => entry.startsWith(`${symbolicName}:`));

    const removeBundles = (symbolicNames: string[]) => {
        installedBundles().then(bundles => {
            symbolicNames.filter(name => isInstalled(bundles, name)).forEach(name => {
                cy.apollo({
                    queryFile: 'graphql/query/getBundleDetails.graphql',
                    variables: {name, version}
                }).then(response => {
                    const bundleId = response?.data?.admin?.modulesManagement?.bundle?.bundleId;
                    if (bundleId !== null && bundleId !== undefined) {
                        cy.apollo({queryFile: 'graphql/mutation/uninstallBundle.graphql', variables: {bundleId}});
                    }
                });
            });
        });
    };

    /** Posts an archive to the import endpoint and yields the status and body of the answer */
    const importArchive = (bytes: Uint8Array, fileName: string): Cypress.Chainable<ImportAnswer> =>
        cy.task<ImportAnswer>('postFile', {
            url: importUrl,
            user,
            password,
            origin,
            field: 'archive',
            fileName,
            bytes: Array.from(bytes)
        });

    /** An archive that carries one bundle and the given provisioning.yaml */
    const archiveWith = (symbolicName: string, script: string, moduleType = 'module') => buildArchive([
        {name: `bundles/${jarName(symbolicName)}`, data: sampleBundle(symbolicName, version, moduleType)},
        {name: 'provisioning.yaml', data: script}
    ]);

    const expectInstalled = (symbolicName: string) => {
        installedBundles().then(bundles => {
            expect(isInstalled(bundles, symbolicName), `${symbolicName} is installed`).to.be.true;
        });
    };

    const installScript = (location: string) => [
        '- installBundle:',
        `  - url: '${location}'`,
        '  autoStart: true',
        ''
    ].join('\n');

    const expectImportFailed = (answer: ImportAnswer) => {
        expect(answer.status).to.eq(500);
        expect(JSON.parse(answer.body)).to.deep.eq({error: 'Import failed'});
    };

    const expectNotInstalled = (symbolicName: string) => {
        installedBundles().then(bundles => {
            expect(isInstalled(bundles, symbolicName), `${symbolicName} is not installed`).to.be.false;
        });
    };

    before(() => removeBundles(ALL_BUNDLES));
    after(() => removeBundles(ALL_BUNDLES));

    // ===========================================================================
    // Round trip: export, then import the same archive
    // ===========================================================================

    describe('Archive produced by the export', () => {
        it('ends the exported script with the bundle count', () => {
            cy.apollo({
                queryFile: 'graphql/query/getExportYamlPreview.graphql',
                variables: {types: ['templatesSet']}
            }).then(response => {
                const yaml: string = response?.data?.admin?.modulesManagement?.exportYamlPreview ?? '';
                const lines = yaml.split('\n');
                const filled = lines.map(line => line.trim()).filter(line => line.length > 0);
                expect(filled[filled.length - 1]).to.match(/^# Bundles: [1-9]\d*$/);
                // Top-level items start at column 0; the nested url items are indented
                expect(lines.filter(line => line.startsWith('- ')).map(line => line.split(':')[0]))
                    .to.deep.eq(['- installOrUpgradeBundle']);
            });
        });

        it('deploys again the bundles of the archive that the export produced', () => {
            // A templates set of our own, so that the export carries a bundle that this test can remove
            const script = installScript(`\${archiveRoot}/bundles/${jarName(BUNDLE_ROUND_TRIP)}`);
            importArchive(archiveWith(BUNDLE_ROUND_TRIP, script, 'templatesSet'), 'sample-snapshot.zip').then(answer => {
                expect(answer.status, answer.body).to.eq(200);
            });
            expectInstalled(BUNDLE_ROUND_TRIP);

            cy.clearCookies();
            cy.request({
                url: `${exportPath}?types=templatesSet`,
                auth: {user, pass: password},
                headers: {Origin: origin},
                encoding: 'binary'
            }).then(response => {
                expect(response.status).to.eq(200);
                expect(response.headers['content-type']).to.contain('application/zip');

                removeBundles([BUNDLE_ROUND_TRIP]);
                expectNotInstalled(BUNDLE_ROUND_TRIP);

                importArchive(Cypress.Buffer.from(response.body, 'binary'), 'module-snapshot.zip').then(answer => {
                    expect(answer.status, answer.body).to.eq(200);
                    expect(JSON.parse(answer.body).message).to.contain('imported successfully (1 bundle(s) deployed');
                });
                expectInstalled(BUNDLE_ROUND_TRIP);
            });
        });
    });

    // ===========================================================================
    // Archives built by hand
    // ===========================================================================

    describe('Archive built by hand', () => {
        it('deploys the bundle that the archive carries', () => {
            const script = installScript(`\${archiveRoot}/bundles/${jarName(BUNDLE_DEPLOYED)}`);
            importArchive(archiveWith(BUNDLE_DEPLOYED, script), 'sample-snapshot.zip').then(answer => {
                expect(answer.status, answer.body).to.eq(200);
            });
            expectInstalled(BUNDLE_DEPLOYED);
        });

        it('answers the import error and deploys nothing when the script also edits a configuration', () => {
            const script = installScript(`\${archiveRoot}/bundles/${jarName(BUNDLE_WITH_CONFIGURATION)}`) + [
                '- editConfiguration: \'org.jahia.test.snapshot\'',
                '  properties:',
                '    greeting: \'hello\'',
                ''
            ].join('\n');
            importArchive(archiveWith(BUNDLE_WITH_CONFIGURATION, script), 'sample-snapshot.zip').then(expectImportFailed);
            expectNotInstalled(BUNDLE_WITH_CONFIGURATION);
        });

        it('answers the import error and deploys nothing when the script also runs a shell command', () => {
            const script = installScript(`\${archiveRoot}/bundles/${jarName(BUNDLE_WITH_COMMAND)}`) +
                '- karafCommand: "bundle:list"\n';
            importArchive(archiveWith(BUNDLE_WITH_COMMAND, script), 'sample-snapshot.zip').then(expectImportFailed);
            expectNotInstalled(BUNDLE_WITH_COMMAND);
        });

        it('answers the import error and deploys nothing when the script names a shell command with an escaped key', () => {
            const script = installScript(`\${archiveRoot}/bundles/${jarName(BUNDLE_WITH_ESCAPED_COMMAND)}`) +
                '- "\\u006BarafCommand": "bundle:list"\n';
            importArchive(archiveWith(BUNDLE_WITH_ESCAPED_COMMAND, script), 'sample-snapshot.zip').then(expectImportFailed);
            expectNotInstalled(BUNDLE_WITH_ESCAPED_COMMAND);
        });

        it('answers the import error when a bundle location sits beside the archive folder', () => {
            const script = installScript(`\${archiveRoot}/../shared/${jarName(BUNDLE_BESIDE_ARCHIVE)}`);
            importArchive(archiveWith(BUNDLE_BESIDE_ARCHIVE, script), 'sample-snapshot.zip').then(expectImportFailed);
            expectNotInstalled(BUNDLE_BESIDE_ARCHIVE);
        });

        it('answers the import error when a bundle location is a relative file path', () => {
            const script = installScript(`file:../shared/${jarName(BUNDLE_RELATIVE_FILE)}`);
            importArchive(archiveWith(BUNDLE_RELATIVE_FILE, script), 'sample-snapshot.zip').then(expectImportFailed);
            expectNotInstalled(BUNDLE_RELATIVE_FILE);
        });
    });
});
