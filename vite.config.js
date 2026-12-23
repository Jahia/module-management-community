import {createHash} from 'node:crypto';
import {readdirSync, readFileSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
import {defineConfig} from 'vite';
import jahiaFederationPlugin from '@jahia/vite-federation-plugin';
import sbom from 'rollup-plugin-sbom';

const LOCALES_HASH_ID = 'virtual:locales-hash';
const LOCALES_DIR = fileURLToPath(new URL('./src/main/resources/javascript/locales', import.meta.url));

/**
 * Serves `virtual:locales-hash`: the md5 of each locale file, by file name, which register.jsx puts in
 * window.jahia.localeFiles. It replaces the webpack loader of src/javascript/register/localesHash.js.
 */
const localesHash = () => ({
    name: 'locales-hash',
    resolveId(id) {
        return id === LOCALES_HASH_ID ? '\0' + LOCALES_HASH_ID : null;
    },
    load(id) {
        if (id !== '\0' + LOCALES_HASH_ID) {
            return null;
        }

        const hashes = Object.fromEntries(readdirSync(LOCALES_DIR).map(file => {
            this.addWatchFile(`${LOCALES_DIR}/${file}`);
            return [file, createHash('md5').update(readFileSync(`${LOCALES_DIR}/${file}`)).digest('hex')];
        }));
        return `export default ${JSON.stringify(hashes)};`;
    }
});

export default defineConfig({
    resolve: {
        alias: {
            '~': fileURLToPath(new URL('./src/javascript', import.meta.url))
        }
    },
    build: {
        outDir: 'src/main/resources/javascript/apps'
    },
    plugins: [
        localesHash(),
        jahiaFederationPlugin({
            exposes: {
                './init': './src/javascript/init.js'
            }
        }),
        sbom({specVersion: '1.4', rootComponentType: 'library', outDir: 'bom'})
    ]
});
