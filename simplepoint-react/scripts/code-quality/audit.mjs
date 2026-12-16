#!/usr/bin/env node
/**
 * Frontend static code quality gate powered by @babel/parser.
 *
 * Complements `tsc --noEmit`, `ui-standards/audit.mjs`, and `audit-platform-tables.mjs`
 * with AST checks that TypeScript does not enforce:
 *   1. no-dangerously-set-inner-html — hard forbid (XSS)
 *   2. rules-of-hooks                — forbid React hook calls inside branches/loops/try-catch
 *   3. no-uncommented-empty-catch    — empty catch blocks must explain why errors are ignored
 *   4. no-explicit-any               — budget-enforced zero-regression ceiling per file
 *   5. no-ts-suppression             — budget-enforced ceiling on @ts-ignore/@ts-expect-error/@ts-nocheck
 *   6. max-file-lines                — hard cap (1000 lines) on hand-written TS/TSX production files
 */
import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {parse} from '@babel/parser';

const SOURCE_EXTENSIONS = new Set(['.ts', '.tsx']);
const IGNORED_DIRS = new Set([
  '.git', '.cache', '@mf-types', 'build', 'dist', 'node_modules',
  'generated', '__tests__', 'fixtures', '__fixtures__',
]);
const IGNORED_MODULE_NAMES = new Set(['mocks']);
const DEFAULT_MAX_FILE_LINES = 1000;
const HOOK_NAME = /^use[A-Z0-9]/;
const BRANCH_OR_LOOP_NODES = new Set([
  'IfStatement',
  'ConditionalExpression',
  'ForStatement',
  'ForInStatement',
  'ForOfStatement',
  'WhileStatement',
  'DoWhileStatement',
  'SwitchCase',
  'TryStatement',
  'CatchClause',
]);
const FUNCTION_NODES = new Set([
  'FunctionDeclaration',
  'FunctionExpression',
  'ArrowFunctionExpression',
  'ObjectMethod',
  'ClassMethod',
]);

const toPosix = value => value.split(path.sep).join('/');

const isTestOrDeclaration = name =>
  name.endsWith('.d.ts') || /\.(?:test|spec)\.(?:ts|tsx|js|jsx|mjs)$/.test(name);

const isReactComponentOrHookName = name =>
  typeof name === 'string' && (/^[A-Z]/.test(name) || HOOK_NAME.test(name));

const getFunctionName = (node, parent) => {
  if (node.id?.name) return node.id.name;
  if (parent?.type === 'VariableDeclarator' && parent.id?.type === 'Identifier') {
    return parent.id.name;
  }
  if (parent?.type === 'Property' && parent.key?.type === 'Identifier') {
    return parent.key.name;
  }
  if (parent?.type === 'ExportDefaultDeclaration') {
    return 'DefaultExportComponent';
  }
  return null;
};

const getCalledHookName = callee => {
  if (!callee) return null;
  if (callee.type === 'Identifier' && HOOK_NAME.test(callee.name)) {
    return callee.name;
  }
  if (
    callee.type === 'MemberExpression' &&
    !callee.computed &&
    callee.object?.type === 'Identifier' &&
    callee.object.name === 'React' &&
    callee.property?.type === 'Identifier' &&
    HOOK_NAME.test(callee.property.name)
  ) {
    return `React.${callee.property.name}`;
  }
  return null;
};

const hasCommentInRange = (comments, start, end) =>
  comments.some(comment => comment.start >= start && comment.end <= end);

/**
 * Analyze a single TS/TSX source string and return structured findings + metric counts.
 */
