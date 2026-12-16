#!/usr/bin/env node
/**
 * Frontend architectural boundary audit (frontend counterpart to Gradle verifyModuleBoundaries).
 *
 * Enforces 5 structural invariants across `libs/` and `modules/` using @babel/parser:
 *   1. no-lib-to-module-import   — shared libraries must never depend on app/remote modules
 *   2. no-cross-remote-import    — micro-frontend modules must never reach into another module's source
 *   3. no-package-cycle          — workspace package dependency graph must remain acyclic
 *   4. no-shared-file-cycle      — file import graph inside libs/shared must remain acyclic
 *   5. no-raw-fetch-in-views     — business views must route HTTP through @simplepoint/shared/api
 */
import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {parse} from '@babel/parser';

const SOURCE_EXTENSIONS = new Set(['.ts', '.tsx']);
const IGNORED_DIRS = new Set([
  '.git', '.cache', '@mf-types', '.mf', '.rsbuild', '.test-dist',
  'build', 'dist', 'node_modules', 'coverage', 'generated',
]);

const REMOTE_PACKAGE_NAMES = new Set([
  '@simplepoint/host',
  '@simplepoint/common',
  '@simplepoint/audit',
  '@simplepoint/dna',
  '@simplepoint/ai',
  '@simplepoint/app',
  '@simplepoint/workflow',
  '@simplepoint/scheduler',
]);

const ALLOWED_CROSS_MODULE_EDGES = new Set([
  // Host dev bootstrap conditionally loads local MSW worker from modules/mocks.
  'modules/simplepoint-host/src/bootstrap.tsx -> modules/mocks',
]);

const toPosix = value => value.split(path.sep).join('/');

const isTestOrDeclaration = name =>
  name.endsWith('.d.ts') || /\.(?:test|spec)\.(?:ts|tsx|js|jsx|mjs)$/.test(name);

const packageIdOf = relFile => {
  const parts = relFile.split('/');
  if ((parts[0] === 'libs' || parts[0] === 'modules') && parts.length >= 2) {
    return `${parts[0]}/${parts[1]}`;
  }
  return null;
};

const packageNameToId = specifier => {
  if (specifier === '@simplepoint/shared' || specifier.startsWith('@simplepoint/shared/')) return 'libs/shared';
  if (specifier === '@simplepoint/components' || specifier.startsWith('@simplepoint/components/')) return 'libs/components';
  if (specifier === '@simplepoint/calculation' || specifier.startsWith('@simplepoint/calculation/')) return 'libs/calculation';
  if (specifier === '@simplepoint/calculation-editor' || specifier.startsWith('@simplepoint/calculation-editor/')) {
    return 'libs/calculation-editor';
  }
  for (const pkg of REMOTE_PACKAGE_NAMES) {
    if (specifier === pkg || specifier.startsWith(`${pkg}/`)) {
      const short = pkg.slice('@simplepoint/'.length);
      return `modules/simplepoint-${short}`;
    }
  }
  return null;
};

function collectFiles(rootDir, subDir, results = []) {
  const start = path.join(rootDir, subDir);
  if (!fs.existsSync(start)) return results;
  for (const entry of fs.readdirSync(start, {withFileTypes: true})) {
    if (IGNORED_DIRS.has(entry.name)) continue;
    const full = path.join(start, entry.name);
    if (entry.isDirectory()) {
      if (subDir === 'modules' && entry.name === 'mocks') continue;
      collectFiles(rootDir, path.relative(rootDir, full), results);
    } else if (entry.isFile()) {
      const ext = path.extname(entry.name);
      if (!SOURCE_EXTENSIONS.has(ext) || isTestOrDeclaration(entry.name)) continue;
      results.push(toPosix(path.relative(rootDir, full)));
    }
  }
  return results;
}

