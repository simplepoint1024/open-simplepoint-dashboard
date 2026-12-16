#!/usr/bin/env node
/**
 * Backend JaCoCo coverage gate:
 *   1. Enforces aggregated & per-module ratchet baselines (only-up, never-down)
 *   2. Enforces Tier 1 / Tier 2 floor ratios
 *   3. Enforces PR diff coverage (>= 90% on changed executable lines when --diff-base is passed)
 */
import {execFileSync} from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

const toPosix = value => value.split(path.sep).join('/');

/**
 * Parses JaCoCo XML <report> top-level counters and per-sourcefile line coverage.
 * Returns { overall: {linesCovered, linesTotal, branchesCovered, branchesTotal},
 *           sourceFiles: Map<"pkg/File.java", Map<lineNr, {covered, missed}>> }.
 */
export function parseJacocoXml(xml) {
  const sourceFiles = new Map();
  const pkgRegex = /<package\s+name="([^"]+)">([\s\S]*?)<\/package>/g;
  const sfRegex = /<sourcefile\s+name="([^"]+)">([\s\S]*?)<\/sourcefile>/g;
  const lineRegex = /<line\s+nr="(\d+)"\s+mi="(\d+)"\s+ci="(\d+)"(?:\s+mb="(\d+)"\s+cb="(\d+)")?\s*\/>/g;

  let pkgMatch;
  while ((pkgMatch = pkgRegex.exec(xml)) !== null) {
    const pkgName = pkgMatch[1];
    const pkgBody = pkgMatch[2];
    let sfMatch;
    while ((sfMatch = sfRegex.exec(pkgBody)) !== null) {
      const sfName = sfMatch[1];
      const sfBody = sfMatch[2];
      const key = `${pkgName}/${sfName}`;
      let lines = sourceFiles.get(key);
      if (!lines) {
        lines = new Map();
        sourceFiles.set(key, lines);
      }
      let lineMatch;
      while ((lineMatch = lineRegex.exec(sfBody)) !== null) {
        const nr = Number(lineMatch[1]);
        const mi = Number(lineMatch[2]);
        const ci = Number(lineMatch[3]);
        const prev = lines.get(nr);
        if (!prev) {
          lines.set(nr, {covered: ci, missed: mi});
        } else {
          // Merge across duplicate package/sourcefile entries conservatively: covered wins
          lines.set(nr, {
            covered: Math.max(prev.covered, ci),
            missed: ci > 0 ? 0 : Math.min(prev.missed, mi),
          });
        }
      }
    }
  }

  // Extract report-level counters (after the final </package>)
  const lastPkgEnd = xml.lastIndexOf('</package>');
  const tail = lastPkgEnd >= 0 ? xml.slice(lastPkgEnd) : xml;
  const counterRegex = /<counter\s+type="([A-Z]+)"\s+missed="(\d+)"\s+covered="(\d+)"\s*\/>/g;
  const overall = {linesCovered: 0, linesTotal: 0, branchesCovered: 0, branchesTotal: 0};
  let cm;
  while ((cm = counterRegex.exec(tail)) !== null) {
    const type = cm[1];
    const missed = Number(cm[2]);
    const covered = Number(cm[3]);
    if (type === 'LINE') {
      overall.linesCovered = covered;
      overall.linesTotal = covered + missed;
    } else if (type === 'BRANCH') {
      overall.branchesCovered = covered;
      overall.branchesTotal = covered + missed;
    }
  }

  return {overall, sourceFiles};
}

/**
 * Parses unified=0 git diff into Map<repoRelativePath, Set<changedLineNumber>>.
 */
