import assert from 'node:assert/strict';
import test from 'node:test';
import {
  coerceParameterValue,
  detectDangerousSql,
  extractSqlParameters,
  formatRowAsMarkdown,
  formatRowAsSqlInsert,
  tryFormatJsonCell,
} from './sqlConsoleParameters.ts';

test('extractSqlParameters parses named and positional params while skipping casts, literals, comments', () => {
  const sql = `
    -- ignore :commentParam and ?
    SELECT now()::text, ':literalParam', "col?name", $$body :inDollar$$
    FROM orders
    WHERE tenant_id = :tenantId
      AND status = \${status}
      AND created_by = :tenantId
      AND amount > ?
  `;
  const result = extractSqlParameters(sql);
  assert.deepEqual(result.named, ['tenantId', 'status']);
  assert.equal(result.positionalCount, 1);
});

test('detectDangerousSql flags destructive DDL and unguarded DELETE/UPDATE', () => {
  assert.deepEqual(detectDangerousSql('DROP TABLE users'), {
    dangerous: true,
    reason: 'DDL_DESTRUCTIVE',
    keyword: 'DROP',
  });
  assert.deepEqual(detectDangerousSql('/* note */ TRUNCATE TABLE logs'), {
    dangerous: true,
    reason: 'DDL_DESTRUCTIVE',
    keyword: 'TRUNCATE',
  });
  assert.deepEqual(detectDangerousSql('DELETE FROM users'), {
    dangerous: true,
    reason: 'DELETE_WITHOUT_WHERE',
    keyword: 'DELETE',
  });
  assert.deepEqual(detectDangerousSql('UPDATE users SET active = false'), {
    dangerous: true,
    reason: 'UPDATE_WITHOUT_WHERE',
    keyword: 'UPDATE',
  });
  // Subquery WHERE does not count as outer WHERE!
  assert.equal(
    detectDangerousSql('UPDATE users SET cnt = (SELECT count(*) FROM logs WHERE ok = true)').dangerous,
    true,
  );
  // Proper outer WHERE is safe
  assert.equal(detectDangerousSql('DELETE FROM users WHERE id = 1').dangerous, false);
  assert.equal(detectDangerousSql('UPDATE users SET name = \'A\' WHERE id = 1').dangerous, false);
  assert.equal(detectDangerousSql('SELECT * FROM users').dangerous, false);
});

test('coerceParameterValue and row formatters produce clean output', () => {
  assert.equal(coerceParameterValue('42.5', 'number'), 42.5);
  assert.equal(coerceParameterValue('true', 'boolean'), true);
  assert.equal(coerceParameterValue('ignored', 'null'), null);
  assert.deepEqual(coerceParameterValue('{"a":1}', 'json'), {a: 1});

  const insert = formatRowAsSqlInsert('hr_leave', [{name: 'id'}, {name: 'name'}], [7, 'O\'Brien']);
  assert.equal(insert, 'INSERT INTO hr_leave ("id", "name") VALUES (7, \'O\'\'Brien\');');

  const md = formatRowAsMarkdown([{name: 'id'}, {name: 'note'}], [1, 'a|b']);
  assert.match(md, /\| id \| note \|/);
  assert.match(md, /\| 1 \| a\\\|b \|/);

  const jsonCell = tryFormatJsonCell('{"k":1}');
  assert.equal(jsonCell.isJson, true);
  assert.match(jsonCell.formatted, /"k": 1/);
});
