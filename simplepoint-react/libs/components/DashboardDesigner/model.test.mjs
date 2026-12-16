import assert from 'node:assert/strict';
import test from 'node:test';
import {
  MAX_WIDGETS,
  changeWidgetKind,
  compileEditableFilter,
  createHistory,
  diagnoseDashboard,
  duplicateWidget,
  extractEditableFilter,
  insertWidget,
  moveWidget,
  recordHistory,
  redoHistory,
  removeWidget,
  resizeWidget,
  undoHistory,
  widgetPreviewKey,
} from './model.ts';
import {
  WIDGET_PRESETS,
  createWidgetFromField,
  createWidgetFromPage,
  createWidgetFromPreset,
} from './registry.ts';

const sampleTarget = {
  applicationId: 'app-sales',
  applicationName: '销售管理',
  pageId: 'page-orders',
  pageName: '销售订单',
  formId: 'form-orders',
  formName: '销售订单',
  fields: [
    {fieldId: 'orderDate', label: '下单日期', type: 'DATE', numeric: false, groupable: true, temporal: true},
    {fieldId: 'amount', label: '订单金额', type: 'DECIMAL', numeric: true, groupable: false, temporal: false},
    {
      fieldId: 'status',
      label: '状态',
      type: 'STRING',
      numeric: false,
      groupable: true,
      temporal: false,
      choices: [
        {value: 'OPEN', label: '待处理'},
        {value: 'PAID', label: '已结清'},
      ],
    },
    {fieldId: 'region', label: '大区', type: 'STRING', numeric: false, groupable: true, temporal: false},
  ],
};

test('widget CRUD, reordering, clamping, duplication and undo/redo history', () => {
  const barPreset = WIDGET_PRESETS.find(p => p.key === 'breakdown.bar');
  const kpiPreset = WIDGET_PRESETS.find(p => p.key === 'kpi.number');
  assert.ok(barPreset && kpiPreset);

  const w1 = createWidgetFromPreset(kpiPreset, [], sampleTarget);
  const w2 = createWidgetFromPreset(barPreset, [w1], sampleTarget);

  let history = createHistory([]);
  history = recordHistory(history, insertWidget(history.present, w1));
  history = recordHistory(history, insertWidget(history.present, w2));
  assert.deepEqual(history.present.map(w => w.widgetId), [w1.widgetId, w2.widgetId]);

  const moved = moveWidget(history.present, w2.widgetId, w1.widgetId);
  assert.deepEqual(moved.map(w => w.widgetId), [w2.widgetId, w1.widgetId]);
  history = recordHistory(history, moved);

  const resized = resizeWidget(history.present, w1.widgetId, 99);
  assert.equal(resized.find(w => w.widgetId === w1.widgetId)?.span, 24);
  const resizedMin = resizeWidget(resized, w1.widgetId, 1);
  assert.equal(resizedMin.find(w => w.widgetId === w1.widgetId)?.span, 4);

  const {widgets: duplicated, duplicatedId} = duplicateWidget(resizedMin, w1.widgetId);
  assert.equal(duplicated.length, 3);
  assert.notEqual(duplicatedId, w1.widgetId);

  const removed = removeWidget(duplicated, duplicatedId);
  assert.equal(removed.length, 2);

  history = undoHistory(history);
  assert.deepEqual(history.present.map(w => w.widgetId), [w1.widgetId, w2.widgetId]);
  history = redoHistory(history);
  assert.deepEqual(history.present.map(w => w.widgetId), [w2.widgetId, w1.widgetId]);
});

test('insertWidget enforces MAX_WIDGETS cap', () => {
  const sectionPreset = WIDGET_PRESETS.find(p => p.key === 'section');
  assert.ok(sectionPreset);
  let list = [];
  for (let i = 0; i < MAX_WIDGETS; i++) {
    list = insertWidget(list, createWidgetFromPreset(sectionPreset, list));
  }
  assert.throws(() => insertWidget(list, createWidgetFromPreset(sectionPreset, list)));
});

