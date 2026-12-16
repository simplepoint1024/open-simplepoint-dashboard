export type ParameterValueType = 'string' | 'number' | 'boolean' | 'null' | 'json';

export type DetectedSqlParameters = {
  named: string[];
  positionalCount: number;
};

export type DangerousSqlCheck = {
  dangerous: boolean;
  reason?: 'DDL_DESTRUCTIVE' | 'DELETE_WITHOUT_WHERE' | 'UPDATE_WITHOUT_WHERE';
  keyword?: string;
};

const isIdentStart = (ch: string) => /[A-Za-z_]/.test(ch);
const isIdentPart = (ch: string) => /[A-Za-z0-9_]/.test(ch);

const tryDollarTag = (sql: string, index: number): string | null => {
  if (sql[index] !== '$') return null;
  let j = index + 1;
  while (j < sql.length && /[A-Za-z0-9_]/.test(sql[j])) j += 1;
  if (j < sql.length && sql[j] === '$') {
    return sql.slice(index, j + 1);
  }
  return null;
};

/**
 * Extracts named (:param, ${param}) and positional (?) SQL parameters while ignoring
 * string literals, quoted identifiers, comments, dollar-quoted blocks, and PostgreSQL ::type casts.
 */
export const extractSqlParameters = (sql: string): DetectedSqlParameters => {
  const named: string[] = [];
  const seen = new Set<string>();
  let positionalCount = 0;

  let i = 0;
  const len = sql.length;
  while (i < len) {
    const ch = sql[i];
    const next = i + 1 < len ? sql[i + 1] : '';

    // Single-line comment --
    if (ch === '-' && next === '-') {
      i += 2;
      while (i < len && sql[i] !== '\n') i += 1;
      continue;
    }
    // Block comment /* ... */
    if (ch === '/' && next === '*') {
      i += 2;
      while (i + 1 < len && !(sql[i] === '*' && sql[i + 1] === '/')) i += 1;
      i = Math.min(len, i + 2);
      continue;
    }
    // Single-quoted literal '...'
    if (ch === '\'') {
      i += 1;
      while (i < len) {
        if (sql[i] === '\'' && sql[i + 1] === '\'') {
          i += 2;
          continue;
        }
        if (sql[i] === '\'') {
          i += 1;
          break;
        }
        i += 1;
      }
      continue;
    }
    // Double-quoted identifier "..."
    if (ch === '"') {
      i += 1;
      while (i < len) {
        if (sql[i] === '"' && sql[i + 1] === '"') {
          i += 2;
          continue;
        }
        if (sql[i] === '"') {
          i += 1;
          break;
        }
        i += 1;
      }
      continue;
    }
    // Backtick identifier `...`
    if (ch === '`') {
      i += 1;
      while (i < len) {
        if (sql[i] === '`' && sql[i + 1] === '`') {
          i += 2;
          continue;
        }
        if (sql[i] === '`') {
          i += 1;
          break;
        }
        i += 1;
      }
      continue;
    }
    // Named parameter ${name}
    if (ch === '$' && next === '{') {
      let j = i + 2;
      if (j < len && isIdentStart(sql[j])) {
        while (j < len && isIdentPart(sql[j])) j += 1;
        if (j < len && sql[j] === '}') {
          const name = sql.slice(i + 2, j);
          if (!seen.has(name)) {
            seen.add(name);
            named.push(name);
          }
          i = j + 1;
          continue;
        }
      }
    }
    // PostgreSQL dollar-quoted block $$...$$ or $tag$...$tag$
    if (ch === '$') {
      const tag = tryDollarTag(sql, i);
      if (tag) {
        const end = sql.indexOf(tag, i + tag.length);
        i = end >= 0 ? end + tag.length : len;
        continue;
      }
    }
    // PostgreSQL type cast ::type or assignment :=
    if (ch === ':' && (next === ':' || next === '=')) {
      i += 2;
      continue;
    }
    // Named parameter :name
    if (ch === ':' && isIdentStart(next)) {
      const prev = i > 0 ? sql[i - 1] : '';
      if (!isIdentPart(prev)) {
        let j = i + 2;
        while (j < len && isIdentPart(sql[j])) j += 1;
        const name = sql.slice(i + 1, j);
        if (!seen.has(name)) {
          seen.add(name);
          named.push(name);
        }
        i = j;
        continue;
      }
    }
    // Positional parameter ?
    if (ch === '?') {
      positionalCount += 1;
      i += 1;
      continue;
    }
    i += 1;
  }

  return {named, positionalCount};
};

const stripCommentsAndLiterals = (sql: string): string => {
  let out = '';
  let i = 0;
  const len = sql.length;
  while (i < len) {
    const ch = sql[i];
    const next = i + 1 < len ? sql[i + 1] : '';
    if (ch === '-' && next === '-') {
      i += 2;
      while (i < len && sql[i] !== '\n') i += 1;
      out += ' ';
      continue;
    }
    if (ch === '/' && next === '*') {
      i += 2;
      while (i + 1 < len && !(sql[i] === '*' && sql[i + 1] === '/')) i += 1;
      i = Math.min(len, i + 2);
      out += ' ';
      continue;
    }
    if (ch === '\'' || ch === '"' || ch === '`') {
      const quote = ch;
      i += 1;
      while (i < len) {
        if (sql[i] === quote && sql[i + 1] === quote) {
          i += 2;
          continue;
        }
        if (sql[i] === quote) {
          i += 1;
          break;
        }
        i += 1;
      }
      out += ' ';
      continue;
    }
    out += ch;
    i += 1;
  }
  return out;
};

