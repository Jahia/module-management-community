import {defineConfig} from 'cypress';
import base from './cypress.config';

// The PR workflow (on-code-change.yml) runs the suite on one Jahia per shard, and passes
// each config file as tests_profile. The named shards list their spec files; `rest` runs
// every other spec, so a new spec always runs somewhere.
const SHARDS = {
    browse: ['01-moduleManagementCommunity'],
    upload: ['02-uploadDownload'],
    accessibility: ['05-accessibility']
};

const specsOf = (names: string[]) => names.map(name => `cypress/e2e/${name}.cy.ts`);

export const shardConfig = (shard: keyof typeof SHARDS | 'rest') => defineConfig({
    ...base,
    e2e: shard === 'rest' ?
        {...base.e2e, excludeSpecPattern: [base.e2e.excludeSpecPattern as string, ...specsOf(Object.values(SHARDS).flat())]} :
        {...base.e2e, specPattern: specsOf(SHARDS[shard])}
});