test('widgetPreviewKey skips UI-only changes and invalidates on data changes', () => {
  const preset = WIDGET_PRESETS.find(p => p.key === 'breakdown.bar');
  assert.ok(preset);
  const base = createWidgetFromPreset(preset, [], sampleTarget);
  const styleChanged = {
    ...base,
    title: '改标题',
    subtitle: '改说明',
    tone: 'DANGER',
    span: 16,
    chartType: 'PIE',
  };
  assert.equal(widgetPreviewKey(base), widgetPreviewKey(styleChanged));

  const filterChanged = {
    ...base,
    filter: {operator: 'EQUALS', fieldId: 'status', values: ['PAID'], children: []},
  };
  assert.notEqual(widgetPreviewKey(base), widgetPreviewKey(filterChanged));
});

test('createWidgetFromField and createWidgetFromPage generate appropriate chart specs', () => {
  const fromAmount = createWidgetFromField(sampleTarget, sampleTarget.fields[1], []);
  assert.equal(fromAmount.kind, 'KPI');
  assert.equal(fromAmount.aggregation, 'SUM');
  assert.equal(fromAmount.metricFieldId, 'amount');

  const fromDate = createWidgetFromField(sampleTarget, sampleTarget.fields[0], [fromAmount]);
  assert.equal(fromDate.kind, 'TREND');
  assert.equal(fromDate.chartType, 'AREA');
  assert.equal(fromDate.timeFieldId, 'orderDate');

  const fromStatus = createWidgetFromField(sampleTarget, sampleTarget.fields[2], [fromAmount, fromDate]);
  assert.equal(fromStatus.kind, 'BREAKDOWN');
  assert.equal(fromStatus.chartType, 'DONUT');
  assert.equal(fromStatus.groupByFieldId, 'status');

  const fromPage = createWidgetFromPage(sampleTarget, []);
  assert.equal(fromPage.kind, 'ALERT_LIST');
  assert.equal(fromPage.displayFieldIds?.length, 4);
});

test('diagnoseDashboard catches misconfigured widgets and validates section/gauge/trend', () => {
  const gaugeBad = {
    widgetId: 'g1',
    title: '目标',
    kind: 'GAUGE',
    applicationId: sampleTarget.applicationId,
    pageId: sampleTarget.pageId,
    aggregation: 'SUM',
    metricFieldId: 'amount',
    targetValue: 0,
  };
  const trendBad = {
    widgetId: 't1',
    title: '趋势',
    kind: 'TREND',
    applicationId: sampleTarget.applicationId,
    pageId: sampleTarget.pageId,
    aggregation: 'COUNT',
    timeFieldId: null,
  };
  const sectionOk = {widgetId: 's1', title: '经营总览', kind: 'SECTION', span: 24};
  const issues = diagnoseDashboard([gaugeBad, trendBad, sectionOk], [sampleTarget]);
  assert.equal(issues.filter(i => i.severity === 'error').length, 2);
  assert.ok(issues.some(i => i.widgetId === 'g1'));
  assert.ok(issues.some(i => i.widgetId === 't1'));

  const switched = changeWidgetKind(trendBad, 'TREND', sampleTarget);
  assert.equal(switched.timeFieldId, 'orderDate');
});

test('editable filter extraction and compilation roundtrip cleanly and protect nested filters', () => {
  const single = {operator: 'EQUALS', fieldId: 'status', values: ['PAID'], children: []};
  const extractedSingle = extractEditableFilter(single);
  assert.equal(extractedSingle.rules.length, 1);
  assert.deepEqual(compileEditableFilter(extractedSingle), single);

  const group = {
    logic: 'OR',
    rules: [
      {id: '1', fieldId: 'status', operator: 'EQUALS', values: ['OPEN']},
      {id: '2', fieldId: 'amount', operator: 'BETWEEN', values: [100, 500]},
      {id: '3', fieldId: 'region', operator: 'IS_NOT_NULL', values: []},
    ],
  };
  const compiled = compileEditableFilter(group);
  assert.equal(compiled?.operator, 'OR');
  assert.equal(compiled?.children?.length, 3);
  assert.equal(extractEditableFilter(compiled).rules.length, 3);

  const nested = {
    operator: 'AND',
    fieldId: null,
    values: [],
    children: [
      {operator: 'OR', fieldId: null, values: [], children: [single]},
    ],
  };
  assert.equal(extractEditableFilter(nested).unsupported, true);
});