const hasTopLevelWhere = (sanitized: string): boolean => {
  let depth = 0;
  let token = '';
  for (let i = 0; i <= sanitized.length; i += 1) {
    const ch = i < sanitized.length ? sanitized[i] : ' ';
    if (ch === '(') {
      depth += 1;
      token = '';
      continue;
    }
    if (ch === ')') {
      depth = Math.max(0, depth - 1);
      token = '';
      continue;
    }
    if (/[A-Za-z0-9_]/.test(ch)) {
      token += ch;
    } else {
      if (depth === 0 && token.toUpperCase() === 'WHERE') {
        return true;
      }
      token = '';
    }
  }
  return false;
};

/** Detects destructive DDL or unguarded full-table UPDATE / DELETE statements before execution. */
export const detectDangerousSql = (sql: string): DangerousSqlCheck => {
  const sanitized = stripCommentsAndLiterals(sql).trim();
  if (!sanitized) return {dangerous: false};
  const firstMatch = sanitized.match(/^([A-Za-z]+)/);
  if (!firstMatch) return {dangerous: false};
  const keyword = firstMatch[1].toUpperCase();
  if (keyword === 'DROP' || keyword === 'TRUNCATE' || keyword === 'ALTER') {
    return {dangerous: true, reason: 'DDL_DESTRUCTIVE', keyword};
  }
  if (keyword === 'DELETE' && !hasTopLevelWhere(sanitized)) {
    return {dangerous: true, reason: 'DELETE_WITHOUT_WHERE', keyword};
  }
  if (keyword === 'UPDATE' && !hasTopLevelWhere(sanitized)) {
    return {dangerous: true, reason: 'UPDATE_WITHOUT_WHERE', keyword};
  }
  return {dangerous: false};
};

export const coerceParameterValue = (raw: string, type: ParameterValueType): unknown => {
  if (type === 'null') return null;
  if (type === 'boolean') {
    return raw.trim().toLowerCase() === 'true' || raw.trim() === '1';
  }
  if (type === 'number') {
    const trimmed = raw.trim();
    if (!trimmed) return null;
    const parsed = Number(trimmed);
    if (Number.isNaN(parsed)) {
      throw new Error(`Invalid number parameter: ${raw}`);
    }
    return parsed;
  }
  if (type === 'json') {
    return JSON.parse(raw);
  }
  return raw;
};

const toSqlLiteral = (value: unknown): string => {
  if (value === null || value === undefined) return 'NULL';
  if (typeof value === 'number') return Number.isFinite(value) ? String(value) : `'${String(value)}'`;
  if (typeof value === 'boolean') return value ? 'TRUE' : 'FALSE';
  const text = typeof value === 'object' ? JSON.stringify(value) : String(value);
  return `'${text.replace(/'/g, '\'\'')}'`;
};

export const formatRowAsSqlInsert = (
  tableName: string,
  columns: ReadonlyArray<{name: string}>,
  values: ReadonlyArray<unknown>,
): string => {
  const safeTable = tableName.trim() || 'export_table';
  const cols = columns.map((col, idx) => `"${(col.name || `column_${idx + 1}`).replace(/"/g, '""')}"`).join(', ');
  const vals = columns.map((_, idx) => toSqlLiteral(values[idx])).join(', ');
  return `INSERT INTO ${safeTable} (${cols}) VALUES (${vals});`;
};

export const formatRowAsMarkdown = (
  columns: ReadonlyArray<{name: string}>,
  values: ReadonlyArray<unknown>,
): string => {
  const header = `| ${columns.map((c, idx) => (c.name || `column_${idx + 1}`).replace(/\|/g, '\\|')).join(' | ')} |`;
  const divider = `| ${columns.map(() => '---').join(' | ')} |`;
  const row = `| ${columns.map((_, idx) => {
    const val = values[idx];
    if (val === null || val === undefined) return 'NULL';
    const str = typeof val === 'object' ? JSON.stringify(val) : String(val);
    return str.replace(/\r?\n/g, ' ').replace(/\|/g, '\\|');
  }).join(' | ')} |`;
  return `${header}\n${divider}\n${row}`;
};

export const tryFormatJsonCell = (value: unknown): {formatted: string; isJson: boolean} => {
  if (value === null || value === undefined) return {formatted: 'NULL', isJson: false};
  if (typeof value === 'object') {
    try {
      return {formatted: JSON.stringify(value, null, 2), isJson: true};
    } catch {
      return {formatted: String(value), isJson: false};
    }
  }
  const text = String(value);
  const trimmed = text.trim();
  if ((trimmed.startsWith('{') && trimmed.endsWith('}'))
    || (trimmed.startsWith('[') && trimmed.endsWith(']'))) {
    try {
      return {formatted: JSON.stringify(JSON.parse(trimmed), null, 2), isJson: true};
    } catch {
      return {formatted: text, isJson: false};
    }
  }
  return {formatted: text, isJson: false};
};
