import assert from 'node:assert/strict';
import test from 'node:test';
import {
  applyPersonalOverlayLocally,
  buildPersonalOverlayFromDesktop,
  clampSpan,
  createInstanceFromDefinition,
  createPortalHistory,
  diagnosePortalDocument,
  duplicatePortalWidget,
  filterPreviewWidgets,
  insertPortalWidget,
  movePortalWidget,
  nextInstanceId,
  parsePortalErrorEnvelope,
  recordPortalHistory,
  redoPortalHistory,
  reindexWidgets,
  removePortalWidget,
  resizePortalWidget,
  undoPortalHistory,
  updatePortalWidget,
} from './portalCore.ts';
import {MAX_PORTAL_WIDGETS, PORTAL_CONTRACT_VERSION} from './types.ts';

function makeWidget(overrides = {}) {
  return {
    instanceId: 'w_item_1',
    widgetType: 'personal.overview',
    widgetVersion: '1',
    title: 'Overview',
    layout: {span: 12, minHeight: 200, order: 0},
    mobile: {visible: true, order: 0, mode: 'FULL'},
    locked: false,
    config: {},
    ...overrides,
  };
}

function makeDoc(widgets) {
  return {
    contractVersion: PORTAL_CONTRACT_VERSION,
    layout: {columns: 24, rowHeight: 72, gap: 16},
    widgets,
  };
}

test('locked widgets cannot be hidden or resized by employee overlay', () => {
  const baseDoc = makeDoc([
    makeWidget({instanceId: 'w_banner', widgetType: 'platform.welcome', locked: true, layout: {span: 24, order: 0}}),
    makeWidget({instanceId: 'w_tasks', widgetType: 'personal.overview', locked: false, layout: {span: 16, order: 1}}),
    makeWidget({instanceId: 'w_news', widgetType: 'personal.notifications', locked: false, layout: {span: 8, order: 2}}),
  ]);
  const result = applyPersonalOverlayLocally(baseDoc, {
    hiddenInstanceIds: ['w_banner', 'w_news'],
    widgetOrder: ['w_tasks', 'w_banner'],
    widgetSpans: {w_banner: 6, w_tasks: 24},
  });
  assert.equal(result.widgets.length, 2);
  assert.equal(result.widgets[0].instanceId, 'w_tasks');
  assert.equal(result.widgets[0].layout.span, 24);
  assert.equal(result.widgets[0].layout.order, 0);
  assert.equal(result.widgets[1].instanceId, 'w_banner');
  assert.equal(result.widgets[1].layout.span, 24, 'locked banner must retain span 24');
  assert.equal(result.widgets[1].layout.order, 1);
  assert.equal(applyPersonalOverlayLocally(baseDoc, null), baseDoc);
});

test('buildPersonalOverlayFromDesktop never hides or resizes locked blocks and ignores unknown IDs', () => {
  const baseDoc = makeDoc([
    makeWidget({instanceId: 'w_locked', locked: true, layout: {span: 24, order: 0}}),
    makeWidget({instanceId: 'w_free_a', locked: false, layout: {span: 12, order: 1}}),
    makeWidget({instanceId: 'w_free_b', locked: false, layout: {span: 12, order: 2}}),
  ]);
  // Simulate an employee attempting to remove w_locked and w_free_b, resize w_locked to 6, resize w_free_a to 30, and inject an unknown id
  const edited = [
    makeWidget({instanceId: 'w_free_a', locked: false, layout: {span: 30, order: 0}}),
    makeWidget({instanceId: 'w_locked', locked: true, layout: {span: 6, order: 1}}),
    makeWidget({instanceId: 'w_unknown', locked: false, layout: {span: 8, order: 2}}),
  ];
  const overlay = buildPersonalOverlayFromDesktop(baseDoc, edited);
  assert.deepEqual(overlay.hiddenInstanceIds, ['w_free_b']);
  assert.deepEqual(overlay.widgetOrder, ['w_free_a', 'w_locked']);
  assert.deepEqual(overlay.widgetSpans, {w_free_a: 24});
});

test('span clamping keeps widget grid widths within 4..24 and handles non-finite inputs', () => {
  assert.equal(clampSpan(2), 4);
  assert.equal(clampSpan(36), 24);
  assert.equal(clampSpan(12.4), 12);
  assert.equal(clampSpan(12.6), 13);
  assert.equal(clampSpan(Number.NaN), 12);
  assert.equal(clampSpan(Number.POSITIVE_INFINITY), 12);
});