function resolveRelativeTarget(fromRelFile, specifier, existingFiles) {
  const base = toPosix(path.posix.normalize(path.posix.join(path.posix.dirname(fromRelFile), specifier)));
  if (existingFiles.has(base)) return base;
  for (const ext of ['.ts', '.tsx']) {
    if (existingFiles.has(`${base}${ext}`)) return `${base}${ext}`;
  }
  for (const idx of ['/index.ts', '/index.tsx']) {
    if (existingFiles.has(`${base}${idx}`)) return `${base}${idx}`;
  }
  return base;
}

function walkAst(node, visitor) {
  if (!node || typeof node !== 'object') return;
  visitor(node);
  for (const key of Object.keys(node)) {
    if (key === 'loc' || key === 'start' || key === 'end' || key === 'leadingComments' || key === 'trailingComments' || key === 'innerComments') {
      continue;
    }
    const child = node[key];
    if (Array.isArray(child)) {
      for (const item of child) {
        if (item && typeof item.type === 'string') walkAst(item, visitor);
      }
    } else if (child && typeof child.type === 'string') {
      walkAst(child, visitor);
    }
  }
}

export function extractImportsAndRawFetch(file, source) {
  const imports = [];
  const rawFetches = [];
  const ast = parse(source, {
    sourceType: 'unambiguous',
    sourceFilename: file,
    plugins: [
      'typescript',
      ...(file.endsWith('.tsx') ? ['jsx'] : []),
      'decorators-legacy',
      'importAttributes',
    ],
  });

  walkAst(ast.program, node => {
    if (
      (node.type === 'ImportDeclaration' ||
        node.type === 'ExportNamedDeclaration' ||
        node.type === 'ExportAllDeclaration') &&
      node.source &&
      typeof node.source.value === 'string'
    ) {
      imports.push({
        specifier: node.source.value,
        line: node.loc?.start?.line ?? 1,
        typeOnly: node.importKind === 'type' || node.exportKind === 'type',
      });
    } else if (
      node.type === 'CallExpression' &&
      node.callee?.type === 'Import' &&
      node.arguments?.[0]?.type === 'StringLiteral'
    ) {
      imports.push({
        specifier: node.arguments[0].value,
        line: node.loc?.start?.line ?? 1,
        typeOnly: false,
      });
    } else if (node.type === 'CallExpression') {
      const callee = node.callee;
      const isBareFetch = callee?.type === 'Identifier' && callee.name === 'fetch';
      const isGlobalFetch =
        callee?.type === 'MemberExpression' &&
        !callee.computed &&
        callee.object?.type === 'Identifier' &&
        (callee.object.name === 'window' || callee.object.name === 'globalThis' || callee.object.name === 'self') &&
        callee.property?.type === 'Identifier' &&
        callee.property.name === 'fetch';
      if (isBareFetch || isGlobalFetch) {
        rawFetches.push({line: node.loc?.start?.line ?? 1});
      }
    }
  });

  return {imports, rawFetches};
}

export function findCycles(adjacency) {
  const visited = new Set();
  const stack = new Set();
  const pathNodes = [];
  const cycles = [];
  const seenSignatures = new Set();

  const dfs = node => {
    visited.add(node);
    stack.add(node);
    pathNodes.push(node);

    for (const next of adjacency.get(node) ?? []) {
      if (!visited.has(next)) {
        dfs(next);
      } else if (stack.has(next)) {
        const startIdx = pathNodes.indexOf(next);
        const cycle = [...pathNodes.slice(startIdx), next];
        // Normalize cycle representation so duplicates are suppressed
        const core = cycle.slice(0, -1);
        const minNode = [...core].sort()[0];
        const minIdx = core.indexOf(minNode);
        const rotated = [...core.slice(minIdx), ...core.slice(0, minIdx), minNode];
        const sig = rotated.join(' -> ');
        if (!seenSignatures.has(sig)) {
          seenSignatures.add(sig);
          cycles.push(rotated);
        }
      }
    }

    pathNodes.pop();
    stack.delete(node);
  };

  for (const node of [...adjacency.keys()].sort()) {
    if (!visited.has(node)) dfs(node);
  }
  return cycles;
}

