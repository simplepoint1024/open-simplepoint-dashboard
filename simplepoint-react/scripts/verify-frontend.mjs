// One reproducible, fail-fast quality gate. Requires installed dependencies;
// pass --no-browser to skip Chrome checks or --core-browser to run the core verified Chrome suites.
import {spawn} from 'node:child_process';
import {readdir, rm} from 'node:fs/promises';
import {fileURLToPath} from 'node:url';
import path from 'node:path';

const root = fileURLToPath(new URL('../', import.meta.url));
const skipBrowser = process.argv.includes('--no-browser');
const coreBrowserOnly = process.argv.includes('--core-browser');
const diffBaseIndex = process.argv.indexOf('--diff-base');
const diffBase = diffBaseIndex >= 0 && diffBaseIndex + 1 < process.argv.length ? process.argv[diffBaseIndex + 1] : null;
const packageManager = process.env.npm_execpath
  ? [process.execPath, process.env.npm_execpath]
  : ['corepack', 'pnpm'];

async function run(command, args, environment = {}) {
  console.log(`\n[quality] ${command} ${args.join(' ')}`);
  await new Promise((resolve, reject) => {
    const child = spawn(command, args, {cwd: root, env: {...process.env, ...environment}, stdio: 'inherit'});
    child.once('error', reject);
    child.once('exit', (code, signal) => code === 0 ? resolve() : reject(new Error(`Check failed (${signal ?? code})`)));
  });
}
const pnpm = (...args) => run(packageManager[0], [...packageManager.slice(1), ...args]);
const node = (...args) => run(process.execPath, args);

async function testsIn(directory) {
  const tests = [];
  for (const entry of await readdir(path.join(root, directory), {withFileTypes: true})) {
    const relative = path.join(directory, entry.name);
    if (entry.isDirectory() && !['node_modules', 'dist', '.cache', '@mf-types', 'coverage'].includes(entry.name)) {
      tests.push(...await testsIn(relative));
    } else if (entry.isFile() && entry.name.endsWith('.test.mjs')) tests.push(relative);
  }
  return tests;
}

for (const module of ['common', 'audit', 'dna', 'ai', 'app', 'workflow', 'scheduler', 'host', 'mocks']) {
  const directory = module === 'mocks' ? module : `simplepoint-${module}`;
  await pnpm('exec', 'tsc', '-p', `modules/${directory}/tsconfig.json`, '--noEmit');
}
await pnpm('exec', 'tsc', '-p', 'libs/components/tsconfig.json', '--noEmit');
await pnpm('--filter', '@simplepoint/calculation', 'run', 'typecheck');
await pnpm('--filter', '@simplepoint/calculation-editor', 'run', 'typecheck');
await pnpm('exec', 'biome', 'lint');
await pnpm('exec', 'oxlint', '--type-aware', '--deny-warnings', '-c', '.oxlintrc.json', 'libs', 'modules');
await pnpm('exec', 'knip', '--include', 'files,dependencies,unlisted');
if (diffBase) {
  await node('scripts/code-quality/check-format.mjs', '--diff-base', diffBase);
}
await pnpm('--filter', '@simplepoint/calculation', 'run', 'test');
const tests = (await Promise.all(['libs', 'modules', 'scripts'].map(testsIn))).flat().sort();
if (!tests.length) throw new Error('No regression tests discovered');
try {
  await node('--experimental-strip-types', '--test', ...tests);
} finally {
  await rm(path.join(root, 'libs/calculation/.test-dist'), {recursive: true, force: true});
}
await pnpm('exec', 'vitest', 'run', '--coverage');
await node('scripts/coverage/check-coverage.mjs', ...(diffBase ? ['--diff-base', diffBase] : []));
await node('scripts/ui-standards/audit.mjs', '--strict');
await node('scripts/audit-platform-tables.mjs', '--check');
await node('scripts/architecture/audit.mjs');
await node('scripts/code-quality/audit.mjs');
await node('scripts/sync-i18n-bundles.mjs', '--check');
await pnpm('--filter', './modules/*', '--if-present', 'run', 'build');
await node('scripts/check-mf-entry-sizes.mjs');
if (skipBrowser) {
  console.log('\n[quality] Static, unit, audit, i18n, build and MF bundle checks passed (--no-browser).');
  process.exit(0);
}
if (coreBrowserOnly) {
  await node('scripts/smoke-mf.mjs');
  await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_APP_WORKBENCH_ONLY: '1'});
  await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_APP_EXECUTION_ONLY: '1'});
  console.log('\n[quality] Core browser smoke checks passed (--core-browser). Browser APIs used isolated fixtures, not real accounts.');
  process.exit(0);
}
await node('scripts/smoke-reference-display.mjs');
await node('scripts/smoke-relation-authoring.mjs');
await node('scripts/smoke-reference-navigation.mjs');
await node('scripts/smoke-mf.mjs');
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_WORKSPACE_PREFERENCE_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_DNA_RUNTIME_DETAILS_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_ORGANIZATION_SELECTION_ONLY: '1'});
for (const policy of ['root', 'child']) await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_FIELD_POLICY_ONLY: policy});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_FIELD_LIFECYCLE_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_FIELD_PROTECTED_ONLY: '1'});
for (const mode of ['writes', 'readonly', 'permissions']) await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_CATALOG_ONLY: mode});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_WORKFLOW_LIFECYCLE_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_WORKFLOW_PERSONAL_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_WORKFLOW_FORM_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_WORKFLOW_SCROLL_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_WORKFLOW_MULTI_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_WORKFLOW_LOOP_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_WORKFLOW_DIAGRAM_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_WORKFLOW_IMPORT_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_BILLING_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_MCP_LIFECYCLE_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_RUNTIME_MUTATIONS_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_JDBC_ARTIFACTS_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_APP_WORKBENCH_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_APP_EXECUTION_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_REDIS_MUTATIONS_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_KNOWLEDGE_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_API_KEYS_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_DICTIONARY_LIFECYCLE_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_USER_PICKER_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_DOMAIN_SELECT_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_CONFIGURATION_LIFECYCLE_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_APPLICATION_RESOURCES_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_RESOURCE_MANAGEMENT_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_ROLE_LIFECYCLE_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_MEMBER_LIFECYCLE_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_NOTIFICATION_LIFECYCLE_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_ORGANIZATION_PICKER_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_FORM_SUBMISSION_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_DATA_SCOPE_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_IDENTITY_PROVIDER_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_AI_CONFIGURATION_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_EXACT_DECIMAL_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_PROFILE_ACCESS_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_EXPRESSION_MODES_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_CONDITION_MODES_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_EXPRESSION_STRINGS_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_EXPRESSION_NUMERIC_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_WORKFLOW_FORM_COMMIT_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_PRIORITY_LITERAL_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_DUE_DATE_LITERAL_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_DUE_DATE_CALENDAR_ONLY: '1'});
await run(process.execPath, ['scripts/smoke-mf.mjs'], {MF_SMOKE_ROLE_AUTHORITY_ONLY: '1'});
console.log('\n[quality] All frontend checks passed. Browser APIs used isolated fixtures, not real accounts.');
