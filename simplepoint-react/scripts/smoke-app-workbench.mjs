import assert from 'node:assert/strict';

export async function smokeAppWorkbench({clickMenu, clickReady, clickText, fill, poll, evaluate, fixture, workspace}) {
  workspace.enable(); fixture.enable(workspace.tenantId);
  await evaluate(`localStorage.setItem('sp.tenantId',${JSON.stringify(workspace.tenantId)});window.dispatchEvent(new CustomEvent('sp-set-tenant',{detail:${JSON.stringify(workspace.tenantId)}}));`);
  const root = '.nb-tab-panel-active .app-workbench';
  const create = '.app-application-create:not([style*="display: none"]) .ant-modal';
  const detail = '.app-application-details.ant-drawer-open';
  const menu = detail + ' .app-application-menu-tree';
  const forms = detail + ' .app-forms-table';
  const dropdown = '.ant-dropdown:not(.ant-dropdown-hidden) .ant-dropdown-menu-item';
  const add = '.app-page-create:not([style*="display: none"]) .ant-modal';
  const discard = '.app-discard-draft:not([style*="display: none"]) .ant-modal';
  const exportModal = '.app-bundle-export:not([style*="display: none"]) .ant-modal';
  const importModal = '.app-bundle-import:not([style*="display: none"]) .ant-modal';
  const context = async mode => {
    fixture.mode(mode); await evaluate(`localStorage.setItem(${JSON.stringify('sp.contextId:' + workspace.tenantId)},${JSON.stringify('app-' + mode)});window.dispatchEvent(new CustomEvent('sp-set-context-id',{detail:{tenantId:${JSON.stringify(workspace.tenantId)},contextId:${JSON.stringify('app-' + mode)}}}));`);
  };
  await clickMenu('应用工作台测试');
  try {
    await poll(() => evaluate(`!!document.querySelector('${root} [data-row-key="app-0"]')`), 'real tenant-owned application page');
  } catch (error) {
    console.error('App initial page diagnostics', await evaluate(`({text:document.querySelector('.nb-tab-panel-active')?.textContent,rows:[...document.querySelectorAll('[data-row-key]')].map(row=>row.getAttribute('data-row-key')),appRoots:document.querySelectorAll('.app-workbench').length})`));
    throw error;
  }
  assert.equal(await evaluate(`!!document.querySelector('${root} .ant-card')`), false);
  await clickReady(root + ' .ant-pagination-item-11'); await poll(() => evaluate(`!!document.querySelector('${root} [data-row-key="app-520"]')`), 'application beyond first 500');
  const filter = '.ant-dropdown:not(.ant-dropdown-hidden) .ant-table-filter-dropdown';
  const header = async () => {
    await evaluate(`[...document.querySelectorAll('${root} th')].find(e=>e.textContent.includes('名称')).querySelector('.ant-table-filter-trigger').click()`);
    await poll(() => evaluate(`!!document.querySelector('${filter} input.ant-input')`), 'application header query');
  };
  await header(); await fill(filter + ' input.ant-input', 'Application520'); await clickText(filter + ' button', '应用');
  await poll(() => evaluate(`document.querySelectorAll('${root} [data-row-key]').length===1 && !!document.querySelector('${root} [data-row-key="app-520"]')`), 'server keyword search resets page');
  await header(); await clickText(filter + ' button', '重置');
  await poll(() => evaluate(`!!document.querySelector('${root} [data-row-key="app-0"]')`), 'application search cleared');
  await clickText(root + ' .sp-data-table-toolbar-extra button', '新建应用');
  await poll(() => evaluate(`!!document.querySelector('${create} #root_nameLocalization')`), 'actual new application SForm');
  await fill(create + ' #root_nameLocalization', '   '); await clickReady(create + ' .ant-modal-footer .ant-btn-primary');
  await new Promise(resolve => setTimeout(resolve, 500));
  assert.equal(fixture.writes.length, 0, 'blank localized names cannot be sent to the server');
  assert(await evaluate(`!!document.querySelector('${create}')`), 'validation keeps the create form open');
  await fill(create + ' #root_nameLocalization', 'Actual Application'); await fill(create + ' #root_mainPageNameLocalization', 'Actual Main');
  await clickReady(create + ' .ant-modal-close'); await poll(() => evaluate(`!!document.querySelector('${discard}')`), 'owned app draft discard');
  await clickText(discard + ' button', '继续编辑'); await poll(() => evaluate(`!document.querySelector('${discard}')`), 'draft kept');
  await evaluate(`location.hash='#/profile'`);
  await poll(() => evaluate(`location.hash.startsWith('#/profile') && !document.querySelector('${create}')?.getClientRects().length`), 'inactive app editor hidden');
  await clickMenu('应用工作台测试'); await poll(() => evaluate(`document.querySelector('${create} #root_nameLocalization')?.value==='Actual Application'`), 'application draft retained');
  fixture.failWrite('/app/applications');
  await evaluate(`(() => {const b=document.querySelector('${create} .ant-modal-footer .ant-btn-primary');b.click();b.click();})()`);
  await poll(() => evaluate(`document.querySelector('${create} .ant-alert-error')?.textContent.includes('应用保存失败')`), 'inline app failure');
  assert.equal(fixture.writes.length, 1); assert.equal(await evaluate(`document.querySelector('${create} #root_mainPageNameLocalization').value`), 'Actual Main');
  await clickReady(create + ' .ant-modal-footer .ant-btn-primary');
  await poll(() => evaluate(`document.querySelector('${detail}')?.textContent.includes('Actual Main') && !document.querySelector('${create}')`), 'actual created metadata and main page');
  assert.equal(fixture.applications[0].name, 'Actual Application');
  await clickReady(detail + ' .ant-drawer-close'); await poll(() => evaluate(`!document.querySelector('${detail}')`), 'new application details closed');
  await clickText(root + ' [data-row-key="app-0"] button', '查看');
  await poll(() => evaluate(`document.querySelector('${detail}')?.textContent.includes('Main0')`), 'selected actual app detail');
  const before = await evaluate(`document.querySelector('${detail} .ant-drawer-content-wrapper').getBoundingClientRect().width`);
  await evaluate(`document.querySelector('${detail} [role="separator"]').dispatchEvent(new KeyboardEvent('keydown',{key:'ArrowRight',bubbles:true}))`);
  await poll(() => evaluate(`document.querySelector('${detail} .ant-drawer-content-wrapper').getBoundingClientRect().width < ${before}`), 'application drawer resizes with keyboard');
  await poll(() => evaluate(`document.querySelector('${menu}')?.textContent.includes('Archive')`), 'application menu tree loaded');
  await evaluate(`[...document.querySelectorAll('${menu} .app-menu-tree-node')].find(node=>node.textContent.includes('Archive')).querySelector('button').click()`);
  await clickText(dropdown, '上移');
  await clickText(detail + ' button', '保存');
  await poll(() => fixture.navigationWrites.length === 1, 'tree order saves through existing navigation API');
  const changed = fixture.navigationWrites[0];
  assert.equal(changed.directories.find(row=>row.id==='archive').sort, 1);
  assert.equal(changed.pages.find(row=>row.id==='app-0-page-0').sort, 2);
  await poll(() => evaluate(`![...document.querySelectorAll('${detail} button')].some(button=>button.textContent==='保存')`), 'committed tree reseals its draft');
  await evaluate(`(() => {
    const node=name=>[...document.querySelectorAll('${menu} .app-menu-tree-label')].find(label=>label.textContent===name).closest('[role=treeitem]');
    const dataTransfer=new DataTransfer();
    globalThis.appMenuDrag=(type,name,indent)=>{
      const target=node(name), rect=target.getBoundingClientRect();
      target.dispatchEvent(new DragEvent(type,{dataTransfer,bubbles:true,cancelable:true,clientX:rect.left+indent,clientY:rect.bottom-3}));
    };
    globalThis.appMenuDrag('dragstart','Page3',25);
  })()`);
  await poll(() => evaluate(`!!document.querySelector('${menu} .dragging')`), 'menu page begins dragging');
  await evaluate(`globalThis.appMenuDrag('dragenter','Archive',120)`);
  await evaluate(`globalThis.appMenuDrag('dragover','Archive',120)`);
  await evaluate(`globalThis.appMenuDrag('drop','Archive',120); delete globalThis.appMenuDrag`);
  await clickText(detail + ' button', '保存');
  await poll(() => fixture.navigationWrites.length === 2, 'drop schedules a menu move');
  assert.equal(fixture.navigationWrites[1].pages.find(row=>row.id==='app-0-page-3').directoryId, 'archive');
  await clickText(detail + ' button', '添加页面');
  await poll(() => evaluate(`!!document.querySelector('${add} input')`), 'actual attached page form');
  assert.equal(await evaluate(`!!document.querySelector('${detail} .ant-drawer-close')`), false, 'cannot close parent behind child draft');
  await fill(add + ' #root_nameLocalization', 'Captured Page'); fixture.failWrite('/app/applications/app-0/pages');
  await evaluate(`location.hash='#/profile'`);
  await poll(() => evaluate(`location.hash.startsWith('#/profile') && !document.querySelector('${add}')?.getClientRects().length`), 'child editor hidden in inactive owner');
  await clickMenu('应用工作台测试'); await poll(() => evaluate(`document.querySelector('${add} #root_nameLocalization')?.value==='Captured Page'`), 'child draft retained');
  await evaluate(`(() => {const b=document.querySelector('${add} .ant-modal-footer .ant-btn-primary');b.click();b.click();})()`);
  await poll(() => evaluate(`document.querySelector('${add} .ant-alert-error')?.textContent.includes('应用保存失败')`), 'attached page failure retains captured target');
  assert.equal(fixture.writes.length, 3); await clickReady(add + ' .ant-modal-footer .ant-btn-primary');
  await poll(() => evaluate(`!document.querySelector('${add}')`), 'attached page retry');
  assert.equal(fixture.writes.at(-1).path, '/app/applications/app-0/pages'); assert.equal(fixture.pages.get('app-0').at(-1).name, 'Captured Page');
  await poll(() => evaluate(`document.querySelectorAll('${forms} .ant-table-tbody [data-row-key]').length===2`), 'form catalog stays inside application drawer');
  const formsLayout = await evaluate(`(() => {
    const body = document.querySelector('${detail} .ant-drawer-body');
    const pager = document.querySelector('${forms} .ant-pagination');
    const fixedCells = [...document.querySelectorAll('${forms} .ant-table-tbody td.ant-table-cell-fix-end')];
    return {
      bottomGap: body && pager ? Math.round(body.getBoundingClientRect().bottom - pager.getBoundingClientRect().bottom) : -1,
      fixedBackgrounds: fixedCells.map(cell => getComputedStyle(cell).backgroundColor),
    };
  })()`);
  assert.ok(formsLayout.bottomGap >= 0 && formsLayout.bottomGap <= 48, `drawer bottom gap should stay tight, got ${formsLayout.bottomGap}px`);
  assert.ok(formsLayout.fixedBackgrounds.length === 2 && formsLayout.fixedBackgrounds.every(bg => bg !== 'rgba(0, 0, 0, 0)' && bg !== 'transparent'),
    `fixed row action cells must stay opaque, got ${JSON.stringify(formsLayout.fixedBackgrounds)}`);
  await clickReady(forms + ' [data-row-key="form-0"] .ant-checkbox-input');
  await clickReady(forms + ' [data-row-key="form-1"] .ant-checkbox-input');
  await clickText(forms + ' .sp-table-toolbar button', '下线');
  await poll(() => evaluate(`document.querySelector('.app-offline-plan')?.textContent.includes('3 个在线页面')`), 'batch plan lists every published page');
  await clickText('.ant-modal-footer button', '确认下线并收回授权');
  await poll(() => fixture.offlineWrites.length === 1, 'one command submitted for the selected forms');
  await poll(() => evaluate(`[...document.querySelectorAll('${forms} .app-form-name')].every(item=>item.textContent.includes('已下线'))`), 'both form rows show completed offline state');
  await clickReady(detail + ' .ant-drawer-close');
  await clickText(root + ' [data-row-key="app-0"] button', '导出');
  await poll(() => evaluate(`!!document.querySelector('${exportModal}')`), 'export application bundle modal');
  await clickReady(exportModal + ' .ant-modal-footer .ant-btn-primary');
  await poll(() => fixture.bundleExports.length === 1, 'bundle export request sent');
  await poll(() => evaluate(`!document.querySelector('${exportModal}')`), 'export modal closed after download');
  await clickText(root + ' [data-row-key="app-1"] button', '导出');
  await poll(() => evaluate(`!!document.querySelector('${exportModal}')`), 'export draft application bundle modal');
  await clickReady(exportModal + ' .ant-modal-footer .ant-btn-primary');
  await poll(() => fixture.bundleExports.length === 2, 'draft bundle export without rebindItems succeeded');
  await poll(() => evaluate(`!document.querySelector('${exportModal}')`), 'draft export modal closed cleanly');
  await clickText(root + ' .sp-data-table-toolbar-extra button', '导入应用');
  await poll(() => evaluate(`!!document.querySelector('${importModal} input.app-bundle-file-input')`), 'import application bundle modal');
  const sampleBundle = JSON.stringify({
    formatVersion: 'simplepoint.app.bundle/v1',
    source: 'DRAFT',
    exportedAt: '2026-12-10T00:00:00Z',
    checksum: 'c'.repeat(64),
    application: {name: 'Portable Source App', nameLocalization: {defaultValue: 'Portable Source App', defaultLocale: 'en-US', translations: {}}, navigationGroup: true},
    pages: [{pageKey: 'main', name: 'Main Home', kind: 'MAIN', sortOrder: 0, formCode: 'form_0'}],
    navigation: {directories: [{key: 'orders', sort: 0}], pages: [{pageKey: 'main', sort: 1}]},
    forms: [{code: 'form_0', name: 'Portable Form', document: {contractVersion: '1.0'}}],
    rebindItems: [{kind: 'FORM_RELATION', scope: 'EXTERNAL_APPLICATION', formCode: 'form_0', itemId: 'rel_ext', fieldId: 'ext_id', summary: 'MANY_TO_ONE'}],
  });
  await evaluate(`(() => {
    const input = document.querySelector('${importModal} input.app-bundle-file-input');
    const transfer = new DataTransfer();
    transfer.items.add(new File([${JSON.stringify(sampleBundle)}], 'portable-app-draft.bundle.json', {type: 'application/json'}));
    input.files = transfer.files;
    input.dispatchEvent(new Event('change', {bubbles: true}));
  })()`);
  await poll(() => fixture.bundlePreviews.length === 1, 'bundle dry-run preview request');
  await poll(() => evaluate(`document.querySelector('${importModal}')?.textContent.includes('SHA-256 校验通过') && document.querySelector('${importModal}')?.textContent.includes('表单关联')`), 'bundle preview displays checksum and rebind table');
  await fill(importModal + ' #root_nameLocalization', 'Imported Bundle App');
  await clickReady(importModal + ' .ant-modal-footer .ant-btn-primary');
  await poll(() => fixture.bundleImports.length === 1, 'bundle import request committed');
  await poll(() => evaluate(`document.querySelector('${detail}')?.textContent.includes('Imported Bundle App') && !document.querySelector('${importModal}')`), 'imported draft application opens in details drawer');
  await clickReady(detail + ' .ant-drawer-close');
  await context('page'); await clickMenu('应用工作台测试'); await poll(() => evaluate(`!!document.querySelector('${root} [data-row-key="app-0"]')`), 'independent add-page permission');
  assert.equal(await evaluate(`[...document.querySelectorAll('${root} .sp-data-table-toolbar-extra button')].some(b=>b.textContent.includes('新建应用') || b.textContent.includes('导入应用'))`), false);
  await clickText(root + ' [data-row-key="app-0"] button', '查看');
  await poll(() => evaluate(`[...document.querySelectorAll('${detail} button')].some(b=>b.textContent.includes('添加页面'))`), 'add-page does not require application-create');
  await clickReady(detail + ' .ant-drawer-close'); await context('readonly'); await clickMenu('应用工作台测试');
  await poll(() => evaluate(`!!document.querySelector('${root} [data-row-key="app-0"]')`), 'view-only application list');
  await clickText(root + ' [data-row-key="app-0"] button', '查看');
  await poll(() => evaluate(`document.querySelector('${menu}')?.textContent.includes('Archive')`), 'view-only menu tree remains readable');
  assert.equal(await evaluate(`[...document.querySelectorAll('${detail} button')].some(b=>b.textContent.includes('添加页面'))`), false);
  await clickReady(detail + ' .ant-drawer-close'); const count = fixture.writes.length;
  await context('denied'); await poll(() => evaluate(`document.querySelector('${root} .ant-alert-error')?.textContent.includes('操作权限加载失败')`), 'permissions error does not invent write controls');
  assert.equal(await evaluate(`[...document.querySelectorAll('${root} .sp-data-table-toolbar-extra button')].some(b=>b.textContent.includes('新建应用'))`), false); assert.equal(fixture.writes.length, count);
  console.log('PASS: Application drawer resize and ownership, menu order and drag, embedded forms, batch offline and independent permissions');
}

