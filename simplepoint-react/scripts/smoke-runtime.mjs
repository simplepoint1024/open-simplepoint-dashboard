import assert from 'node:assert/strict';

export async function smokeRuntime({clickMenu, clickReady, clickText, fill, poll, evaluate, fixture}) {
  fixture.enable();
  const runtimeMenus = {
    pools: 'Runtime 查询测试',
    workloads: 'Runtime 工作负载测试',
    nodes: 'Runtime 节点测试',
    secrets: 'Runtime 密钥测试',
  };
  const dropdown = '.ant-dropdown:not(.ant-dropdown-hidden) .ant-table-filter-dropdown';
  const drawer = '.sp-query-drawer';
  for (const kind of ['Pool', 'Workload', 'Node', 'Secret']) {
    const spec = fixture.datasets.find(item => item.kind === kind);
    const panel = `.nb-tab-panel-active .runtime-list-${spec.plural}`;
    await clickMenu(runtimeMenus[spec.plural]);
    await poll(() => evaluate(`!!document.querySelector('${panel}')`), `${kind} runtime page ready`)
      .catch(async error => {console.log(await evaluate(`({hash:location.hash,text:document.querySelector('.nb-tab-panel-active')?.textContent})`)); throw error;});
    const row = index => `${panel} tr[data-row-key="${kind}-${String(index).padStart(3, '0')}"]`;
    await poll(() => evaluate(`!!document.querySelector('${row(0)}')`), `${kind} real-schema initial page`);
    assert.equal(await evaluate(`document.querySelectorAll('${panel} .ant-card').length`), 0, 'runtime lists reuse the platform layout without a second title card');
    assert.equal(await evaluate(`document.querySelectorAll('${panel} .sp-data-table').length`), 1);
    await clickReady(`${panel} .ant-pagination-item-11`);
    await poll(() => evaluate(`!!document.querySelector('${row(519)}')`), `${kind} rows beyond previous 500 truncation`);
    const headerAction = selector => evaluate(`(() => {
      const title=window.spI18n.t(${JSON.stringify(spec.title)});
      const th=[...document.querySelectorAll('${panel} th')].find(e=>e.textContent.includes(title));
      if(!th?.querySelector('${selector}')) throw Error('Missing runtime header control '+title);
      th.querySelector('${selector}').click();
    })()`);
    await headerAction('.ant-table-column-sorters');
    await poll(() => fixture.requests.some(request => request.kind === kind && request.params.getAll('sort').some(order => order.startsWith(spec.field + ',')) && request.params.get('page') === '0'), `${kind} sorting resets the page`);
    await headerAction('.ant-table-filter-trigger');
    await poll(() => evaluate(`!!document.querySelector('${dropdown} input.ant-input')`), `${kind} header filter`);
    await fill(`${dropdown} input.ant-input`, 'Item519');
    await clickText(`${dropdown} button`, '应用');
    await poll(() => evaluate(`!!document.querySelector('${row(519)}') && document.querySelectorAll('${panel} tr[data-row-key]').length===1`), `${kind} server-wide header filter`);
    await clickReady(`${panel} button[aria-label="筛选与视图"]`);
    await clickText(`${drawer} button`, '添加条件');
    await fill(`${drawer} input.ant-input:not([placeholder*="视图名称"])`, 'definitely-no-match');
    await clickText(`${drawer} .ant-drawer-footer button`, '应用');
    await poll(() => evaluate(`document.querySelectorAll('${panel} tr[data-row-key]').length===0 && !document.querySelector('${panel} .ant-spin-spinning')`), `${kind} advanced and header intersection`);
    assert.ok(fixture.requests.some(request => request.kind === kind && request.params.has(spec.field) && request.params.has('$query')));
    await clickReady(`${panel} button[aria-label="筛选与视图"]`);
    await clickText(`${drawer} .ant-drawer-footer button`, '清空高级条件');
    await clickText(`${drawer} .ant-drawer-footer button`, '应用');
    await poll(() => evaluate(`!!document.querySelector('${row(519)}')`), `${kind} header survives advanced reset`);
    await clickReady(`${panel} button[aria-label="筛选与视图"]`);
    await fill(`${drawer} input[placeholder*="视图名称"]`, `${kind} 运行视图`);
    await clickText(`${drawer} button`, '保存当前视图');
    await poll(() => evaluate(`[...document.querySelectorAll('${drawer} button')].some(e=>e.textContent==='${kind} 运行视图')`), `${kind} view saved`);
    await clickReady(`${drawer} .ant-drawer-close`);
    await clickReady(`${panel} button[aria-label="清除全部筛选"]`);
    await poll(() => evaluate(`document.querySelectorAll('${panel} tr[data-row-key]').length===50`), `${kind} clear filters`);
    await clickReady(`${panel} button[aria-label="筛选与视图"]`);
    await clickText(`${drawer} button`, `${kind} 运行视图`);
    await poll(() => evaluate(`!!document.querySelector('${row(519)}') && document.querySelectorAll('${panel} tr[data-row-key]').length===1`), `${kind} restore executes saved query`);
    fixture.failNext(spec.base);
    await clickReady(`${panel} button[aria-label="刷新"]`);
    await poll(() => evaluate(`!!document.querySelector('${panel} .ant-alert-error')`), `${kind} failure visible`);
    await clickText(`${panel} .ant-alert-error button`, '重置筛选与排序');
    await poll(() => evaluate(`!document.querySelector('${panel} .ant-alert-error') && document.querySelectorAll('${panel} tr[data-row-key]').length===50`), `${kind} failure recovery`);
  }
  assert.ok(fixture.requests.every(request => Number(request.params.get('size')) <= 100));
  for (const [plural, button] of [['pools', '新建 Pool'], ['workloads', '提交测试 Workload']]) {
    await clickMenu(runtimeMenus[plural]);
    await clickText(`.nb-tab-panel-active .runtime-list-${plural} .sp-data-table-toolbar-extra button`, button);
    const modal = (plural === 'pools' ? '.mcp-pool-editor' : '.runtime-workload-submit') + '.ant-drawer-open';
    await poll(() => evaluate(`!!document.querySelector('${modal} input#root_serverId')`), 'remote runtime server selector');
    await evaluate(`document.querySelector('${modal} input#root_serverId').closest('.ant-select').dispatchEvent(new MouseEvent('mousedown',{bubbles:true}))`);
    await fill(`${modal} input#root_serverId`, 'Server519');
    await poll(() => evaluate(`!!document.querySelector('.ant-select-dropdown:not(.ant-select-dropdown-hidden) .ant-select-item-option[title="Server519"]')`), 'server candidate beyond 500');
    await clickReady('.ant-select-dropdown:not(.ant-select-dropdown-hidden) .ant-select-item-option[title="Server519"]');
    await evaluate(`document.querySelector('${modal} input#root_secretIds').closest('.ant-select').dispatchEvent(new MouseEvent('mousedown',{bubbles:true}))`);
    await fill(`${modal} input#root_secretIds`, 'Item519');
    await poll(() => evaluate(`!!document.querySelector('.ant-select-dropdown:not(.ant-select-dropdown-hidden) .ant-select-item-option[title="Item519"]')`), 'secret candidate beyond 500');
    await clickReady('.ant-select-dropdown:not(.ant-select-dropdown-hidden) .ant-select-item-option[title="Item519"]');
    await fill(`${modal} input#root_secretIds`, 'Item518');
    await poll(() => evaluate(`!!document.querySelector('.ant-select-dropdown:not(.ant-select-dropdown-hidden) .ant-select-item-option[title="Item518"]')`), 'second off-page secret candidate');
    await clickReady('.ant-select-dropdown:not(.ant-select-dropdown-hidden) .ant-select-item-option[title="Item518"]');
    await evaluate(`document.querySelector('${modal} input#root_secretIds').blur()`);
    assert.equal(await evaluate(`document.querySelectorAll('${modal} .ant-select-multiple .ant-select-selection-item').length`), 2, 'multi selection preserves values from distinct remote searches');
    await clickText(`${modal} .ant-drawer-footer button`, '取消');
    await poll(() => evaluate(`!document.querySelector('${modal} input#root_serverId')`), 'runtime draft cancelled without writes');
  }
  const pool = fixture.datasets.find(item => item.kind === 'Pool').rows[0];
  const originalDigest = pool.imageDigest;
  delete pool.imageDigest;
  await clickMenu(runtimeMenus.pools);
  await clickReady('.nb-tab-panel-active .runtime-list-pools button[aria-label="刷新"]');
  await poll(() => evaluate(`[...document.querySelectorAll('.nb-tab-panel-active .runtime-list-pools tr[data-row-key="Pool-000"] button')].find(button=>button.textContent==='编辑')?.disabled===true`), 'hidden desired state blocks overwrite without crashing the table');
  pool.imageDigest = originalDigest;
  pool.secretIds = ['Secret-519', 'Secret-518'];
  await clickReady('.nb-tab-panel-active .runtime-list-pools button[aria-label="刷新"]');
  await poll(() => evaluate(`[...document.querySelectorAll('.nb-tab-panel-active .runtime-list-pools tr[data-row-key="Pool-000"] button')].find(button=>button.textContent==='编辑')?.disabled===false`), 'readable pool can be edited');
  fixture.failNext('/ai/workbench/runtime/secrets');
  await clickText('.nb-tab-panel-active .runtime-list-pools tr[data-row-key="Pool-000"] button', '编辑');
  const editor = '.mcp-pool-editor.ant-drawer-open';
  await poll(() => evaluate(`!!document.querySelector('${editor} .entity-select-lookup-error')`), 'multiple selected-value lookup failure is visible');
  assert.equal(await evaluate(`document.querySelectorAll('${editor} .ant-select-multiple .ant-select-selection-item').length`), 2, 'lookup failure must not clear existing secret references');
  await clickText(`${editor} .entity-select-lookup-error button`, '重试');
  await poll(() => evaluate(`document.querySelector('${editor} .ant-select-multiple')?.textContent.includes('Item519') && document.querySelector('${editor} .ant-select-multiple')?.textContent.includes('Item518')`), 'batched exact selected-value retry resolves every reference');
  await clickText(`${editor} .ant-drawer-footer button`, '取消');
  await poll(() => evaluate(`!document.querySelector('${editor} input#root_serverId')`), 'cancelled editing preserves server data');
  await clickReady('.nb-tabs-bar .ant-tabs-tab-active .ant-tabs-tab-remove');
  console.log('PASS: all four Runtime lists use actual schemas, database-bounded pages beyond 500, sort, intersected queries, views, failures, remote multi-selection and protected partial rows');
}
