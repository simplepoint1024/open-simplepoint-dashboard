import assert from 'node:assert/strict';
import {mkdtemp, readFile, rm, writeFile} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {spawn} from 'node:child_process';
import {setTimeout as delay} from 'node:timers/promises';
import {createRsbuild} from '@rsbuild/core';
import {pluginReact} from '@rsbuild/plugin-react';

const root = fileURLToPath(new URL('..', import.meta.url));
const temporary = await mkdtemp(path.join(tmpdir(), 'simplepoint-relation-authoring-'));
let server, browser, socket;
const errors = [];
let diagnostic = async () => ({errors});
const poll = async (read, description) => {
  const until = Date.now() + 30000;
  while (Date.now() < until) {const result = await read(); if (result) return result; await delay(30);}
  console.error(JSON.stringify(await diagnostic()));
  throw Error(`Timed out: ${description}`);
};
try {
  const rsbuild = await createRsbuild({cwd: root, rsbuildConfig: {plugins: [pluginReact()],
    source: {entry: {index: path.join(root, 'scripts/relation-authoring-harness.tsx')}},
    output: {distPath: {root: path.join(temporary, 'dist')}},
    dev: {hmr: false, liveReload: false}, server: {host: '127.0.0.1', port: 0, open: false}}});
  server = await rsbuild.startDevServer();
  browser = spawn(process.env.CHROME_BIN ?? '/usr/bin/google-chrome-stable', [
    '--headless=new', '--no-sandbox', '--disable-gpu', '--disable-extensions', '--disable-background-networking',
    '--no-first-run', `--user-data-dir=${temporary}/profile`, '--remote-debugging-port=0', 'about:blank',
  ], {stdio: 'ignore'});
  const port = await poll(async () => {
    try {return (await readFile(`${temporary}/profile/DevToolsActivePort`, 'utf8')).split('\n')[0];} catch {return undefined;}
  }, 'browser startup');
  const targets = await (await fetch(`http://127.0.0.1:${port}/json/list`)).json();
  socket = new WebSocket(targets.find(target => target.type === 'page').webSocketDebuggerUrl);
  await new Promise(resolve => socket.addEventListener('open', resolve, {once: true}));
  let sequence = 0;
  const pending = new Map();
  socket.addEventListener('message', ({data}) => {
    const message = JSON.parse(data);
    if (message.id) {
      const waiter = pending.get(message.id); pending.delete(message.id);
      if (message.error) waiter.reject(Error(JSON.stringify(message.error))); else waiter.resolve(message.result);
    } else if (message.method === 'Runtime.exceptionThrown') errors.push(message.params.exceptionDetails);
  });
  const send = (method, params = {}) => new Promise((resolve, reject) => {
    const id = ++sequence; pending.set(id, {resolve, reject}); socket.send(JSON.stringify({id, method, params}));
  });
  const evaluate = async expression => {
    const result = await send('Runtime.evaluate', {expression, returnByValue: true, awaitPromise: true});
    if (result.exceptionDetails) throw Error(JSON.stringify(result.exceptionDetails));
    return result.result.value;
  };
  await send('Runtime.enable');
  await send('Emulation.setDeviceMetricsOverride', {width: 1440, height: 1000, deviceScaleFactor: 1, mobile: false});
  await send('Page.navigate', {url: `http://127.0.0.1:${server.server.httpServer.address().port}/`});

  diagnostic = async () => {
    const result = await evaluate(`({text:document.body.innerText, selects:Array.from(document.querySelectorAll('.sp-form-relation-modal .ant-select')).map(node=>({text:node.innerText, rect:node.getBoundingClientRect().toJSON()})), errors:[]})`);
    if (process.env.RELATION_MAPPING_SCREENSHOT) {
      const screenshot = await send('Page.captureScreenshot', {format:'png'});
      await writeFile(process.env.RELATION_MAPPING_SCREENSHOT, Buffer.from(screenshot.data, 'base64'));
    }
    return {...result, errors};
  };
  const fixture = expression => evaluate(`window.relationAuthoring.${expression}`);
  const visible = selector => evaluate(`Array.from(document.querySelectorAll(${JSON.stringify(selector)})).filter(node => node.getClientRects().length).length`);
  const click = async (selector, text) => {
    await poll(() => evaluate(`Array.from(document.querySelectorAll(${JSON.stringify(selector)}))
      .some(node => node.getClientRects().length && ${text ? `node.textContent.trim().startsWith(${JSON.stringify(text)})` : 'true'})`), `visible ${selector}: ${text ?? ''}`);
    return evaluate(`(() => {
    const node = Array.from(document.querySelectorAll(${JSON.stringify(selector)})).find(node => node.getClientRects().length && ${text ? `node.textContent.trim().startsWith(${JSON.stringify(text)})` : 'true'});
    if (!node) throw Error('Missing visible target: ' + ${JSON.stringify(selector)} + ' ' + ${JSON.stringify(text)});
    node.click();
  })()`);
  };
  const drawerText = () => evaluate(`document.querySelector('.sp-form-relation-modal .ant-drawer-body')?.innerText ?? ''`);
  const panelText = () => evaluate(`document.querySelector('.sp-form-designer-properties')?.innerText ?? ''`);
  const openSelect = async selector => {
    await poll(() => visible(selector), `visible selector ${selector}`);
    await poll(() => evaluate(`Array.from(document.querySelectorAll('.ant-modal, .ant-drawer, .ant-select-dropdown'))
      .every(node => node.getAnimations({subtree:true}).every(animation => animation.playState !== 'running'))`), 'modal transition completed');
    await evaluate(`(() => {
      const element = Array.from(document.querySelectorAll(${JSON.stringify(selector)})).find(node => node.getClientRects().length).closest('.ant-select');
      element.scrollIntoView({block:'center', inline:'center'});
    })()`);
    const point = await poll(() => evaluate(`(() => {
      const element = Array.from(document.querySelectorAll(${JSON.stringify(selector)})).find(node => node.getClientRects().length)?.closest('.ant-select');
      if (!element) return null;
      const rect = element.getBoundingClientRect();
      const x = rect.x + rect.width / 2, y = rect.y + rect.height / 2;
      return element.contains(document.elementFromPoint(x, y)) ? {x, y} : null;
    })()`), 'select hit target is reachable');
    await send('Input.dispatchMouseEvent', {type:'mouseMoved', ...point});
    await send('Input.dispatchMouseEvent', {type:'mousePressed', ...point, button:'left', clickCount:1});
    await send('Input.dispatchMouseEvent', {type:'mouseReleased', ...point, button:'left', clickCount:1});
  };
  const openInlineTab = async (tabLabel) => {
    await click('[data-design-node="customer-input"]');
    await poll(() => evaluate(`Array.from(document.querySelectorAll('.sp-form-designer-properties [role="tab"]')).some(node => node.textContent.trim() === ${JSON.stringify(tabLabel)})`), `inline tab ${tabLabel}`);
    await click('.sp-form-designer-properties [role="tab"]', tabLabel);
  };
  const readyInline = async suffix => {
    await poll(async () => (await fixture('reads()')).length > completed, 'inline target metadata request');
    const index = (await fixture('reads()')).length - 1;
    await fixture(`finish(${index}, ${JSON.stringify(suffix ?? '')})`);
    completed = index + 1;
    await poll(() => evaluate(`!document.querySelector('.sp-form-designer-properties .ant-alert-info')?.textContent.includes('加载中')`), 'inline metadata settled');
    return index;
  };
  const readyDrawer = async suffix => {
    await poll(async () => (await fixture('reads()')).length > completed, 'drawer target metadata request');
    const index = (await fixture('reads()')).length - 1;
    await fixture(`finish(${index}, ${JSON.stringify(suffix ?? '')})`);
    completed = index + 1;
    await poll(() => evaluate(`Array.from(document.querySelectorAll('.sp-form-relation-modal .ant-drawer-footer button')).some(node => node.textContent.trim() === '应用修改' && !node.disabled)`), 'drawer metadata enables commit');
    return index;
  };
  let completed = 0;
  await poll(() => visible('[data-design-node="customer-input"]'), 'real designer canvas');
  await openInlineTab('数据来源');
  await readyInline();
  assert.equal(await fixture('commits()'), 0, 'loading inline config must never dirty the document');

  // Inline 筛选校验: empty candidate/qualification show guidance without committing; valid conditions auto-commit
  await click('.sp-form-designer-properties [role="tab"]', '筛选校验');
  await poll(() => visible('#relation_candidate_enabled'), 'inline candidate filter switch');
  await click('#relation_candidate_enabled');
  await poll(async () => (await panelText()).includes('请至少添加一条筛选条件'), 'empty candidate shows inline guidance');
  assert.equal(await fixture('commits()'), 0);
  await click('.sp-form-designer-properties [data-relation-card="candidate"] button', '添加条件');
  await poll(() => visible('.sp-form-designer-properties [data-relation-card="candidate"] textarea'), 'candidate literal editor');
  await evaluate(`document.querySelector('.sp-form-designer-properties [data-relation-card="candidate"] textarea').focus()`);
  await send('Input.insertText', {text:'可用客户・日本語😀'});
  await poll(async () => (await fixture('document()')).relations[0].referenceView.candidateFilter?.children?.[0]?.values?.[0]?.value === '可用客户・日本語😀', 'typed Unicode candidate auto-commits');

  await click('#relation_qualification_enabled');
  await poll(async () => (await panelText()).includes('请至少添加一条校验条件'), 'empty qualification shows inline guidance');
  await click('.sp-form-designer-properties [data-relation-card="qualification"] button', '添加条件');
  await openSelect('.sp-form-designer-properties [data-relation-card="qualification"] [data-condition-field] .ant-select');
  await poll(() => visible('.ant-select-item-option'), 'target eligibility fields');
  await click('.ant-select-item-option', '启用');
  await poll(() => visible('.sp-form-designer-properties [data-relation-card="qualification"] [data-condition-field="active"] > .ant-select'), 'typed boolean eligibility');
  await openSelect('.sp-form-designer-properties [data-relation-card="qualification"] [data-condition-field="active"] > .ant-select');
  await click('.ant-select-item-option', '是');
  await openSelect('#relation_qualification_recheck');
  await click('.ant-select-item-option', '每次保存或提交时');
  await poll(async () => (await fixture('document()')).relations[0].qualification?.recheck === 'ALWAYS', 'typed boolean eligibility and recheck auto-commit');
  assert.deepEqual((await fixture('document()')).relations[0].qualification, {recheck:'ALWAYS', condition:{operator:'AND',values:[],children:[
    {operator:'EQUALS',fieldId:'active',values:[{kind:'BOOLEAN',value:'true'}],children:[]},
  ]}});

  // Inline 数据来源 toggle + Undo/Redo sync
  await click('.sp-form-designer-properties [role="tab"]', '数据来源');
  await poll(() => visible('#relation_settings_allowDrillThrough'), 'inline drill-through toggle');
  await click('#relation_settings_allowDrillThrough');
  await poll(async () => (await fixture('document()')).relations[0].referenceView.allowDrillThrough === true, 'inline drill-through commits immediately');
  await evaluate(`document.querySelector('[data-design-node="customer-input"]').dispatchEvent(new KeyboardEvent('keydown', {key:'z',ctrlKey:true,bubbles:true}))`);
  await poll(async () => (await fixture('document()')).relations[0].referenceView.allowDrillThrough === false, 'designer undo restores inline relation');
  await evaluate(`document.querySelector('[data-design-node="customer-input"]').dispatchEvent(new KeyboardEvent('keydown', {key:'z',ctrlKey:true,shiftKey:true,bubbles:true}))`);
  await poll(async () => (await fixture('document()')).relations[0].referenceView.allowDrillThrough === true, 'designer redo restores inline relation');

  // Inline target replacement stays buffered locally until new label field is chosen; revert restores original
  await openSelect('#relation_target');
  await poll(() => visible('.ant-select-item-option'), 'target replacement options');
  await click('.ant-select-item-option', 'CRM / 商品');
  await readyInline();
  await poll(async () => (await panelText()).includes('显示名称字段'), 'replacement prompts for new label field');
  assert.equal((await fixture('document()')).relations[0].target.formId, 'customers', 'incomplete replacement never reaches the owning draft');
  await click('.sp-form-designer-properties button', '恢复原配置');
  await readyInline();
  assert.equal((await fixture('document()')).relations[0].target.formId, 'customers', 'revert restores original target');

  // Inline 联动筛选 (compact cards inside right inspector)
  await click('.sp-form-designer-properties [role="tab"]', '筛选校验');
  await click('.sp-form-designer-properties [data-relation-card="context"] button', '新增联动条件');
  await poll(async () => (await panelText()).includes('请补全联动筛选'), 'incomplete context stays buffered');
  await openSelect('.sp-form-designer-properties [id$="_source_value"]');
  await click('.ant-select-item-option', '主表字段 · 地区');
  await openSelect('.sp-form-designer-properties [id$="_target_value"]');
  await click('.ant-select-item-option', '名称');
  await poll(async () => (await fixture('document()')).relations[0].referenceView.contextFilters?.length === 1, 'inline context filter auto-commits');
  assert.deepEqual((await fixture('document()')).relations[0].referenceView.contextFilters,
    [{source:'FORM',sourceFieldId:'region',targetFieldId:'name',operator:'EQUALS'}]);

  // Inline 自动带出 (compact cards inside right inspector)
  await click('.sp-form-designer-properties [role="tab"]', '自动带出');
  await click('.sp-form-designer-properties button', '新增映射');
  await poll(async () => (await panelText()).includes('请补全自动带出'), 'incomplete mapping stays buffered');
  await openSelect('.sp-form-designer-properties [id$="_targetFieldId_value"]');
  await click('.ant-select-item-option', '名称');
  await openSelect('.sp-form-designer-properties [id$="_destinationFieldId_value"]');
  await click('.ant-select-item-option', '地区');
  await poll(async () => (await fixture('document()')).relations[0].mappings?.length === 1, 'inline mapping auto-commits');
  const originalMapping = (await fixture('document()')).relations[0].mappings[0];
  assert.equal(originalMapping.targetFieldId, 'name');
  assert.equal(originalMapping.destinationFieldId, 'region');
  assert.equal(originalMapping.mode, 'SERVER_SNAPSHOT');
  await openSelect('.sp-form-designer-properties [id$="_mode_value"]');
  await click('.ant-select-item-option', '可编辑默认值');
  await poll(async () => (await fixture('document()')).relations[0].mappings?.[0]?.mode === 'EDITABLE_DEFAULT', 'editable default mode auto-commits');
  await openSelect('.sp-form-designer-properties [id$="_nullPolicy_value"]');
  await click('.ant-select-item-option', '保留原值');
  await poll(async () => (await fixture('document()')).relations[0].mappings?.[0]?.nullPolicy === 'PRESERVE', 'null policy auto-commits');

  // Owner suspension & metadata failure retry fencing on inline metadata
  await fixture('set({selected:false})');
  await fixture('set({selected:true})');
  await poll(async () => (await fixture('reads()')).length > completed, 'returning tab refreshes inline metadata');
  let pendingIndex = (await fixture('reads()')).length - 1; completed = pendingIndex + 1;
  await fixture(`fail(${pendingIndex})`);
  await poll(async () => (await panelText()).includes('目标资源定义加载失败'), 'visible inline metadata error');
  await click('.sp-form-designer-properties .ant-alert button', '重试');
  await readyInline();

  // Authorization tenant change aborts in-flight inline metadata
  await evaluate(`localStorage.setItem('sp.tenantId','other-tenant'); window.dispatchEvent(new Event('sp-set-tenant'));`);
  await readyInline('新空间');
  assert(!(await panelText()).includes('OLD-TENANT-SECRET'));

  // Detail table column still uses shared RelationEditor drawer
  await click('[data-design-node="detail-input"]');
  await poll(() => evaluate(`Array.from(document.querySelectorAll('.sp-form-designer-properties [role="tab"]')).some(node => node.textContent.trim() === '字段')`), 'detail field property tab');
  await click('.sp-form-designer-properties [role="tab"]', '字段');
  await poll(() => evaluate(`Array.from(document.querySelectorAll('.sp-form-designer-properties button')).some(node => node.getClientRects().length && node.textContent.trim() === '配置关联')`), 'detail relation action');
  await click('.sp-form-designer-properties button', '配置关联');
  await poll(() => visible('.sp-form-relation-modal .ant-drawer-body'), 'detail field opens shared editor');
  assert.equal((await fixture('document()')).details[0].fields[0].storageMode, 'STORED');
  await openSelect('#relation_target');
  await poll(() => visible('.ant-select-item-option'), 'authorized target options');
  await click('.ant-select-item-option', 'CRM / 商品');
  await readyDrawer();
  await openSelect('#relation_settings_labelFieldId');
  await poll(() => visible('.ant-select-item-option'), 'authorized label fields');
  await click('.ant-select-item-option', '名称');
  await click('.sp-form-relation-modal .ant-drawer-footer button', '应用修改');
  await poll(async () => (await fixture('document()')).relations.length === 2, 'owned detail relation commits atomically');
  const saved = await fixture('document()');
  assert.equal(saved.details[0].fields[0].storageMode, 'REFERENCE');
  assert.deepEqual(saved.relations[1].sourceField, {fieldId:'product',detailId:'lines'});
  assert.equal(saved.relations[1].target.formId, 'products');
  assert.equal(saved.relations[0].sourceField.fieldId, 'customer');

  await poll(async () => !(await visible('.sp-form-relation-modal .ant-drawer-body')), 'detail relation editor closed');
  await click('.sp-form-designer-properties button', '新增临时字段');
  await poll(() => visible('.sp-form-data-modal .ant-modal'), 'temporary field uses shared field editor');
  assert.equal(await visible('#data_field_storageCode'), 0, 'temporary values have no physical code');
  assert.equal(await visible('#data_field_submitRequired'), 0, 'temporary values cannot require a persisted submission input');
  await click('.sp-form-data-modal .ant-modal-footer button', '添加');
  await poll(async () => (await fixture('document()')).details[0].fields.length === 2, 'temporary detail field commits');
  const temporaryField = (await fixture('document()')).details[0].fields[0];
  assert.equal(temporaryField.storageMode, 'TRANSIENT');
  assert.equal(temporaryField.storageCode, undefined);
  assert.equal(temporaryField.storageLabel, undefined);
  await poll(async () => !(await visible('.sp-form-data-modal .ant-modal')), 'field editor closed');
  await click('.sp-form-designer-properties button', '配置关联'); await readyDrawer();
  await click('.sp-form-relation-modal [role="tab"]', '自动带出');
  await click('.sp-form-relation-modal button', '新增映射');
  await click('.sp-form-relation-modal .ant-drawer-footer button', '应用修改');
  await poll(async () => (await drawerText()).includes('请检查目标资源'), 'incomplete drawer mapping rejected');
  await openSelect('.sp-form-relation-modal [id$="_targetFieldId_value"]');
  await click('.ant-select-item-option', '名称');
  await openSelect('.sp-form-relation-modal [id$="_mode_value"]');
  await click('.ant-select-item-option', '实时只读');
  await openSelect('.sp-form-relation-modal [id$="_destinationFieldId_value"]');
  await click('.ant-select-item-option', '新字段');
  await click('.sp-form-relation-modal .ant-drawer-footer button', '应用修改');
  await poll(async () => !(await visible('.sp-form-relation-modal .ant-drawer-body')), 'detail live mapping commits');
  assert.equal((await fixture('document()')).relations[1].mappings[0].destinationFieldId, temporaryField.fieldId);
  assert.equal((await fixture('document()')).relations[1].mappings[0].mode, 'LIVE');

  await fixture('reset()');
  await poll(async () => await fixture('commits()') === 0, 'draft reset before conversion');
  const conversionBase = (await fixture('document()')).relations[0];
  await click('.sp-form-designer-tabs [role="tab"]', '数据与关联');
  await click('.sp-form-data-editor [role="tab"]', '多对多关联');
  await click('.sp-form-data-editor button', '新增多对多关联');
  const collectionModal = '.sp-form-collection-modal';
  await openSelect(`${collectionModal} #collection_target`);
  await click('.ant-select-item-option', 'CRM / 客户・日本語😀');
  await poll(async () => (await fixture('reads()')).length > completed, 'collection target metadata');
  await fixture(`finish(${(await fixture('reads()')).length - 1})`);
  await poll(() => visible('#collection_definition_label'), 'localized collection title');
  await evaluate(`document.querySelector('#collection_definition_label').focus()`);
  await send('Input.insertText', {text:'迁移后的客户'});
  await openSelect('#collection_definition_conversionSource');
  await click('.ant-select-item-option', '客户');
  await poll(() => evaluate(`document.querySelector('.sp-form-collection-modal').textContent.includes('历史记录保留')`),
    'migration effect is shown before applying');
  await click(`${collectionModal} .ant-modal-footer button`, '应用修改');
  await poll(async () => await fixture('commits()') === 1, 'conversion creates both relation changes in one command');
  const planned = await fixture('document()');
  assert.deepEqual(planned.relations[0], {...conversionBase, contractVersion:'2', retiredByCollectionId:planned.relations[1].relationId});
  assert.equal(planned.relations[1].collectionLabel.defaultValue, '迁移后的客户');
  await click('.sp-form-data-editor button', '删除');
  await poll(async () => await fixture('commits()') === 2, 'pending conversion removed');
  const reverted = await fixture('document()');
  assert.equal(reverted.relations.length, 1);
  assert.deepEqual(reverted.relations[0], conversionBase);
  await fixture('startRebind()');
  await poll(async () => (await fixture('document()')).relations.length === 2, 'published collection fixture');
  const publishedCollection = (await fixture('document()')).relations[1];
  await click('.sp-form-designer-tabs [role="tab"]', '数据与关联');
  await click('.sp-form-data-editor [role="tab"]', '多对多关联');
  await click('.sp-form-data-editor button', '更换目标表单');
  await openSelect(`${collectionModal} #collection_target`);
  await click('.ant-select-item-option', 'CRM / 商品');
  await poll(async () => (await fixture('reads()')).at(-1).target.formId === 'products', 'replacement target metadata');
  await fixture(`finish(${(await fixture('reads()')).length - 1})`);
  const originalRecord = '6e4e1b4b-06f6-4ed3-b644-16a201291484';
  const replacementRecord = 'fa8b1575-f543-4ef2-81ac-85a4ad2b971a';
  const mapping = '#collection_definition_mappingText';
  await poll(() => visible(mapping), 'replacement records editor');
  await evaluate(`document.querySelector('${mapping}').focus()`);
  await send('Input.insertText', {text: originalRecord + ',' + replacementRecord});
  await poll(() => evaluate(`document.querySelector('${mapping}').value.length > 0`), 'typed record mapping');
  await evaluate(`document.querySelector('${collectionModal} .sp-form-relation-target .ant-select-clear')
    .dispatchEvent(new MouseEvent('mousedown', {bubbles:true}))`);
  await poll(() => evaluate(`!document.querySelector('${collectionModal} .sp-form-relation-target').textContent.includes('商品')`),
    'replacement target was cleared');
  assert.equal(await evaluate(`document.querySelector('${mapping}').value`), '',
    'clearing the replacement target discards its record mapping');
  const targetReadCount = (await fixture('reads()')).length;
  await openSelect(`${collectionModal} #collection_target`);
  await click('.ant-select-item-option', 'CRM / 商品');
  await poll(async () => (await fixture('reads()')).length > targetReadCount, 'reselected replacement target metadata');
  await fixture(`finish(${(await fixture('reads()')).length - 1})`);
  await evaluate(`document.querySelector('${mapping}').focus()`);
  await send('Input.insertText', {text: originalRecord + ',' + replacementRecord});
  await click(`${collectionModal} .ant-modal-footer button`, '应用修改');
  await poll(async () => await fixture('commits()') === 1, 'cross-form replacement modifies one draft');
  const replaced = (await fixture('document()')).relations[1];
  assert.notEqual(replaced.relationId, publishedCollection.relationId);
  assert.equal(replaced.target.formId, 'products');
  assert.deepEqual(replaced.collectionReplacement, {sourceRelationId: publishedCollection.relationId,
    targetRecords: {[originalRecord]: replacementRecord}});
  await click('.sp-form-data-editor button', '撤销改绑');
  await poll(async () => await fixture('commits()') === 2, 'unpublished replacement can be removed');
  assert.deepEqual((await fixture('document()')).relations[1], publishedCollection);
  await fixture('showEnums()');
  await poll(() => visible('#enum_fixture_number'), 'shared enum overlay fixture');
  await openSelect('#enum_fixture_number');
  await poll(() => visible('.ant-select-item-option'), 'numeric enum options');
  assert.equal(await evaluate(`Array.from(document.querySelectorAll('.ant-select-dropdown')).filter(node => node.getClientRects().length && !node.classList.contains('ant-select-dropdown-hidden')).every(node => !node.closest('#enum_clip') && Boolean(node.closest('.ant-modal-container, .ant-modal-content')))`), true, 'enum popup escapes the scroll body but stays in its modal');
  await click('.ant-select-item-option', 'Two');
  await poll(() => evaluate('window.enumFixture.values().number === 2'), 'numeric enum keeps its actual value');
  await openSelect('#enum_fixture_truth');
  await click('.ant-select-item-option', 'True');
  await poll(() => evaluate('window.enumFixture.values().truth === true'), 'boolean enum keeps its actual value');
  await openSelect('#enum_fixture_many');
  await click('.ant-select-item-option', '日本語');
  await click('.ant-select-item-option', 'English');
  await poll(() => evaluate('window.enumFixture.values().many.length === 2'), 'multiple enum keeps the full typed set');
  await evaluate('window.enumFixture.set({selected:false})');
  await poll(async () => !(await visible('.ant-select-dropdown:not(.ant-select-dropdown-hidden)')), 'inactive owner closes enum popup');
  assert.deepEqual(await evaluate('window.enumFixture.values().many'), ['日本語', 'English']);
  await evaluate('window.enumFixture.set({selected:true,drawer:true})');
  const drawerNumber = '.ant-drawer-open #enum_fixture_number';
  await openSelect(drawerNumber);
  await poll(() => visible('.ant-select-item-option'), 'drawer options');
  assert.equal(await evaluate(`Array.from(document.querySelectorAll('.ant-select-dropdown')).filter(node => node.getClientRects().length && !node.classList.contains('ant-select-dropdown-hidden')).every(node => !node.closest('#enum_clip') && Boolean(node.closest('.ant-drawer-section, .ant-drawer-content')))`), true, 'enum popup belongs to its drawer');
  await click('.ant-select-item-option', 'Zero');
  await poll(() => evaluate('window.enumFixture.values().number === 0'), 'zero is not treated as an absent selection');
  await openSelect(drawerNumber);
  await evaluate('window.enumFixture.set({disabled:true})');
  await poll(async () => !(await visible('.ant-select-dropdown:not(.ant-select-dropdown-hidden)')), 'disabled enum closes its popup');
  assert.equal(await evaluate('window.enumFixture.values().number'), 0);
  await evaluate('window.enumFixture.set({disabled:false})');
  await openSelect(drawerNumber);
  await evaluate('window.enumFixture.set({open:false})');
  await poll(async () => !(await visible('.ant-select-dropdown:not(.ant-select-dropdown-hidden)')), 'closed retained drawer does not leave a body popup');
  await evaluate('window.enumFixture.set({open:true})');
  await poll(() => visible('.ant-drawer-open #enum_fixture_number'), 'retained drawer reopens');
  await poll(() => evaluate(`document.getAnimations().every(animation => animation.playState !== 'running')`), 'drawer reopen transition');
  assert.equal(await visible('.ant-select-dropdown:not(.ant-select-dropdown-hidden)'), 0, 'reopening the drawer does not restore an old popup');
  for (const drawer of [true, false]) {
    await evaluate(`window.enumFixture.set({drawer:${drawer},open:true})`);
    const selector = drawer ? '.ant-drawer-open #enum_fixture_number' : '.ant-modal #enum_fixture_number';
    await poll(() => visible(selector), 'retained enum owner is ready');
    for (let cycle = 0; cycle < 3; cycle++) {
      await openSelect(selector);
      await poll(() => visible('.ant-select-dropdown:not(.ant-select-dropdown-hidden)'),
        `retained ${drawer ? 'drawer' : 'modal'} popup opened in cycle ${cycle}`);
      await evaluate('window.enumFixture.set({open:false})');
      await poll(async () => !(await visible('.ant-select-dropdown:not(.ant-select-dropdown-hidden)')), 'owner closes and clears popup');
      await evaluate('window.enumFixture.set({open:true})');
      await poll(() => visible(selector), 'owner reopened');
      await poll(() => evaluate(`document.getAnimations().every(animation => animation.playState !== 'running')`), 'owner reopens completely');
      assert.equal(await visible('.ant-select-dropdown:not(.ant-select-dropdown-hidden)'), 0, `retained ${drawer ? 'drawer' : 'modal'} cycle ${cycle}`);
    }
  }
  assert.equal(errors.length, 0, JSON.stringify(errors));
  console.log(JSON.stringify({ok:true, scenarios:['real designer property entry','empty candidate rejected','empty qualification rejected','cancel restores draft','typed Unicode candidate condition','typed boolean eligibility and recheck','one command apply','undo','redo','owner cancellation','late read fenced','stale field conflict','metadata failure blocks apply','shared retry','detail field atomic association','temporary detail field through shared editor','live mapping onto authored temporary field','target replacement clears field bindings','authorization change fences metadata','incomplete context rejected','typed context uses platform form controls','context roundtrip and cancel','incomplete mapping rejected','mapping single command roundtrip','live mode preserves physical storage','mapping cancellation restores draft','editable default null policy','draft collection conversion','removing unsubmitted conversion restores the reference','enum modal popup escapes scroll body','numeric boolean and multiple values retained','inactive owner closes enum menu','drawer popup ownership','disabled field closes menu','closed drawer hides retained popup'], topology:'isolated browser fixture'},null,2));

} finally {
  socket?.close();
  if (browser && browser.exitCode === null) {browser.kill('SIGTERM'); await new Promise(resolve => browser.once('exit', resolve));}
  await server?.server.close();
  await rm(temporary, {recursive: true, force: true, maxRetries: 5, retryDelay: 100});
}
