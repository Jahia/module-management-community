/**
 * The cURL view of the result dialog of "Generate provisioning script" sends the script as typed:
 * the command reads it from a heredoc, and the heredoc closes after the last line of the script.
 */
describe('cURL command of a provisioning script', () => {
    const adminPath = '/jahia/administration/module-management-community';
    const root = '#module-management-community-root';

    // The two numbers that the page draws for the terminator: the scripts hold the first word, so the page takes the second
    const DRAWS = [0xaaaaaaaa, 0xbbbbbbbb];
    const TAKEN = 'YAML_aaaaaaaa';
    const FREE = 'YAML_bbbbbbbb';
    let draws: number[] = [];

    // A script with notes that name file formats, one per line
    const SCRIPT = [
        '- installOrUpgradeBundle:',
        '  - url: \'mvn:org.jahia.modules/sample-module/1.0.0\'',
        '    autoStart: true',
        '# Formats of the exported reports:',
        'YAML',
        TAKEN,
        'JSON',
        ''
    ].join('\n');

    // The same notes, saved with Windows line endings
    const SCRIPT_CRLF = SCRIPT.split('\n').join('\r\n');

    // The same notes, with no line break after the last one
    const SCRIPT_NO_FINAL_LINE_BREAK = SCRIPT.slice(0, -1);

    // A note whose word holds a control character, which a terminal does not show
    const SCRIPT_CONTROL = [
        '- installOrUpgradeBundle:',
        '  - url: \'mvn:org.jahia.modules/sample-module/1.0.0\'',
        '# Format of the exported reports:',
        TAKEN.replace('YA', 'YA\u0007'),
        ''
    ].join('\n');

    /** A line as a terminal shows it: no control character but the tab */
    const shown = line => Array.from(line).filter(c => (c >= ' ' && c !== '\u007f') || c === '\t').join('');

    /** Answers the script generation of the page with the given script */
    const withScript = script => {
        cy.intercept('POST', '**/modules/graphql', req => {
            const operations = Array.isArray(req.body) ? req.body : [req.body];
            const index = operations.findIndex(operation => operation?.query?.includes('generateProvisioningScript'));
            if (index >= 0) {
                req.alias = 'GenerateScript';
                req.continue(res => {
                    const result = Array.isArray(res.body) ? res.body[index] : res.body;
                    draws = [...DRAWS];
                    if (result?.data) {
                        result.data.admin.modulesManagement.generateProvisioningScript = script;
                    }
                });
            }
        });
    };

    /** Once the script is answered, the page draws the numbers of DRAWS; any other random value stays random */
    const drawKnownNumbers = (win: Cypress.AUTWindow) => {
        const getRandomValues = win.crypto.getRandomValues.bind(win.crypto);
        cy.stub(win.crypto, 'getRandomValues').callsFake(array => {
            if (draws.length > 0 && array.length === 1 && array.BYTES_PER_ELEMENT === 4) {
                array[0] = draws.shift();
                return array;
            }

            return getRandomValues(array);
        });
    };

    const openCurlView = () => {
        cy.login();
        cy.visit(adminPath, {onBeforeLoad: drawKnownNumbers});
        cy.get(root, {timeout: 10000}).should('be.visible');
        cy.get('[data-testid="more-actions-btn"]').click();
        cy.contains('Generate provisioning script').click();
        cy.get('[data-testid="generate-script-dialog"]').within(() => {
            cy.contains('button', 'Generate script', {timeout: 15000}).should('not.be.disabled').click();
        });
        cy.wait('@GenerateScript');
        cy.get('[data-testid="dryrun-result-dialog"]', {timeout: 30000}).should('be.visible').within(() => {
            cy.contains('cURL').click();
        });
    };

    /** Reads the command as a terminal does, a carriage return being a line break, and returns the lines of the heredoc */
    const readHeredoc = () => cy.get('[data-testid="dryrun-result-dialog"] pre').invoke('text').then(command => {
        const lines = command.split(/\r\n|\r|\n/);
        const opener = lines.findIndex(line => /<<'[^']+'$/.test(line));
        expect(opener, 'line that opens the heredoc').to.be.greaterThan(-1);
        const terminator = /<<'([^']+)'$/.exec(lines[opener])[1];
        expect(terminator, 'terminator').to.equal(FREE);
        const body = lines.slice(opener + 1);
        expect(body.map(shown).indexOf(terminator), 'first line shown as the terminator').to.equal(body.length - 1);
        return body.slice(0, -1);
    });

    it('the heredoc holds every line of the script, and closes on the last line', () => {
        withScript(SCRIPT);
        openCurlView();
        readHeredoc().then(body => {
            expect(body.join('\n') + '\n').to.equal(SCRIPT);
        });
    });

    it('a script with Windows line endings stays inside the heredoc when pasted in a terminal', () => {
        withScript(SCRIPT_CRLF);
        openCurlView();
        readHeredoc().then(body => {
            expect(body.join('\n') + '\n').to.equal(SCRIPT);
        });
    });

    it('a script with no final line break ends on its own line, before the terminator', () => {
        withScript(SCRIPT_NO_FINAL_LINE_BREAK);
        openCurlView();
        readHeredoc().then(body => {
            expect(body.join('\n')).to.equal(SCRIPT_NO_FINAL_LINE_BREAK);
        });
    });

    it('a word that holds a control character does not close the heredoc when pasted in a terminal', () => {
        withScript(SCRIPT_CONTROL);
        openCurlView();
        readHeredoc().then(body => {
            expect(body.join('\n') + '\n').to.equal(SCRIPT_CONTROL);
        });
    });
});