export async function smokeAppExecution({clickMenu, clickReady, clickText, fill, poll, evaluate, fixture, workspace}) {
  workspace.enable();
  fixture.enable(workspace.tenantId);
  await evaluate(`localStorage.setItem('sp.tenantId',${JSON.stringify(workspace.tenantId)});window.dispatchEvent(new CustomEvent('sp-set-tenant',{detail:${JSON.stringify(workspace.tenantId)}}));`);
  const workbench = '.nb-tab-panel-active .app-workbench';
  const catalog = '.app-application-details.ant-drawer-open';
  const row = catalog + ' .app-forms-table [data-row-key="form-1"] button';
  const rules = '.app-execution-rule-drawer.ant-drawer-open';
  const subscriptions = '.app-event-subscription-drawer.ant-drawer-open';
  const options = '.ant-select-dropdown:not(.ant-select-dropdown-hidden) .ant-select-item-option';
  await clickMenu('应用工作台测试');
  await clickText(workbench + ' [data-row-key="app-0"] button', '查看');
  await clickText(row, '审批执行规则');
  const openSelect = async selector => {
    const target = JSON.stringify(selector);
    await poll(() => evaluate(`!!document.querySelector(${target})?.getClientRects().length`), 'select ' + selector);
    await evaluate(`document.querySelector(${target}).dispatchEvent(new MouseEvent('mousedown',{bubbles:true}))`);
  };
  await openSelect(rules + ' .ant-select:has(input[aria-label*="流程"])');
  await clickText(options, '审批流程 · v1');
  await poll(() => evaluate(`!!document.querySelector('${rules} #root_clientId')`), 'execution rule loaded with its saved inputs');
  await clickText(rules + ' .app-execution-editor button', '保存草稿');
  await poll(() => fixture.executionWrites.includes('save'), 'save rule through the editor');
  await openSelect(rules + ' .app-execution-editor > .ant-select');
  await clickText(options, '验收申请');
  await clickText(rules + ' .app-execution-editor button', '试运行');
  await poll(() => evaluate(`document.querySelector('${rules} pre')?.textContent.includes('accepted-sample')`), 'previewed authorized inputs');
  await clickText(rules + ' .app-execution-editor button', '发布已保存版本');
  await poll(() => evaluate(`document.querySelector('${rules}')?.textContent.includes('已发布版本 1')`), 'immutable version read back');
  await openSelect(rules + ' .ant-select:has(#root_mode)');
  await clickText(options, '执行计划');
  await clickText(rules + ' button', '添加执行步骤');
  const step = '.ant-drawer-open .ant-drawer-body:has(#root_label)';
  await fill(step + ' #root_label', '回写确认日期');
  await clickText(step + ' button', '添加字段映射');
  assert.ok(await evaluate(`[...document.querySelectorAll('${step} button')].some(button =>
    button.disabled && button.textContent.replaceAll(' ', '') === '确认步骤')`), 'an unfinished mapping locks step confirmation');
  await openSelect(step + ' .ant-select:has(#root_target)');
  await clickText(options, '生效日');
  await openSelect(step + ' .ant-select:has(#root_source)');
  await clickText(options, '审批决定时间');
  await clickText(step + ' button', '确认映射');
  await poll(() => evaluate(`[...document.querySelectorAll('${step} button')].some(button =>
    !button.disabled && button.textContent.replaceAll(' ', '') === '确认步骤')`), 'confirmed mapping unlocks the step');
  await clickText(step + ' button', '确认步骤');
  await poll(() => evaluate(`document.querySelector('${rules} [data-row-key]')?.textContent.includes('回写确认日期')`), 'confirmed step appears in the plan');
  await clickText(rules + ' .app-execution-editor button', '试运行');
  await poll(() => fixture.executionWrites.includes('preview-plan'), 'preview carries the confirmed graph and mapping');
  await clickReady(rules + ' .ant-drawer-close');
  await clickText(row, '外部服务订阅');
  await openSelect(subscriptions + ' .ant-select:has(#root_clientId)');
  await clickText(options, 'ext-service');
  await clickText(subscriptions + ' .app-execution-editor button', '撤销授权');
  await poll(() => evaluate(`document.querySelector('${subscriptions}')?.textContent.includes('授权已撤销')`), 'external grant revoked');
  await clickReady(subscriptions + ' #root_history');
  await clickText(subscriptions + ' [data-row-key] button', '撤销授权');
  await poll(() => evaluate(`!document.querySelector('${subscriptions}')?.textContent.includes('old-service')`),
    'revoked historical grant disappears from the paginated list');
  assert.deepEqual(fixture.executionWrites, ['save', 'preview', 'publish', 'preview-plan', 'revoke', 'historical-revoke']);
}
