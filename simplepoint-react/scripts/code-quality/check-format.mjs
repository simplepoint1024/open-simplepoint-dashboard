#!/usr/bin/env node
/**
 * Checks Biome formatting strictly on files modified relative to --diff-base <git-ref>
 * (excluding files with audited UI-control SHA-256 opening-tag fingerprints unless explicitly formatted).
 */
import {execFileSync, spawnSync} from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

function parseArg(flag) {
  const idx = process.argv.indexOf(flag);
  return idx >= 0 && idx + 1 < process.argv.length ? process.argv[idx + 1] : null;
}

function main() {
  const diffBase = parseArg('--diff-base');
  if (!diffBase) {
    console.log('No --diff-base provided; skipping diff-scoped Biome format check.');
    return;
  }
  const scriptDir = path.dirname(fileURLToPath(import.meta.url));
  const workspaceRoot = path.resolve(scriptDir, '../..');
  const repoRoot = path.resolve(workspaceRoot, '..');
  const reviewedPath = path.join(workspaceRoot, 'scripts/ui-standards/reviewed-controls.json');
  const reviewedFiles = new Set(
    fs.existsSync(reviewedPath)
      ? Object.keys(JSON.parse(fs.readFileSync(reviewedPath, 'utf8')).entries ?? {})
      : [],
  );

  const output = execFileSync(
    'git',
    ['diff', '--name-only', '--diff-filter=ACMR', `${diffBase}...HEAD`, '--', 'simplepoint-react/libs', 'simplepoint-react/modules'],
    {cwd: repoRoot, encoding: 'utf8'},
  );
  const targets = output
    .split(/\r?\n/)
    .map(line => line.trim())
    .filter(Boolean)
    .map(repoRel => repoRel.replace(/^simplepoint-react\//, ''))
    .filter(rel => /\.(?:ts|tsx)$/.test(rel) && !rel.endsWith('.d.ts') && !rel.startsWith('modules/mocks/'))
    .filter(rel => !reviewedFiles.has(rel))
    .filter(rel => fs.existsSync(path.join(workspaceRoot, rel)));

  if (targets.length === 0) {
    console.log(`Biome diff format check: 0 changed TS/TSX files relative to ${diffBase}.`);
    return;
  }

  const res = spawnSync(
    process.platform === 'win32' ? 'corepack.cmd' : 'corepack',
    ['pnpm', 'exec', 'biome', 'format', ...targets],
    {cwd: workspaceRoot, stdio: 'inherit'},
  );
  if (res.status !== 0) {
    console.error(`Biome format check failed on ${targets.length} changed file(s). Run: corepack pnpm exec biome format --write <files>`);
    process.exit(res.status ?? 1);
  }
  console.log(`Biome diff format check passed on ${targets.length} changed file(s).`);
}

main();
