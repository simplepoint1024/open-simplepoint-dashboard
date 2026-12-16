import fs from 'node:fs';
import path from 'node:path';
import type {KnipConfig} from 'knip';

const entryFiles = ['index.tsx', 'index.ts', 'index.jsx', 'index.js'];
const privateDirs = new Set(['config', 'components', '__tests__']);

function collectRemoteEntries(moduleRelDir: string): string[] {
  const viewsDir = path.resolve(process.cwd(), moduleRelDir, 'src/views');
  const entries = ['module.exposes.ts', 'src/index.ts', 'src/index.tsx'];
  const scan = (dir: string, parts: string[]) => {
    if (!fs.existsSync(dir)) return;
    const found = entryFiles.find(file => fs.existsSync(path.join(dir, file)));
    if (parts.length && found) {
      entries.push(`src/views/${parts.join('/')}/${found}`);
    }
    for (const child of fs.readdirSync(dir, {withFileTypes: true}).sort((a, b) => a.name.localeCompare(b.name))) {
      if (child.isDirectory() && !privateDirs.has(child.name)) {
        scan(path.join(dir, child.name), [...parts, child.name]);
      }
    }
  };
  scan(viewsDir, []);
  return entries.filter(rel => fs.existsSync(path.resolve(process.cwd(), moduleRelDir, rel)));
}

const remoteModules = [
  'modules/simplepoint-common',
  'modules/simplepoint-audit',
  'modules/simplepoint-dna',
  'modules/simplepoint-ai',
  'modules/simplepoint-app',
  'modules/simplepoint-workflow',
  'modules/simplepoint-scheduler',
];

const config: KnipConfig = {
  ignore: ['scripts/**'],
  workspaces: {
    'libs/shared': {
      entry: ['**/*.ts', '**/*.tsx'],
      project: ['**/*.ts', '**/*.tsx'],
    },
    'libs/components': {
      entry: ['**/*.ts', '**/*.tsx'],
      project: ['**/*.ts', '**/*.tsx'],
    },
    'libs/calculation': {
      project: ['src/**/*.ts'],
    },
    'libs/calculation-editor': {
      project: ['src/**/*.ts', 'src/**/*.tsx'],
    },
    'modules/simplepoint-host': {
      entry: ['src/index.tsx', 'src/bootstrap.tsx', 'src/views/errors/Forbidden.tsx'],
      project: ['src/**/*.ts', 'src/**/*.tsx'],
    },
    ...Object.fromEntries(
      remoteModules.map(mod => [
        mod,
        {
          entry: collectRemoteEntries(mod),
          project: ['src/**/*.ts', 'src/**/*.tsx'],
        },
      ]),
    ),
  },
};

export default config;
