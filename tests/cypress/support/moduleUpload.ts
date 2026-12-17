/**
 * Deploys a file from the open Upload dialog and yields the answer of the server.
 *
 * The admin shell re-renders when the set of bundles changes, which can close the dialog before
 * it shows the answer. So the tests read the answer of the real upload request, then check the
 * installed state through GraphQL.
 *
 * The answer is observed by wrapping the page's fetch for that one call: the request goes to the
 * server unchanged and the wrapper reads a clone of the response. cy.intercept is not used here,
 * because routing a multipart upload through it re-encodes the binary file part, and the server
 * then receives a JAR it cannot read.
 */

export interface UploadAnswer {
    status: number;
    message: string;
    skipped?: boolean;
}

// The jar upload and the snapshot archive import
const UPLOAD_PATHS = ['/modules/module-management-community/upload', '/modules/module-management-community/import'];
const UPLOAD_TIMEOUT = 60000;
const ANSWER_KEY = '__moduleUploadAnswer';

type AnswerWindow = Cypress.AUTWindow & {[ANSWER_KEY]?: UploadAnswer};

const requestUrl = (input: RequestInfo | URL): string => {
    if (typeof input === 'string') {
        return input;
    }

    return input instanceof URL ? input.href : input.url;
};

/** Records the status and message of the next upload answer on the page window */
const observeNextUpload = (win: AnswerWindow) => {
    const originalFetch = win.fetch;
    delete win[ANSWER_KEY];
    win.fetch = (input: RequestInfo | URL, init?: RequestInit) => {
        const answer = originalFetch.call(win, input, init);
        if (UPLOAD_PATHS.some(path => requestUrl(input).includes(path))) {
            win.fetch = originalFetch;
            answer.then(response => response.clone().json()
                .catch(() => ({}))
                .then(body => {
                    win[ANSWER_KEY] = {status: response.status, message: body.message ?? body.error, skipped: body.skipped};
                }));
        }

        return answer;
    };
};

/**
 * Selects the file in the open Upload dialog, clicks "Deploy" (or checks "Force update" and clicks
 * "Force deploy") and yields the status, message and skipped flag of the answer. A .zip file is
 * imported as a snapshot archive, with "Import" or "Force import".
 */
export const deployFromUploadDialog = (fileName: string, contents: Buffer, forceUpdate = false): Cypress.Chainable<UploadAnswer> => {
    const isArchive = fileName.endsWith('.zip');
    const action = isArchive ? 'Import' : 'Deploy';
    cy.window().then(win => observeNextUpload(win as AnswerWindow));
    cy.get('[data-testid="upload-module-dialog"]').should('be.visible').within(() => {
        if (isArchive) {
            cy.get('input[type="radio"][value="zip"]').click();
        }

        cy.get('input[type="file"]').selectFile(
            {contents, fileName, mimeType: isArchive ? 'application/zip' : 'application/java-archive'},
            {force: true}
        );
        cy.contains(fileName).should('be.visible');
        if (forceUpdate) {
            cy.get('[data-testid="upload-force-update"]').check();
            cy.contains('button', `Force ${action.toLowerCase()}`).should('not.be.disabled').click();
        } else {
            cy.contains('button', action).should('not.be.disabled').click();
        }
    });
    return cy.window().its(ANSWER_KEY, {timeout: UPLOAD_TIMEOUT}) as Cypress.Chainable<UploadAnswer>;
};

/**
 * Presses "Force update and retry" on the skipped result of the open Upload dialog: Tab from the
 * focused Close button, then Enter, which the browser turns into a click. Yields the new answer.
 */
export const forceRetryFromUploadDialog = (): Cypress.Chainable<UploadAnswer> => {
    cy.window().then(win => observeNextUpload(win as AnswerWindow));
    cy.get('[data-testid="upload-module-dialog"] [data-focus="close"]').should('have.focus');
    cy.press(Cypress.Keyboard.Keys.TAB);
    cy.focused().should('match', 'button').and('have.text', 'Force update and retry').click();
    return cy.window().its(ANSWER_KEY, {timeout: UPLOAD_TIMEOUT}) as Cypress.Chainable<UploadAnswer>;
};