test('history helpers support record, undo, redo, branch reset, and 40-step cap', () => {
  const w1 = makeWidget({instanceId: 'w_1', title: 'One'});
  const w2 = makeWidget({instanceId: 'w_2', title: 'Two'});
  const w3 = makeWidget({instanceId: 'w_3', title: 'Three'});

  let history = createPortalHistory([w1]);
  assert.equal(history.past.length, 0);
  assert.equal(history.present.length, 1);
  assert.equal(undoPortalHistory(history), history, 'undo at initial state is a no-op');
  assert.equal(redoPortalHistory(history), history, 'redo with empty future is a no-op');

  history = recordPortalHistory(history, [w1, w2]);
  history = recordPortalHistory(history, [w1, w2, w3]);
  assert.equal(history.past.length, 2);
  assert.deepEqual(history.present.map(w => w.layout.order), [0, 1, 2]);

  history = undoPortalHistory(history);
  assert.equal(history.present.length, 2);
  assert.equal(history.future.length, 1);

  history = redoPortalHistory(history);
  assert.equal(history.present.length, 3);
  assert.equal(history.future.length, 0);

  history = undoPortalHistory(history);
  // Recording a fresh mutation must discard redo future
  history = recordPortalHistory(history, [w2]);
  assert.equal(history.future.length, 0);
  assert.deepEqual(history.present.map(w => w.instanceId), ['w_2']);

  // Past stack is capped at 40 entries
  for (let i = 0; i < 55; i += 1) {
    history = recordPortalHistory(history, [makeWidget({instanceId: `w_step_${i}`})]);
  }
  assert.equal(history.past.length, 40);
});

test('widget CRUD helpers enforce uniqueness, ordering, cloning, and singleton limits', () => {
  const def = {
    widgetType: 'app.metric-card',
    version: '2',
    category: 'LOWCODE',
    title: 'KPI Card',
    defaultLayout: {span: 8, minHeight: 160, order: 0},
    defaultMobile: {visible: true, order: 0, mode: 'COMPACT'},
    defaultConfig: {aggregation: 'COUNT', nested: {k: 1}},
    requiredAuthorities: [],
    supportedClients: ['WEB', 'MOBILE'],
    configurable: true,
    allowMultiple: true,
    builtin: true,
  };
  const first = createInstanceFromDefinition(def, []);
  assert.equal(first.instanceId, 'w_app_metric_card_1');
  assert.equal(first.layout.span, 8);

  const second = createInstanceFromDefinition(def, [first]);
  assert.equal(second.instanceId, 'w_app_metric_card_2');
  assert.equal(nextInstanceId('!!!', []), 'w_widget_1');

  let list = insertPortalWidget([first], second, 0);
  assert.deepEqual(list.map(w => w.instanceId), [second.instanceId, first.instanceId]);
  assert.deepEqual(list.map(w => w.layout.order), [0, 1]);

  list = movePortalWidget(list, second.instanceId, first.instanceId);
  assert.deepEqual(list.map(w => w.instanceId), [first.instanceId, second.instanceId]);

  list = resizePortalWidget(list, first.instanceId, 99);
  assert.equal(list[0].layout.span, 24);

  list = updatePortalWidget(list, first.instanceId, {locked: true, config: {aggregation: 'SUM'}});
  assert.equal(list[0].locked, true);
  assert.equal(list[0].config.aggregation, 'SUM');

  const dup = duplicatePortalWidget(list, first.instanceId, def);
  assert.equal(dup.widgets.length, 3);
  assert.equal(dup.widgets[1].instanceId, dup.duplicatedId);
  assert.notEqual(dup.widgets[1].config, dup.widgets[0].config);

  assert.throws(
    () => duplicatePortalWidget(list, first.instanceId, {...def, allowMultiple: false}),
    /仅允许配置一次/,
  );

  const removed = removePortalWidget(dup.widgets, dup.duplicatedId);
  assert.equal(removed.length, 2);
  assert.deepEqual(removed.map(w => w.layout.order), [0, 1]);

  const full = Array.from({length: MAX_PORTAL_WIDGETS}, (_, idx) => makeWidget({instanceId: `w_${idx}`}));
  assert.throws(() => insertPortalWidget(full, first), /最多配置/);

  const reindexed = reindexWidgets([makeWidget({layout: {span: 1, order: 99}})]);
  assert.equal(reindexed[0].layout.span, 4);
  assert.equal(reindexed[0].layout.order, 0);
});