export function auditWorkspaceArchitecture(filesWithSources) {
  const existingFiles = new Set(filesWithSources.map(entry => entry.file));
  const issues = [];
  const packageGraph = new Map();
  const sharedFileGraph = new Map();

  const addEdge = (graph, from, to) => {
    if (from === to) return;
    let set = graph.get(from);
    if (!set) {
      set = new Set();
      graph.set(from, set);
    }
    set.add(to);
  };

  for (const {file, source} of filesWithSources) {
    const srcPkg = packageIdOf(file);
    if (!srcPkg) continue;
    const {imports, rawFetches} = extractImportsAndRawFetch(file, source);

    if (file.includes('/src/views/')) {
      for (const hit of rawFetches) {
        issues.push({
          rule: 'no-raw-fetch-in-views',
          file,
          line: hit.line,
          message: 'Business view calls raw fetch(); route API traffic through @simplepoint/shared/api instead',
        });
      }
    }

    for (const imp of imports) {
      let targetPkg = packageNameToId(imp.specifier);
      let resolvedFile = null;

      if (imp.specifier.startsWith('.')) {
        resolvedFile = resolveRelativeTarget(file, imp.specifier, existingFiles);
        targetPkg = packageIdOf(resolvedFile);
      }

      if (!targetPkg) continue;
      if (targetPkg !== srcPkg) {
        if (srcPkg.startsWith('libs/') && targetPkg.startsWith('modules/')) {
          issues.push({
            rule: 'no-lib-to-module-import',
            file,
            line: imp.line,
            message: `Shared library "${srcPkg}" must not import from module "${targetPkg}" (${imp.specifier})`,
          });
        } else if (srcPkg.startsWith('modules/') && targetPkg.startsWith('modules/')) {
          const edgeKey = `${file} -> ${targetPkg}`;
          if (!ALLOWED_CROSS_MODULE_EDGES.has(edgeKey)) {
            issues.push({
              rule: 'no-cross-remote-import',
              file,
              line: imp.line,
              message: `Module "${srcPkg}" must not import source from sibling module "${targetPkg}" (${imp.specifier})`,
            });
          }
        }
        if (!imp.typeOnly && targetPkg !== 'modules/mocks') {
          addEdge(packageGraph, srcPkg, targetPkg);
        }
      } else if (
        srcPkg === 'libs/shared' &&
        resolvedFile &&
        existingFiles.has(resolvedFile) &&
        !imp.typeOnly
      ) {
        addEdge(sharedFileGraph, file, resolvedFile);
      }
    }
  }

  for (const cycle of findCycles(packageGraph)) {
    issues.push({
      rule: 'no-package-cycle',
      file: cycle[0],
      line: 1,
      message: `Circular workspace package dependency: ${cycle.join(' -> ')}`,
    });
  }

  for (const cycle of findCycles(sharedFileGraph)) {
    issues.push({
      rule: 'no-shared-file-cycle',
      file: cycle[0],
      line: 1,
      message: `Circular import inside libs/shared: ${cycle.join(' -> ')}`,
    });
  }

  return {issues, fileCount: filesWithSources.length};
}

function main() {
  const scriptDir = path.dirname(fileURLToPath(import.meta.url));
  const workspaceRoot = path.resolve(scriptDir, '../..');
  const files = [
    ...collectFiles(workspaceRoot, 'libs'),
    ...collectFiles(workspaceRoot, 'modules'),
  ].sort();

  const entries = files.map(file => ({
    file,
    source: fs.readFileSync(path.join(workspaceRoot, file), 'utf8'),
  }));
  const {issues, fileCount} = auditWorkspaceArchitecture(entries);

  if (issues.length > 0) {
    console.error(`Frontend architecture boundary audit failed with ${issues.length} violation(s):`);
    for (const issue of issues) {
      console.error(`  [${issue.rule}] ${issue.file}:${issue.line} — ${issue.message}`);
    }
    process.exit(1);
  }

  console.log(`Frontend architecture boundary audit passed across ${fileCount} TS/TSX files (0 boundary violations, 0 cycles).`);
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main();
}
