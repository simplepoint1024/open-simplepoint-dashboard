import test from 'node:test';
import assert from 'node:assert/strict';
import {filterPrintableFields, isSafeLogoObjectId, printPageRuleCss, resolvePrintConfig} from './printModel.ts';

const baseDescriptor = {
  applicationId: 'app-1',
  pageId: 'page-1',
  pageName: '采购申请单',
  formName: '采购单',
  document: {
    contractVersion: '1',
    fields: [
      {fieldId: 'title', label: '标题', type: 'STRING', submitRequired: true, choices: []},
      {fieldId: 'secretNote', label: '内部备注', type: 'TEXT', submitRequired: false, choices: []},
      {fieldId: 'rawJson', label: '原始JSON', type: 'JSON', submitRequired: false, choices: []},
    ],
    scenes: [],
    rules: [],
  },
};

test('falls back cleanly to A4 portrait defaults when printTemplate is absent or disabled', () => {
  const absent = resolvePrintConfig(baseDescriptor, 'rec-1', 'https://erp.example.com');
  assert.equal(absent.customEnabled, false);
  assert.equal(absent.paperSize, 'A4');
  assert.equal(absent.orientation, 'PORTRAIT');
  assert.equal(absent.headerTitle, '采购申请单');
  assert.equal(absent.showQrCode, false);
  assert.equal(absent.hiddenFieldIds.size, 0);
  assert.deepEqual(absent.signatureLabels, []);

  const disabled = resolvePrintConfig(
    {
      ...baseDescriptor,
      document: {
        ...baseDescriptor.document,
        printTemplate: {
          enabled: false,
          paperSize: 'LETTER',
          orientation: 'LANDSCAPE',
          headerTitle: '自定义标题',
          showQrCode: true,
          watermarkText: '草稿',
          signatureLabels: ['制单人'],
          hiddenFieldIds: ['secretNote'],
        },
      },
    },
    'rec-1',
  );
  assert.equal(disabled.customEnabled, false);
  assert.equal(disabled.paperSize, 'A4');
  assert.equal(disabled.orientation, 'PORTRAIT');
  assert.equal(disabled.headerTitle, '采购申请单');
  assert.equal(disabled.hiddenFieldIds.size, 0);
});

test('resolves enabled enterprise print template, filters hiddenFieldIds, and guards logoObjectId', () => {
  const resolved = resolvePrintConfig(
    {
      ...baseDescriptor,
      document: {
        ...baseDescriptor.document,
        printTemplate: {
          enabled: true,
          paperSize: 'LETTER',
          orientation: 'LANDSCAPE',
          headerTitle: '集团采购审批单',
          subtitle: '财务归档联',
          logoObjectId: 'logo-2026_01.png',
          showQrCode: true,
          watermarkText: '内部机密',
          signatureLabels: ['制单人', '审核人', '批准人'],
          footerNote: '本单据经电子签批后生效',
          hiddenFieldIds: ['secretNote'],
        },
      },
    },
    'rec-99',
    'https://erp.example.com',
  );
  assert.equal(resolved.customEnabled, true);
  assert.equal(resolved.paperSize, 'LETTER');
  assert.equal(resolved.orientation, 'LANDSCAPE');
  assert.equal(resolved.headerTitle, '集团采购审批单');
  assert.equal(resolved.subtitle, '财务归档联');
  assert.equal(resolved.logoContentPath, '/common/object-storage/objects/logo-2026_01.png/content');
  assert.equal(resolved.showQrCode, true);
  assert.equal(resolved.watermarkText, '内部机密');
  assert.deepEqual(resolved.signatureLabels, ['制单人', '审核人', '批准人']);
  assert.equal(resolved.footerNote, '本单据经电子签批后生效');
  assert.equal(resolved.qrPayload, 'https://erp.example.com/#/app/runtime/app-1/page-1?recordId=rec-99');

  const visible = filterPrintableFields(
    baseDescriptor.document.fields,
    resolved.hiddenFieldIds,
    new Set(),
    undefined,
    () => false,
  );
  assert.deepEqual(
    visible.map((f) => f.fieldId),
    ['title'],
  );

  assert.equal(isSafeLogoObjectId('../secret'), false);
  assert.equal(isSafeLogoObjectId('javascript:alert(1)'), false);
  assert.equal(isSafeLogoObjectId('obj-01_a.png'), true);
  assert.equal(printPageRuleCss('A4', 'PORTRAIT'), '@page { size: A4 portrait; margin: 12mm; }');
  assert.equal(printPageRuleCss('LETTER', 'LANDSCAPE'), '@page { size: letter landscape; margin: 12mm; }');
});
