#!/usr/bin/env node
/**
 * Frontend coverage gate: enforces tiered floors, per-scope ratchet baselines (only-up),
 * and PR diff coverage (>= 90% on changed executable lines when --diff-base is passed).
 */
import {execFileSync} from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

const toPosix = value => value.split(path.sep).join('/');

/**
 * Extracts per-line execution counts from an Istanbul/V8 coverage file entry.
 * Uses statementMap start lines so blank lines, comments, and TS types are ignored.
 */
export function extractLineHits(entry) {
  const hits = new Map();
  const statementMap = entry?.statementMap ?? {};
  const counts = entry?.s ?? {};
  for (const [id, loc] of Object.entries(statementMap)) {
    const startLine = loc?.start?.line;
    if (typeof startLine !== 'number') continue;
    const count = Number(counts[id] ?? 0);
    const prev = hits.get(startLine);
    hits.set(startLine, prev === undefined ? count : Math.max(prev, count));
  }
  return hits;
}

/**
 * Computes line and branch totals for files matching a scope predicate.
 */
export function summarizeCoverage(coverageMap, workspaceRoot, matcher) {
  let linesTotal = 0;
  let linesCovered = 0;
  let branchesTotal = 0;
  let branchesCovered = 0;
  let filesMatched = 0;

  for (const [absPath, entry] of Object.entries(coverageMap)) {
    const rel = toPosix(path.relative(workspaceRoot, absPath));
    if (!matcher(rel)) continue;
    filesMatched += 1;

    const lineHits = extractLineHits(entry);
    for (const count of lineHits.values()) {
      linesTotal += 1;
      if (count > 0) linesCovered += 1;
    }

    const branchCounts = entry?.b ?? {};
    for (const arr of Object.values(branchCounts)) {
      if (!Array.isArray(arr)) continue;
      for (const count of arr) {
        branchesTotal += 1;
        if (Number(count) > 0) branchesCovered += 1;
      }
    }
  }

  return {
    filesMatched,
    linesTotal,
    linesCovered,
    linePct: linesTotal > 0 ? (linesCovered / linesTotal) * 100 : 100,
    branchesTotal,
    branchesCovered,
    branchPct: branchesTotal > 0 ? (branchesCovered / branchesTotal) * 100 : 100,
  };
}

/**
 * Parses unified=0 git diff output into Map<repoRelativePath, Set<changedLineNumber>>.
 */
export function parseChangedLinesFromDiff(diffText) {
  const result = new Map();
  let currentFile = null;
  for (const rawLine of diffText.split(/\r?\n/)) {
    if (rawLine.startsWith('+++ b/')) {
      currentFile = rawLine.slice(6).trim();
      if (!result.has(currentFile)) result.set(currentFile, new Set());
      continue;
    }
    if (rawLine.startsWith('@@ ') && currentFile) {
      const match = /\+(\d+)(?:,(\d+))?/.exec(rawLine);
      if (!match) continue;
      const start = Number(match[1]);
      const count = match[2] === undefined ? 1 : Number(match[2]);
      const set = result.get(currentFile);
      for (let i = 0; i < count; i += 1) {
        set.add(start + i);
      }
    }
  }
  return result;
}

/**
 * Computes executable line coverage restricted to changed lines from a git diff.
 */
export function evaluateDiffCoverage(coverageMap, repoRoot, changedLinesByRepoFile) {
  let executable = 0;
  let covered = 0;
  const missed = [];

  for (const [absPath, entry] of Object.entries(coverageMap)) {
    const repoRel = toPosix(path.relative(repoRoot, absPath));
    const changed = changedLinesByRepoFile.get(repoRel);
    if (!changed || changed.size === 0) continue;

    const lineHits = extractLineHits(entry);
    for (const line of [...changed].sort((a, b) => a - b)) {
      if (!lineHits.has(line)) continue;
      executable += 1;
      if (lineHits.get(line) > 0) {
        covered += 1;
      } else {
        missed.push(`${repoRel}:${line}`);
      }
    }
  }

  return {
    executable,
    covered,
    pct: executable > 0 ? (covered / executable) * 100 : 100,
    missed,
  };
}

export function matchesPatternList(relPath, prefixes, excludes = []) {
  const included = prefixes.some(prefix => relPath.startsWith(prefix));
  if (!included) return false;
  return !excludes.some(ex => relPath.includes(ex));
}

