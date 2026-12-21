/**
 * Builds small ZIP archives in the browser, for the snapshot import tests.
 *
 * The entries are stored without compression: the local headers carry the CRC and the sizes, so
 * both java.util.zip.ZipInputStream and JarFile read them.
 */

export interface ArchiveEntry {
    name: string;
    data: string | Uint8Array;
}

const CRC_TABLE: number[] = Array.from({length: 256}, (_, n) => {
    let c = n;
    for (let k = 0; k < 8; k++) {
        c = (c & 1) ? (0xEDB88320 ^ (c >>> 1)) : (c >>> 1);
    }

    return c >>> 0;
});

const crc32 = (bytes: Uint8Array): number => {
    let crc = 0xFFFFFFFF;
    bytes.forEach(b => {
        crc = CRC_TABLE[(crc ^ b) & 0xFF] ^ (crc >>> 8);
    });
    return (crc ^ 0xFFFFFFFF) >>> 0;
};

const LOCAL_HEADER = 0x04034b50;
const CENTRAL_HEADER = 0x02014b50;
const END_OF_CENTRAL_DIRECTORY = 0x06054b50;
const ZIP_VERSION = 20;
// 1980-01-01, the first date a ZIP entry can carry
const DOS_DATE = 0x21;

const toBytes = (data: string | Uint8Array): Uint8Array =>
    (typeof data === 'string' ? Cypress.Buffer.from(data, 'utf8') : data);

/** Returns the bytes of a ZIP archive that holds the given entries, in that order. */
export const buildArchive = (entries: ArchiveEntry[]): Buffer => {
    const locals: Buffer[] = [];
    const centrals: Buffer[] = [];
    let offset = 0;

    entries.forEach(entry => {
        const name = Cypress.Buffer.from(entry.name, 'utf8');
        const data = toBytes(entry.data);
        const crc = crc32(data);

        const local = Cypress.Buffer.alloc(30);
        local.writeUInt32LE(LOCAL_HEADER, 0);
        local.writeUInt16LE(ZIP_VERSION, 4);
        local.writeUInt16LE(0, 6); // Flags
        local.writeUInt16LE(0, 8); // Stored
        local.writeUInt16LE(0, 10); // Time
        local.writeUInt16LE(DOS_DATE, 12);
        local.writeUInt32LE(crc, 14);
        local.writeUInt32LE(data.length, 18);
        local.writeUInt32LE(data.length, 22);
        local.writeUInt16LE(name.length, 26);
        local.writeUInt16LE(0, 28); // Extra field length
        const localRecord = Cypress.Buffer.concat([local, name, Cypress.Buffer.from(data)]);
        locals.push(localRecord);

        const central = Cypress.Buffer.alloc(46);
        central.writeUInt32LE(CENTRAL_HEADER, 0);
        central.writeUInt16LE(ZIP_VERSION, 4);
        central.writeUInt16LE(ZIP_VERSION, 6);
        central.writeUInt16LE(0, 8);
        central.writeUInt16LE(0, 10);
        central.writeUInt16LE(0, 12);
        central.writeUInt16LE(DOS_DATE, 14);
        central.writeUInt32LE(crc, 16);
        central.writeUInt32LE(data.length, 20);
        central.writeUInt32LE(data.length, 24);
        central.writeUInt16LE(name.length, 28);
        central.writeUInt16LE(0, 30); // Extra field length
        central.writeUInt16LE(0, 32); // Comment length
        central.writeUInt16LE(0, 34); // Disk number
        central.writeUInt16LE(0, 36); // Internal attributes
        central.writeUInt32LE(0, 38); // External attributes
        central.writeUInt32LE(offset, 42);
        centrals.push(Cypress.Buffer.concat([central, name]));

        offset += localRecord.length;
    });

    const centralDirectory = Cypress.Buffer.concat(centrals);
    const end = Cypress.Buffer.alloc(22);
    end.writeUInt32LE(END_OF_CENTRAL_DIRECTORY, 0);
    end.writeUInt16LE(0, 4);
    end.writeUInt16LE(0, 6);
    end.writeUInt16LE(entries.length, 8);
    end.writeUInt16LE(entries.length, 10);
    end.writeUInt32LE(centralDirectory.length, 12);
    end.writeUInt32LE(offset, 16);
    end.writeUInt16LE(0, 20);

    return Cypress.Buffer.concat([...locals, centralDirectory, end]);
};

/**
 * Returns the bytes of a minimal Jahia module of the given type: a JAR that holds only its manifest.
 * The group id lets the export find the JAR that the module manager stored. Extra headers
 * ("Name: value") tell two builds of one version apart.
 */
export const sampleBundle = (symbolicName: string, version: string, moduleType = 'module', extraHeaders: string[] = []): Buffer => buildArchive([{
    name: 'META-INF/MANIFEST.MF',
    data: [
        'Manifest-Version: 1.0',
        'Bundle-ManifestVersion: 2',
        `Bundle-SymbolicName: ${symbolicName}`,
        `Bundle-Version: ${version}`,
        `Bundle-Name: ${symbolicName}`,
        `Jahia-Module-Type: ${moduleType}`,
        'Jahia-GroupId: org.jahia.test',
        ...extraHeaders,
        ''
    ].join('\r\n')
}]);