export function parseChangedJavaLines(diffText) {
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
 * Maps a repo-relative Java/Kotlin source path to its JaCoCo "pkg/File.java" key.
 */
export function toJacocoSourceKey(repoRelPath) {
  const posix = toPosix(repoRelPath);
  const marker = posix.includes('/src/main/java/')
    ? '/src/main/java/'
    : posix.includes('/src/main/kotlin/')
      ? '/src/main/kotlin/'
      : null;
  if (!marker) return null;
  return posix.slice(posix.indexOf(marker) + marker.length);
}

export function evaluateBackendDiffCoverage(sourceFiles, changedLinesByRepoFile) {
  let executable = 0;
  let covered = 0;
  const missed = [];

  for (const [repoRel, changedLines] of changedLinesByRepoFile.entries()) {
    const key = toJacocoSourceKey(repoRel);
    if (!key) continue;
    const sfLines = sourceFiles.get(key);
    if (!sfLines) continue;
    for (const nr of [...changedLines].sort((a, b) => a - b)) {
      const stats = sfLines.get(nr);
      if (!stats) continue;
      if (stats.covered + stats.missed === 0) continue;
      executable += 1;
      if (stats.covered > 0) {
        covered += 1;
      } else {
        missed.push(`${repoRel}:${nr}`);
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

export function pctOf(covered, total) {
  return total > 0 ? (covered / total) * 100 : 100;
}

function parseArg(flag) {
  const idx = process.argv.indexOf(flag);
  return idx >= 0 && idx + 1 < process.argv.length ? process.argv[idx + 1] : null;
}

function main() {
  const scriptDir = path.dirname(fileURLToPath(import.meta.url));
  const repoRoot = path.resolve(scriptDir, '..');
  const aggregatedXmlPath = path.join(repoRoot, 'build/reports/jacoco/aggregated/jacocoAggregated.xml');
  const baselinePath = path.join(repoRoot, 'config/coverage/backend-baseline.json');

  if (!fs.existsSync(aggregatedXmlPath)) {
    console.error(`Missing aggregated JaCoCo XML: ${aggregatedXmlPath}. Run "./gradlew jacocoAggregatedReport" first.`);
    process.exit(1);
  }
  if (!fs.existsSync(baselinePath)) {
    console.error(`Missing backend coverage baseline: ${baselinePath}.`);
    process.exit(1);
  }

  const baseline = JSON.parse(fs.readFileSync(baselinePath, 'utf8'));
  const tolerance = Number(baseline.ratchetTolerancePct ?? 0.2);
  const aggregated = parseJacocoXml(fs.readFileSync(aggregatedXmlPath, 'utf8'));
  const failures = [];

  const aggLinePct = pctOf(aggregated.overall.linesCovered, aggregated.overall.linesTotal);
  const aggBranchPct = pctOf(aggregated.overall.branchesCovered, aggregated.overall.branchesTotal);
  const aggMinLine = Math.max(
    Number(baseline.aggregated?.floorLines ?? 0),
    Number(baseline.aggregated?.ratchetLines ?? 0) - tolerance,
  );
  const aggMinBranch = Math.max(
    Number(baseline.aggregated?.floorBranches ?? 0),
    Number(baseline.aggregated?.ratchetBranches ?? 0) - tolerance,
  );

  console.log('Backend JaCoCo Coverage Summary:');
  console.log(
    `  [AGGREGATED] all-modules                 lines: ${aggLinePct.toFixed(1).padStart(5)}% (${aggregated.overall.linesCovered}/${aggregated.overall.linesTotal}, min ${aggMinLine.toFixed(1)}%) | branches: ${aggBranchPct.toFixed(1).padStart(5)}% (${aggregated.overall.branchesCovered}/${aggregated.overall.branchesTotal}, min ${aggMinBranch.toFixed(1)}%)`,
  );

  if (aggLinePct + 1e-9 < aggMinLine) {
    failures.push(`Aggregated line coverage ${aggLinePct.toFixed(1)}% dropped below ratchet minimum ${aggMinLine.toFixed(1)}%.`);
  }
  if (aggBranchPct + 1e-9 < aggMinBranch) {
    failures.push(`Aggregated branch coverage ${aggBranchPct.toFixed(1)}% dropped below ratchet minimum ${aggMinBranch.toFixed(1)}%.`);
  }

  for (const mod of baseline.modules ?? []) {
    const xmlPath = path.join(repoRoot, mod.path, 'build/reports/jacoco/test/jacocoTestReport.xml');
    if (!fs.existsSync(xmlPath)) {
      failures.push(`Missing JaCoCo XML for baseline module "${mod.id}": ${xmlPath}`);
      continue;
    }
    const parsed = parseJacocoXml(fs.readFileSync(xmlPath, 'utf8'));
    const linePct = pctOf(parsed.overall.linesCovered, parsed.overall.linesTotal);
    const branchPct = pctOf(parsed.overall.branchesCovered, parsed.overall.branchesTotal);
    const minLine = Math.max(Number(mod.floorLines ?? 0), Number(mod.ratchetLines ?? 0) - tolerance);
    const minBranch = Math.max(Number(mod.floorBranches ?? 0), Number(mod.ratchetBranches ?? 0) - tolerance);

    console.log(
      `  [${mod.tier.padEnd(6)}] ${mod.id.padEnd(32)} lines: ${linePct.toFixed(1).padStart(5)}% (${parsed.overall.linesCovered}/${parsed.overall.linesTotal}, min ${minLine.toFixed(1)}%) | branches: ${branchPct.toFixed(1).padStart(5)}% (${parsed.overall.branchesCovered}/${parsed.overall.branchesTotal}, min ${minBranch.toFixed(1)}%)`,
    );

    if (linePct + 1e-9 < minLine) {
      failures.push(`Module "${mod.id}" line coverage ${linePct.toFixed(1)}% is below minimum ${minLine.toFixed(1)}%.`);
    }
    if (branchPct + 1e-9 < minBranch) {
      failures.push(`Module "${mod.id}" branch coverage ${branchPct.toFixed(1)}% is below minimum ${minBranch.toFixed(1)}%.`);
    }
  }

  const diffBase = parseArg('--diff-base');
  const minDiff = Number(parseArg('--min-diff') ?? baseline.diffMinLines ?? 90);
  if (diffBase) {
    const diffText = execFileSync(
      'git',
      ['diff', '-U0', `${diffBase}...HEAD`, '--', '*.java', '*.kt'],
      {cwd: repoRoot, encoding: 'utf8', maxBuffer: 40 * 1024 * 1024},
    );
    const changed = parseChangedJavaLines(diffText);
    const diffStats = evaluateBackendDiffCoverage(aggregated.sourceFiles, changed);
    console.log(
      `  [PR-DIFF   ] base=${diffBase}: ${diffStats.pct.toFixed(1)}% (${diffStats.covered}/${diffStats.executable} changed executable lines, min ${minDiff}%)`,
    );
    if (diffStats.executable > 0 && diffStats.pct + 1e-9 < minDiff) {
      failures.push(
        `Backend PR diff coverage ${diffStats.pct.toFixed(1)}% (${diffStats.covered}/${diffStats.executable}) is below ${minDiff}%. Uncovered sample: ${diffStats.missed.slice(0, 15).join(', ')}`,
      );
    }
  }

  if (failures.length > 0) {
    console.error('\nBackend coverage gate FAILED:');
    for (const msg of failures) {
      console.error(`  - ${msg}`);
    }
    process.exit(1);
  }

  console.log('Backend coverage gate passed.');
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main();
}
