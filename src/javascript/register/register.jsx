import {registerRoutes} from './registerRoutes';
// The md5 of each locale file, computed at build time by the locales-hash plugin of vite.config.js
import hashes from 'virtual:locales-hash';

window.jahia.localeFiles = window.jahia.localeFiles || {};
window.jahia.localeFiles['module-management-community'] = hashes;

export const register = () => {
    registerRoutes();
};