export function analyzeSource({file, source, maxFileLines = DEFAULT_MAX_FILE_LINES, skipLineLimit = false}) {
  const issues = [];
  const lineCount = source === '' ? 0 : source.split(/\r?\n/).length;
  if (!skipLineLimit && lineCount > maxFileLines) {
    issues.push({
      rule: 'max-file-lines',
      file,
      line: lineCount,
      message: `File has ${lineCount} lines, exceeding the ${maxFileLines}-line ceiling`,
    });
  }

  let ast;
  try {
    ast = parse(source, {
      sourceType: 'unambiguous',
      sourceFilename: file,
      plugins: [
        'typescript',
        ...(file.endsWith('.tsx') ? ['jsx'] : []),
        'decorators-legacy',
        'importAttributes',
      ],
    });
  } catch (error) {
    issues.push({
      rule: 'parse-error',
      file,
      line: 1,
      message: error instanceof Error ? error.message : String(error),
    });
    return {issues, anyCount: 0, tsSuppressionCount: 0, lineCount};
  }

  const comments = ast.comments ?? [];
  let tsSuppressionCount = 0;
  for (const comment of comments) {
    if (/@ts-(?:ignore|expect-error|nocheck)\b/.test(comment.value)) {
      tsSuppressionCount += 1;
    }
  }

  let anyCount = 0;

  const walk = (node, parent, inControlFlow, insideTopComponentOrHook, nestedNonHookFn) => {
    if (!node || typeof node !== 'object') return;
    if (Array.isArray(node)) {
      for (const child of node) {
        walk(child, parent, inControlFlow, insideTopComponentOrHook, nestedNonHookFn);
      }
      return;
    }

    if (node.type === 'TSAnyKeyword') {
      anyCount += 1;
    }

    if (
      node.type === 'JSXAttribute' &&
      node.name?.type === 'JSXIdentifier' &&
      node.name.name === 'dangerouslySetInnerHTML'
    ) {
      issues.push({
        rule: 'no-dangerously-set-inner-html',
        file,
        line: node.loc?.start?.line ?? 1,
        message: 'dangerouslySetInnerHTML is forbidden; use safe rendering helpers instead',
      });
    }

    if (
      node.type === 'CatchClause' &&
      node.body?.type === 'BlockStatement' &&
      node.body.body.length === 0 &&
      !hasCommentInRange(comments, node.body.start, node.body.end)
    ) {
      issues.push({
        rule: 'no-uncommented-empty-catch',
        file,
        line: node.loc?.start?.line ?? 1,
        message: 'Empty catch block must include a comment explaining why the error is intentionally ignored',
      });
    }

    if (node.type === 'CallExpression' || node.type === 'OptionalCallExpression') {
      const hookName = getCalledHookName(node.callee);
      if (hookName) {
        if (inControlFlow) {
          issues.push({
            rule: 'rules-of-hooks',
            file,
            line: node.loc?.start?.line ?? 1,
            message: `React hook "${hookName}" must not be called conditionally, inside loops, or inside try/catch`,
          });
        } else if (nestedNonHookFn) {
          issues.push({
            rule: 'rules-of-hooks',
            file,
            line: node.loc?.start?.line ?? 1,
            message: `React hook "${hookName}" must not be called inside a nested callback or helper function`,
          });
        }
      }
    }

    let nextInControlFlow = inControlFlow;
    let nextInsideTop = insideTopComponentOrHook;
    let nextNestedNonHook = nestedNonHookFn;

    if (FUNCTION_NODES.has(node.type)) {
      const fnName = getFunctionName(node, parent);
      const isComponentOrHook = isReactComponentOrHookName(fnName);
      if (isComponentOrHook && !insideTopComponentOrHook) {
        nextInsideTop = true;
        nextInControlFlow = false;
        nextNestedNonHook = false;
      } else if (insideTopComponentOrHook) {
        // Nested callback/function inside a component or custom hook
        nextInControlFlow = false;
        nextNestedNonHook = !isComponentOrHook;
      } else {
        // Top-level plain helper function
        nextInControlFlow = false;
        nextNestedNonHook = false;
      }
    } else if (BRANCH_OR_LOOP_NODES.has(node.type)) {
      nextInControlFlow = true;
    }

    for (const [key, value] of Object.entries(node)) {
      if (['comments', 'errors', 'extra', 'loc', 'tokens', 'start', 'end'].includes(key)) continue;
      if (!value || typeof value !== 'object') continue;
      if (node.type === 'LogicalExpression' && key === 'right') {
        walk(value, node, true, nextInsideTop, nextNestedNonHook);
      } else if (node.type === 'IfStatement' && key === 'test') {
        walk(value, node, inControlFlow, nextInsideTop, nextNestedNonHook);
      } else if (node.type === 'ConditionalExpression' && key === 'test') {
        walk(value, node, inControlFlow, nextInsideTop, nextNestedNonHook);
      } else {
        walk(value, node, nextInControlFlow, nextInsideTop, nextNestedNonHook);
      }
    }
  };

  walk(ast.program, null, false, false, false);
  return {issues, anyCount, tsSuppressionCount, lineCount};
}

export function collectProductionSources(reactRoot) {
  const roots = [];
  const libsDir = path.join(reactRoot, 'libs');
  if (fs.existsSync(libsDir)) {
    for (const entry of fs.readdirSync(libsDir, {withFileTypes: true})) {
      if (!entry.isDirectory() || IGNORED_DIRS.has(entry.name)) continue;
      roots.push(path.join(libsDir, entry.name));
    }
  }
  const modulesDir = path.join(reactRoot, 'modules');
  if (fs.existsSync(modulesDir)) {
    for (const entry of fs.readdirSync(modulesDir, {withFileTypes: true})) {
      if (!entry.isDirectory() || IGNORED_DIRS.has(entry.name) || IGNORED_MODULE_NAMES.has(entry.name)) {
        continue;
      }
      const srcDir = path.join(modulesDir, entry.name, 'src');
      if (fs.existsSync(srcDir)) roots.push(srcDir);
    }
  }

  const files = [];
  const visit = dir => {
    for (const entry of fs.readdirSync(dir, {withFileTypes: true})) {
      if (entry.isDirectory()) {
        if (!IGNORED_DIRS.has(entry.name)) visit(path.join(dir, entry.name));
        continue;
      }
      if (!SOURCE_EXTENSIONS.has(path.extname(entry.name)) || isTestOrDeclaration(entry.name)) {
        continue;
      }
      files.push(path.join(dir, entry.name));
    }
  };
  roots.sort().forEach(visit);
  return files.sort().map(abs => ({
    file: toPosix(path.relative(reactRoot, abs)),
    source: fs.readFileSync(abs, 'utf8'),
  }));
}