export function evaluateScopeRules(coverageMap, workspaceRoot, baselineConfig) {
  const failures = [];
  const report = [];
  const tolerance = Number(baselineConfig.ratchetTolerancePct ?? 0.2);

  for (const scope of baselineConfig.scopes ?? []) {
    const stats = summarizeCoverage(coverageMap, workspaceRoot, rel =>
      matchesPatternList(rel, scope.prefixes, scope.excludes ?? []),
    );
    const minLine = Math.max(Number(scope.floorLines ?? 0), Number(scope.ratchetLines ?? 0) - tolerance);
    const minBranch = Math.max(Number(scope.floorBranches ?? 0), Number(scope.ratchetBranches ?? 0) - tolerance);

    report.push({
      id: scope.id,
      tier: scope.tier,
      ...stats,
      minLine,
      minBranch,
    });

    if (stats.filesMatched === 0) {
      failures.push(`Scope "${scope.id}" matched 0 instrumented files (check vitest coverage config).`);
      continue;
    }
    if (stats.linePct + 1e-9 < minLine) {
      failures.push(
        `Scope "${scope.id}" line coverage ${stats.linePct.toFixed(1)}% (${stats.linesCovered}/${stats.linesTotal}) is below minimum ${minLine.toFixed(1)}%.`,
      );
    }
    if (stats.branchPct + 1e-9 < minBranch) {
      failures.push(
        `Scope "${scope.id}" branch coverage ${stats.branchPct.toFixed(1)}% (${stats.branchesCovered}/${stats.branchesTotal}) is below minimum ${minBranch.toFixed(1)}%.`,
      );
    }
  }

  return {failures, report};
}

function parseArg(flag) {
  const idx = process.argv.indexOf(flag);
  return idx >= 0 && idx + 1 < process.argv.length ? process.argv[idx + 1] : null;
}

function main() {
  const scriptDir = path.dirname(fileURLToPath(import.meta.url));
  const workspaceRoot = path.resolve(scriptDir, '../..');
  const repoRoot = path.resolve(workspaceRoot, '..');
  const coverageFile = path.join(workspaceRoot, 'coverage/coverage-final.json');
  const baselineFile = path.join(scriptDir, 'baseline.json');

  if (!fs.existsSync(coverageFile)) {
    console.error(`Coverage file missing: ${coverageFile}. Run "pnpm run test:vitest:coverage" first.`);
    process.exit(1);
  }

  const coverageMap = JSON.parse(fs.readFileSync(coverageFile, 'utf8'));
  const baselineConfig = JSON.parse(fs.readFileSync(baselineFile, 'utf8'));
  const {failures, report} = evaluateScopeRules(coverageMap, workspaceRoot, baselineConfig);

  console.log('Frontend Coverage Summary:');
  for (const row of report) {
    console.log(
      `  [${row.tier}] ${row.id.padEnd(28)} lines: ${row.linePct.toFixed(1).padStart(5)}% (${row.linesCovered}/${row.linesTotal}, min ${row.minLine.toFixed(1)}%) | branches: ${row.branchPct.toFixed(1).padStart(5)}% (${row.branchesCovered}/${row.branchesTotal}, min ${row.minBranch.toFixed(1)}%)`,
    );
  }

  const diffBase = parseArg('--diff-base');
  const minDiff = Number(parseArg('--min-diff') ?? baselineConfig.diffMinLines ?? 90);
  if (diffBase) {
    const diffText = execFileSync(
      'git',
      ['diff', '-U0', `${diffBase}...HEAD`, '--', 'simplepoint-react/libs', 'simplepoint-react/modules'],
      {cwd: repoRoot, encoding: 'utf8', maxBuffer: 20 * 1024 * 1024},
    );
    const changed = parseChangedLinesFromDiff(diffText);
    const diffStats = evaluateDiffCoverage(coverageMap, repoRoot, changed);
    console.log(
      `  [PR-DIFF] base=${diffBase}: ${diffStats.pct.toFixed(1)}% (${diffStats.covered}/${diffStats.executable} changed executable lines, min ${minDiff}%)`,
    );
    if (diffStats.executable > 0 && diffStats.pct + 1e-9 < minDiff) {
      failures.push(
        `PR diff coverage ${diffStats.pct.toFixed(1)}% (${diffStats.covered}/${diffStats.executable}) is below ${minDiff}%. Uncovered sample: ${diffStats.missed.slice(0, 15).join(', ')}`,
      );
    }
  }

  if (failures.length > 0) {
    console.error('\nFrontend coverage gate FAILED:');
    for (const msg of failures) {
      console.error(`  - ${msg}`);
    }
    process.exit(1);
  }

  console.log('Frontend coverage gate passed.');
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main();
}