test('diagnosePortalDocument reports blocking errors and warnings across widget types', () => {
  const diagnostics = diagnosePortalDocument([
    makeWidget({instanceId: 'w_dash', widgetType: 'analytics.dashboard', config: {}}),
    makeWidget({instanceId: 'w_slice', widgetType: 'analytics.widget-slice', config: {}}),
    makeWidget({instanceId: 'w_list', widgetType: 'app.form-list', config: {applicationId: 'app-1'}}),
    makeWidget({instanceId: 'w_kpi_no_app', widgetType: 'app.metric-card', config: {}}),
    makeWidget({instanceId: 'w_kpi_sum', widgetType: 'app.metric-card', config: {applicationId: 'a', pageId: 'p', aggregation: 'SUM'}}),
    makeWidget({instanceId: 'w_kpi_count', widgetType: 'app.metric-card', config: {applicationId: 'a', pageId: 'p', aggregation: 'COUNT'}}),
    makeWidget({instanceId: 'w_tabs', widgetType: 'layout.tabs', config: {tabs: []}}),
    makeWidget({instanceId: 'w_embed_http', widgetType: 'extension.trusted-embed', config: {url: 'http://x.test', allowedHosts: ['x.test']}}),
    makeWidget({instanceId: 'w_embed_hosts', widgetType: 'extension.trusted-embed', config: {url: 'https://x.test', allowedHosts: []}}),
    makeWidget({instanceId: 'w_quick', widgetType: 'app.form-quick-create', config: {items: []}}),
    makeWidget({instanceId: 'w_banner', widgetType: 'content.banner-carousel', config: {slides: []}}),
  ]);
  const errors = diagnostics.filter(d => d.severity === 'error').map(d => d.widgetId);
  const warnings = diagnostics.filter(d => d.severity === 'warning').map(d => d.widgetId);
  assert.deepEqual(errors, [
    'w_dash',
    'w_slice',
    'w_list',
    'w_kpi_no_app',
    'w_kpi_sum',
    'w_tabs',
    'w_embed_http',
    'w_embed_hosts',
  ]);
  assert.deepEqual(warnings, ['w_quick', 'w_banner']);
});

test('filterPreviewWidgets enforces client support, mobile visibility, role normalization, and department visibility', () => {
  const catalogMap = new Map([
    ['web.only', {widgetType: 'web.only', supportedClients: ['WEB']}],
    ['both.ok', {widgetType: 'both.ok', supportedClients: ['WEB', 'MOBILE']}],
  ]);
  const widgets = [
    makeWidget({instanceId: 'w_web', widgetType: 'web.only'}),
    makeWidget({instanceId: 'w_hidden_mobile', widgetType: 'both.ok', mobile: {visible: false, order: 1, mode: 'FULL'}}),
    makeWidget({
      instanceId: 'w_role',
      widgetType: 'both.ok',
      visibility: {roleAuthorities: ['ROLE_FINANCE'], departmentIds: [], includeSubDepartments: true},
    }),
    makeWidget({
      instanceId: 'w_dept',
      widgetType: 'both.ok',
      visibility: {roleAuthorities: [], departmentIds: ['dept-a'], includeSubDepartments: true},
    }),
  ];

  const mobileFinance = filterPreviewWidgets(widgets, catalogMap, 'MOBILE', ['finance'], 'dept-b');
  assert.deepEqual(mobileFinance.map(w => w.instanceId), ['w_role']);

  const webDeptA = filterPreviewWidgets(widgets, catalogMap, 'WEB', ['ROLE_HR'], 'dept-a');
  assert.deepEqual(webDeptA.map(w => w.instanceId), ['w_web', 'w_hidden_mobile', 'w_dept']);
});

test('parsePortalErrorEnvelope extracts bounded messageKey and fallback message across envelope shapes', () => {
  assert.deepEqual(
    parsePortalErrorEnvelope({body: {messageKey: 'portal.error.codeConflict', message: 'Duplicate code'}}),
    {messageKey: 'portal.error.codeConflict', message: 'Duplicate code'},
  );
  assert.deepEqual(
    parsePortalErrorEnvelope({data: {messageKey: ' portal.error.versionConflict ', message: ' Stale version '}}),
    {messageKey: 'portal.error.versionConflict', message: 'Stale version'},
  );
  assert.deepEqual(
    parsePortalErrorEnvelope({messageKey: 'portal.error.forbidden', message: 'Denied'}),
    {messageKey: 'portal.error.forbidden', message: 'Denied'},
  );
  assert.deepEqual(
    parsePortalErrorEnvelope(new Error('Network down')),
    {message: 'Network down'},
  );
  assert.deepEqual(parsePortalErrorEnvelope({body: {messageKey: '   ', message: ''}}), {});
  assert.deepEqual(parsePortalErrorEnvelope(null), {});
  assert.deepEqual(parsePortalErrorEnvelope('raw string'), {});
});