export function runCodeQualityAudit({sources, budget = {}}) {
  const maxFileLines = budget.maxFileLines ?? DEFAULT_MAX_FILE_LINES;
  const maxFileLineExemptions = new Set(budget.maxFileLineExemptions ?? []);
  const anyBudgets = budget.explicitAnyByFile ?? {};
  const tsSuppressBudgets = budget.tsSuppressionsByFile ?? {};

  const issues = [];
  const actualAny = {};
  const actualTsSuppress = {};
  let totalAny = 0;
  let totalTsSuppress = 0;

  for (const {file, source} of sources) {
    const result = analyzeSource({
      file,
      source,
      maxFileLines,
      skipLineLimit: maxFileLineExemptions.has(file),
    });
    issues.push(...result.issues);

    if (result.anyCount > 0) {
      actualAny[file] = result.anyCount;
      totalAny += result.anyCount;
    }
    const allowedAny = anyBudgets[file] ?? 0;
    if (result.anyCount > allowedAny) {
      issues.push({
        rule: 'no-explicit-any',
        file,
        line: 1,
        message: `Found ${result.anyCount} explicit \`any\` usage(s), exceeding budget (${allowedAny})`,
      });
    }

    if (result.tsSuppressionCount > 0) {
      actualTsSuppress[file] = result.tsSuppressionCount;
      totalTsSuppress += result.tsSuppressionCount;
    }
    const allowedSuppress = tsSuppressBudgets[file] ?? 0;
    if (result.tsSuppressionCount > allowedSuppress) {
      issues.push({
        rule: 'no-ts-suppression',
        file,
        line: 1,
        message: `Found ${result.tsSuppressionCount} @ts-* suppression(s), exceeding budget (${allowedSuppress})`,
      });
    }
  }

  return {
    issues,
    summary: {
      files: sources.length,
      totalAny,
      totalTsSuppress,
      actualAny,
      actualTsSuppress,
    },
  };
}

const isCli = process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);
if (isCli) {
  const scriptDir = path.dirname(fileURLToPath(import.meta.url));
  const reactRoot = path.resolve(scriptDir, '../..');
  const budgetFile = path.join(scriptDir, 'budgets.json');
  const writeBudget = process.argv.includes('--write-budget');
  const budget = fs.existsSync(budgetFile)
    ? JSON.parse(fs.readFileSync(budgetFile, 'utf8'))
    : {maxFileLines: DEFAULT_MAX_FILE_LINES, maxFileLineExemptions: [], explicitAnyByFile: {}, tsSuppressionsByFile: {}};

  const sources = collectProductionSources(reactRoot);
  if (writeBudget) {
    const result = runCodeQualityAudit({sources, budget: {...budget, explicitAnyByFile: {}, tsSuppressionsByFile: {}}});
    const nextBudget = {
      version: 1,
      maxFileLines: budget.maxFileLines ?? DEFAULT_MAX_FILE_LINES,
      maxFileLineExemptions: budget.maxFileLineExemptions ?? [],
      explicitAnyByFile: Object.fromEntries(
        Object.entries(result.summary.actualAny).sort(([a], [b]) => a.localeCompare(b)),
      ),
      tsSuppressionsByFile: Object.fromEntries(
        Object.entries(result.summary.actualTsSuppress).sort(([a], [b]) => a.localeCompare(b)),
      ),
    };
    fs.writeFileSync(budgetFile, `${JSON.stringify(nextBudget, null, 2)}\n`);
    console.log(
      `Updated code-quality budgets across ${result.summary.files} files: `
      + `${result.summary.totalAny} explicit any, ${result.summary.totalTsSuppress} @ts-* suppressions.`,
    );
    process.exit(0);
  }

  const result = runCodeQualityAudit({sources, budget});
  if (result.issues.length > 0) {
    console.error(`Code quality audit failed with ${result.issues.length} issue(s):`);
    for (const issue of result.issues) {
      console.error(`- [${issue.rule}] ${issue.file}:${issue.line} ${issue.message}`);
    }
    process.exit(1);
  }
  console.log(
    `Code quality audit passed across ${result.summary.files} TS/TSX files `
    + `(explicit any: ${result.summary.totalAny}, @ts-* suppressions: ${result.summary.totalTsSuppress}).`,
  );
}
