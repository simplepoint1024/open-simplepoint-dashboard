import assert from 'node:assert/strict';
import test from 'node:test';
import {
  evaluateBackendDiffCoverage,
  parseChangedJavaLines,
  parseJacocoXml,
  toJacocoSourceKey,
} from './check-backend-coverage.mjs';

const sampleXml = `<?xml version="1.0" encoding="UTF-8"?>
<report name="demo">
  <package name="org/simplepoint/demo">
    <sourcefile name="Calculator.java">
      <line nr="10" mi="0" ci="3" mb="0" cb="2"/>
      <line nr="11" mi="2" ci="0" mb="2" cb="0"/>
      <line nr="12" mi="0" ci="1" mb="0" cb="0"/>
    </sourcefile>
  </package>
  <counter type="LINE" missed="1" covered="2"/>
  <counter type="BRANCH" missed="2" covered="2"/>
</report>`;

test('parseJacocoXml extracts report-level counters and per-sourcefile line statuses', () => {
  const parsed = parseJacocoXml(sampleXml);
  assert.equal(parsed.overall.linesCovered, 2);
  assert.equal(parsed.overall.linesTotal, 3);
  assert.equal(parsed.overall.branchesCovered, 2);
  assert.equal(parsed.overall.branchesTotal, 4);
  assert.equal(parsed.sourceFiles.get('org/simplepoint/demo/Calculator.java').get(10).covered, 3);
  assert.equal(parsed.sourceFiles.get('org/simplepoint/demo/Calculator.java').get(11).covered, 0);
});

test('toJacocoSourceKey maps Java/Kotlin main paths and ignores test paths', () => {
  assert.equal(
    toJacocoSourceKey('simplepoint-calculation/src/main/java/org/simplepoint/demo/Calculator.java'),
    'org/simplepoint/demo/Calculator.java',
  );
  assert.equal(
    toJacocoSourceKey('simplepoint-calculation/src/test/java/org/simplepoint/demo/CalculatorTest.java'),
    null,
  );
});

test('evaluateBackendDiffCoverage computes changed executable line coverage accurately', () => {
  const {sourceFiles} = parseJacocoXml(sampleXml);
  const diff = [
    '+++ b/simplepoint-calculation/src/main/java/org/simplepoint/demo/Calculator.java',
    '@@ -9,0 +10,3 @@',
    '+line 10',
    '+line 11',
    '+line 12',
  ].join('\n');
  const changed = parseChangedJavaLines(diff);
  const stats = evaluateBackendDiffCoverage(sourceFiles, changed);
  assert.equal(stats.executable, 3);
  assert.equal(stats.covered, 2);
  assert.deepEqual(stats.missed, [
    'simplepoint-calculation/src/main/java/org/simplepoint/demo/Calculator.java:11',
  ]);
});
