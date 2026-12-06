import {smokeFormCalculationDesigner} from './smoke-form-calculation-designer.mjs';
import {smokeCalculationRuntime} from './smoke-calculation-runtime.mjs';
import {smokeFormInspectors} from './smoke-form-inspectors.mjs';
import {smokeFormStandardComponents} from './smoke-form-standard-components.mjs';
import assert from 'node:assert/strict';
import {writeFile} from 'node:fs/promises';
import {smokeFormDataDesigner} from './smoke-form-data-designer.mjs';
import {smokeFormExtensions} from './smoke-form-extensions.mjs';
import {smokeFormDesignerLayout} from './smoke-form-designer-layout.mjs';
import {smokeFormRuleDesigner} from './smoke-form-rule-designer.mjs';

export async function smokeFormDesigner({clickMenu, clickReady, clickText, fill, poll, evaluate, reload, send, fixture, applications, workspace}) {
  workspace.enable(); applications.enable(workspace.tenantId); fixture.enable(workspace.tenantId, applications);
  await evaluate(`localStorage.setItem('sp.tenantId',${JSON.stringify(workspace.tenantId)});window.dispatchEvent(new CustomEvent('sp-set-tenant',{detail:${JSON.stringify(workspace.tenantId)}}));`);
  await clickMenu('应用工作台测试');
  const workspaceRoot = '.nb-tab-panel-active', root = '.app-form-designer-drawer.ant-drawer-open', detail = '.app-application-details.ant-drawer-open';
  await clickText(workspaceRoot + ' .sp-data-table-toolbar-extra button', '新建应用');
  const modal = '.app-application-create:not([style*="display: none"]) .ant-modal';
  await poll(() => evaluate(`!!document.querySelector('${modal} #root_nameLocalization')`), 'new application form ready');
  await fill(modal + ' #root_nameLocalization', '表单设计测试应用'); await fill(modal + ' #root_mainPageNameLocalization', '客户');
  await clickReady(modal + ' .ant-modal-footer .ant-btn-primary');
  await clickText(detail + ' [role=tab]', '表单管理');
  await clickText(detail + ' .app-forms-table button', '新建表单');
  const createForm = '.sp-simple-table-drawer.ant-drawer-open';
  await poll(() => evaluate(`!!document.querySelector('${createForm} #root_code')`), 'new form schema ready');
  await fill(createForm + ' #root_code', 'customer'); await fill(createForm + ' #root_name', '客户登记');
  await clickText(createForm + ' button', '提交');
  try {
    await poll(() => evaluate(`!!document.querySelector('${root} .sp-form-designer')`), 'created form opens its actual designer');
  } catch (error) {
    console.error('Form designer entry', await evaluate(`[...document.querySelectorAll('.ant-drawer-open')].map(node=>({
      className:node.className,text:node.textContent.slice(0,280), inputs:[...node.querySelectorAll('input')].map(input=>({id:input.id,value:input.value}))
    }))`));
    throw error;
  }
  if (process.env.MF_SMOKE_FORM_APPEARANCE_ONLY === '1') {
    await clickText(root + ' .sp-form-designer .ant-tabs-tab', '数据设计');
    await clickText(root + ' .sp-form-data-editor button', '新增字段');
    const dialog = '.sp-form-data-modal:not([style*="display: none"]) .ant-modal';
    const label = dialog + ' #data_field_labelLocalization';
    const draftName = '未确认的报销凭证号';
    const readLabel = () => evaluate(`document.querySelector('${label}')?.value`);
    const modalColor = () => evaluate(`(() => {
      const panel = document.querySelector('${dialog}')?.querySelector('.ant-modal-container, .ant-modal-content');
      const color = panel?.getClientRects().length && getComputedStyle(panel).backgroundColor;
      return color && color !== 'rgba(0, 0, 0, 0)' && color;
    })()`);
    const emulateMode = value => send('Emulation.setEmulatedMedia', {features: [{name: 'prefers-color-scheme', value}]});
    const savedWrites = fixture.writes.length;
    await fill(label, draftName);
    const original = await poll(modalColor, 'classic designer modal is visible');
    await evaluate("location.hash='#/settings'");
    const settings = '.nb-tab-panel-active .settings-page';
    await clickReady(settings + ' label:has(input[value="google"])');
    await evaluate(`document.querySelector('${settings} #root_mode').closest('.ant-select').dispatchEvent(new MouseEvent('mousedown',{bubbles:true}))`);
    await clickText('.ant-select-dropdown:not(.ant-select-dropdown-hidden) .ant-select-item-option', '跟随系统');
    await clickMenu('应用工作台测试');
    await poll(async () => await readLabel() === draftName, 'Google style preserves unapplied field in retained modal');
    const light = await poll(async () => {
      const color = await modalColor();
      return color && color !== original && color;
    }, 'Google light modal surface replaces classic surface');
    await emulateMode('dark');
    const dark = await poll(async () => {
      const color = await modalColor();
      return await evaluate("document.documentElement.dataset.theme==='dark'")
        && color && color !== light && color;
    }, 'visible Google field modal adopts system dark surface');
    assert.equal(await readLabel(), draftName);
    await emulateMode('light');
    await poll(async () => (await evaluate("document.documentElement.dataset.theme==='light'"))
      && (await modalColor()) === light, 'open modal restores the Google light surface');
    assert.equal(await readLabel(), draftName);
    assert.equal(fixture.writes.length, savedWrites, 'appearance changes must not submit or save a pending field');
    await clickText(dialog + ' .ant-modal-footer button', '添加');
    await poll(() => evaluate(`document.querySelector('${root} .sp-form-data-editor')?.textContent.includes('${draftName}')`),
      'retained field draft can still be applied');
    console.log('PASS: designer field modal preserves unapplied edits across classic, Google light and Google dark', {classic: original, light, dark});
    return;
  }
  await smokeFormInspectors({root, clickReady, clickText, poll, evaluate, send});
  const palette = type => `${root} [data-palette-type="${type}"]`;
  const property = id => `${root} #design_property_${id}`;
  const toolbar = root + ' .sp-form-designer-toolbar button';
  const actionMenu = '.ant-dropdown:not(.ant-dropdown-hidden) .ant-dropdown-menu';
  const action = async label => {
    await clickReady(root + ' .sp-form-designer-toolbar button[aria-label="操作"]');
    await poll(() => evaluate(`[...document.querySelectorAll('${actionMenu} .ant-dropdown-menu-item')].some(e=>e.textContent.replaceAll(' ','')===${JSON.stringify(label)})`), 'designer menu ' + label);
    await clickText(actionMenu + ' .ant-dropdown-menu-item', label);
  };
  assert.equal(await evaluate(`[...document.querySelectorAll('${toolbar}')].every(b=>!b.textContent.trim() && !!b.querySelector('.anticon'))`), true, 'toolbar actions render icons without visible labels');
  await poll(() => evaluate("!document.getAnimations().some(a=>a.playState==='running'&&a.effect?.getTiming().iterations!==Infinity)"), 'designer and inspector geometry settled');
  for (const label of ['返回', '预览', '操作']) {
    const point = await evaluate(`(()=>{const r=document.querySelector('${toolbar}[aria-label="${label}"]').getBoundingClientRect();return{x:r.x+r.width/2,y:r.y+r.height/2}})()`);
    await send('Input.dispatchMouseEvent', {type:'mouseMoved', ...point});
    await poll(() => evaluate(`[...document.querySelectorAll('.ant-tooltip:not(.ant-tooltip-hidden) [role="tooltip"]')].some(e=>e.textContent===${JSON.stringify(label)})`), 'icon tooltip ' + label);
    await send('Input.dispatchMouseEvent', {type:'mouseMoved', x:400,y:400});
  }
  // A real pointer hover must reveal the same permission-filtered actions as a click.
  const menuPoint = await evaluate(`(()=>{const b=[...document.querySelectorAll('${root} .sp-form-designer-toolbar button')].find(e=>e.getAttribute('aria-label')==='操作');const r=b.getBoundingClientRect();return{x:r.x+r.width/2,y:r.y+r.height/2}})()`);
  await send('Input.dispatchMouseEvent', {type:'mouseMoved', ...menuPoint});
  await poll(() => evaluate(`document.querySelector('${actionMenu}')?.textContent.includes('保存') && document.querySelector('${actionMenu}')?.textContent.includes('发布') && document.querySelector('${actionMenu}')?.textContent.includes('历史')`), 'hover expands grouped actions');
  assert.equal(await evaluate(`[...document.querySelectorAll('${actionMenu} .ant-dropdown-menu-item')].find(e=>e.textContent.replaceAll(' ','')==='保存')?.getAttribute('aria-disabled')`), 'true');
  await send('Input.dispatchMouseEvent', {type:'mouseMoved', x:400,y:400});
  await clickReady(root + ' .app-form-editor-name');
  const save = async () => {
    const needed = await evaluate(`document.querySelector('${root} .app-form-editor-identity .ant-tag')?.textContent!=='已保存'`);
    if (needed) {
      await clickReady(root + ' .sp-form-designer-toolbar button[aria-label="操作"]');
      const outcome = await poll(() => evaluate(`(()=>{
        if(document.querySelector('${root} .app-form-editor-identity .ant-tag')?.textContent==='已保存')return 'saved';
        const item=[...document.querySelectorAll('${actionMenu} .ant-dropdown-menu-item')].find(e=>e.textContent.replaceAll(' ','')==='保存'
          && e.getClientRects().length && e.getAttribute('aria-disabled')!=='true');
        if(!item)return false;item.click();return 'clicked';})()`), 'save action or acknowledged queued save');
      if (outcome === 'saved') await clickReady(root + ' .app-form-editor-name');
    }
    await poll(() => evaluate(`document.querySelector('${root} .app-form-editor-identity .ant-tag')?.textContent==='已保存'`), 'draft persisted');
  };
  const drag = async (type, parentId) => {
    const source = palette(type) + ' .sp-form-drag-handle', target = `${root} [data-drop-parent="${parentId}"].is-append`;
    const points = await evaluate(`(() => {const a=document.querySelector('${source}'),b=document.querySelector('${target}');
      a.scrollIntoView({block:'nearest'});b.scrollIntoView({block:'nearest'});const x=a.getBoundingClientRect(),y=b.getBoundingClientRect();
      return {a:{x:x.x+x.width/2,y:x.y+x.height/2},b:{x:y.x+y.width/2,y:y.y+y.height/2}};})()`);
    await send('Input.dispatchMouseEvent', {type: 'mouseMoved', ...points.a});
    await send('Input.dispatchMouseEvent', {type: 'mousePressed', button: 'left', clickCount: 1, ...points.a});
    for (let step = 1; step <= 12; step++) {
      await send('Input.dispatchMouseEvent', {type: 'mouseMoved', buttons: 1,
        x: points.a.x + (points.b.x - points.a.x) * step / 12, y: points.a.y + (points.b.y - points.a.y) * step / 12});
      if (step === 2) await poll(() => evaluate(`!!document.querySelector('${palette(type)}.is-dragging')`), 'designer pointer drag activates');
    }
    await poll(() => evaluate(`!!document.querySelector('${target}.is-over')`), 'designer drop target reacts');
    await send('Input.dispatchMouseEvent', {type: 'mouseReleased', button: 'left', clickCount: 1, ...points.b});
  };
  await drag('field.text', 'root-main');
  await poll(() => evaluate(`!!document.querySelector('${property('fieldLabelLocalization')}')`), 'pointer drag creates a stable data field');
  await fill(property('fieldLabelLocalization'), '客户名称'); await clickReady(property('submitRequired'));
  await poll(() => evaluate(`document.querySelector('${property('submitRequired')}')?.checked===true`), 'required toggle committed');
  await evaluate(`document.querySelector('${root} .sp-form-canvas-node.is-selected').dispatchEvent(new MouseEvent('contextmenu',{bubbles:true,clientX:600,clientY:300}))`);
  await clickText('.ant-dropdown:not(.ant-dropdown-hidden) .ant-dropdown-menu-item', '创建副本');
  await poll(() => evaluate(`document.querySelectorAll('${root} [data-design-node]').length===3`), 'copy creates a distinct control');
  await action('撤销');
  await poll(() => evaluate(`document.querySelectorAll('${root} [data-design-node]').length===2`), 'undo restores complete data and layout');
  await action('重做');
  await poll(() => evaluate(`document.querySelectorAll('${root} [data-design-node]').length===3`), 'menu redo restores the copied control');
  await action('撤销');
  await clickText(palette('action.open-dialog') + ' button', '打开弹窗');
  await clickText(root + ' .sp-form-designer-scenes .ant-tabs-tab', '打开弹窗');
  await clickText(palette('field.text') + ' button', '单行文本'); await fill(property('fieldLabelLocalization'), '地址');
  await evaluate(`document.querySelector('${property('writePolicy')}').closest('.ant-select').dispatchEvent(new MouseEvent('mousedown',{bubbles:true}))`);
  await clickText('.ant-select-dropdown:not(.ant-select-dropdown-hidden) .ant-select-item-option', '提交后不可修改');
  await clickText(palette('action.open-drawer') + ' button', '打开抽屉');
  await clickText(root + ' .sp-form-designer-scenes .ant-tabs-tab', '打开抽屉');
  await clickText(palette('field.number') + ' button', '数字'); await fill(property('fieldLabelLocalization'), '数量');
  await evaluate(`document.querySelector('${property('writePolicy')}').closest('.ant-select').dispatchEvent(new MouseEvent('mousedown',{bubbles:true}))`);
  await clickText('.ant-select-dropdown:not(.ant-select-dropdown-hidden) .ant-select-item-option', '仅新增时填写');
  await clickText(root + ' .sp-form-designer-scenes .ant-tabs-tab', '主页面');
  await clickText(palette('action.submit') + ' button', '提交'); await save();
  const draft = () => fixture.drafts.get('design-form-1');
  assert.equal(draft().document.fields.length, 3); assert.equal(draft().document.scenes.length, 3);
  const textField = draft().document.fields.find(field => field.label === '客户名称');
  assert.equal(textField.submitRequired, true, 'property edits and copy/undo preserve the required flag');
  const addressField = draft().document.fields.find(field => field.label === '地址');
  const countField = draft().document.fields.find(field => field.label === '数量');
  assert.equal(addressField.writePolicy, 'UNTIL_SUBMITTED');
  assert.equal(countField.writePolicy, 'CREATE_ONLY');
  if (process.env.MF_SMOKE_FORM_DRAWER_ONLY === '1') {
    await clickReady(toolbar + '[aria-label="返回"]');
    const formRow = detail + ' [data-row-key="design-form-1"]';
    await poll(() => evaluate(`!document.querySelector('${root}') && !!document.querySelector('${formRow}')`), 'return succeeds inside the application form tab');
    await clickText(formRow + ' button', '设计表单');
    await poll(() => evaluate(`!!document.querySelector('${root} .sp-form-designer')`), 'saved form resumes from its row action');
    assert.equal(draft().document.fields.find(field => field.fieldId === textField.fieldId).label, '客户名称');
    console.log('PASS: embedded form creation, authoring, save and reopen in the application drawer');
    return;
  }
  await smokeFormDataDesigner({root, action, clickText, clickReady, clickMenu, fill, poll, evaluate, save, draft, textField, countField});
  await smokeFormCalculationDesigner({root, clickReady, clickText, fill, poll, evaluate, save, draft, fixture, textField});
  await smokeFormRuleDesigner({root, action, clickText, clickReady, fill, poll, evaluate, save, draft, textField, addressField, countField});
  const dialogScene = draft().document.scenes.find(scene => scene.type === 'DIALOG');
  const drawerScene = draft().document.scenes.find(scene => scene.type === 'DRAWER');
  await clickReady(toolbar + '[aria-label="预览"]');
  const preview = '.sp-form-designer-preview:not([style*="display: none"]) .ant-modal';
  await clickText(preview + ' button', '提交');
  await poll(() => evaluate(`!!document.querySelector('${preview} .ant-form-item-has-error')`), 'designed required rule runs in preview');
  await poll(() => evaluate(`!!document.querySelector('${preview} #form_main_${textField.fieldId}')`), 'preview main field ready');
  await fill(`${preview} #form_main_${textField.fieldId}`, '客户甲'); await clickText(preview + ' button', '打开弹窗');
  const dialog = '.sp-form-runtime-dialog:not([style*="display: none"]) .ant-modal';
  await poll(() => evaluate(`!!document.querySelector('${dialog} #form_${dialogScene.sceneId}_${addressField.fieldId}')`), 'preview dialog ready');
  await fill(`${dialog} #form_${dialogScene.sceneId}_${addressField.fieldId}`, 'Tokyo');
  await clickText(dialog + ' button', '打开抽屉');
  const drawer = '.sp-form-runtime-drawer.ant-drawer-open';
  await poll(() => evaluate(`!!document.querySelector('${drawer} #form_${drawerScene.sceneId}_${countField.fieldId}')`), 'preview drawer ready');
  assert.equal(await evaluate(`document.querySelector('${drawer} #form_${drawerScene.sceneId}_${countField.fieldId}').value`),
    '12345678901234567890.123456789012345678', 'the configured decimal default reaches the shared runtime without rounding');
  await fill(`${drawer} #form_${drawerScene.sceneId}_${countField.fieldId}`, '12.50');
  await clickText(drawer + ' button', '确认'); await clickText(dialog + ' button', '确认');
  await clickText(preview + ' button', '提交');
  await poll(() => evaluate(`document.querySelector('${preview} .ant-alert')?.textContent.includes('预览校验通过')`), 'shared runtime accepts designed nested form');
  await clickReady(preview + ' .ant-modal-close');
  await smokeFormDesignerLayout({root, action, clickReady, clickText, fill, poll, evaluate, send});
  await smokeFormExtensions({root, action, clickReady, clickText, fill, poll, evaluate});
  await smokeFormStandardComponents({root, action, clickReady, clickText, fill, poll, evaluate, send, save, draft});
  await clickReady(root + ' .sp-form-canvas-node.is-root > .sp-form-canvas-title');
  await clickText(palette('data.detail') + ' button', '明细行');
  const firstControl = draft().document.scenes[0].root.children.find(node => node.fieldId === textField.fieldId).componentId;
  await clickReady(`${root} [data-design-node="${firstControl}"]`);
  fixture.loseSaveResponse(); await fill(property('fieldLabelLocalization'), '客户姓名'); await save();
  assert.equal(draft().document.fields.find(field => field.fieldId === textField.fieldId).label, '客户姓名');
  assert.equal(await evaluate(`!!document.querySelector('${root} .app-form-editor > .ant-alert-error')`), false);
  fixture.holdNextSave(); await fill(property('fieldLabelLocalization'), '保存中的名称');
  await action('保存'); await poll(() => fixture.isHeld(), 'held save dispatched');
  await fill(property('fieldLabelLocalization'), '更新后的名称'); fixture.releaseSave();
  await poll(() => draft().document.fields.find(field => field.fieldId === textField.fieldId).label === '更新后的名称', 'edits made during save are persisted separately');
  await save();
  fixture.externalEdit(); await fill(property('fieldLabelLocalization'), '本地冲突草稿');
  await action('保存');
  await poll(() => evaluate(`document.querySelector('${root} .app-form-editor > .ant-alert-error')?.textContent.includes('其他编辑')`), 'revision conflict keeps local content');
  assert.equal(await evaluate(`document.querySelector('${property('fieldLabelLocalization')}').value`), '本地冲突草稿');
  assert.equal(draft().document.scenes[0].name, '外部修改');
  await action('重载');
  await clickText('.ant-modal button', '放弃修改');
  await poll(() => evaluate(`document.querySelector('${root} .sp-form-designer-scenes')?.textContent.includes('外部修改')`), 'explicit reload adopts the server draft');
  await clickReady(root + ' .sp-form-designer-toolbar button[aria-label="返回"]');
  await poll(() => evaluate(`!!document.querySelector('${detail} [data-row-key="design-form-1"]')`), 'created form survives reopening its catalog');
  await evaluate(`document.querySelector('${detail} [data-row-key="design-form-1"]').dispatchEvent(new MouseEvent('dblclick',{bubbles:true}))`);
  await poll(() => evaluate(`document.querySelector('${root} .sp-form-designer-scenes')?.textContent.includes('外部修改')`), 'saved complete design reopened');
  await clickReady(toolbar + '[aria-label="操作"]');
  await poll(() => evaluate(`[...document.querySelectorAll('${actionMenu} .ant-dropdown-menu-item')].find(b=>b.textContent.replaceAll(' ','')==='撤销')?.getAttribute('aria-disabled')==='true'`),
    'opening a saved form must not manufacture undo history');
  await clickReady(root + ' .app-form-editor-name');
  await evaluate(`document.querySelector('${root} .sp-form-canvas-node.is-root').dispatchEvent(new MouseEvent('contextmenu',{bubbles:true,clientX:600,clientY:300}))`);
  await poll(() => evaluate(`[...document.querySelectorAll('.ant-dropdown:not(.ant-dropdown-hidden) .ant-dropdown-menu-item')].find(b=>b.textContent.replaceAll(' ','')==='复制')?.getAttribute('aria-disabled')==='true'`), 'the root container cannot be copied');
  await clickReady(root + ' .sp-form-designer-tabs');
  await clickReady(`${root} [data-design-node="${firstControl}"]`);
  await fill(property('fieldLabelLocalization'), '后台保留字段');
  await clickMenu('首页');
  const backgroundWrites = fixture.writes.length;
  await new Promise(resolve => setTimeout(resolve, 1900));
  assert.equal(fixture.writes.length, backgroundWrites, 'background designer cannot dispatch autosaves');
  await clickMenu('应用工作台测试');
  await poll(() => evaluate(`document.querySelector('${property('fieldLabelLocalization')}')?.value==='后台保留字段'`), 'design edits survive retained-page navigation');
  await save();
  fixture.publication.cancelNextPublication();
  await action('发布');
  const publicationModal = '.app-form-publication:not([style*="display: none"]) .ant-modal';
  await poll(() => evaluate(`!!document.querySelector('${publicationModal} #app-form-publication-page')`), 'publication selector ready');
  await evaluate(`document.querySelector('${publicationModal} #app-form-publication-page').closest('.ant-select').dispatchEvent(new MouseEvent('mousedown',{bubbles:true}))`);
  await poll(() => evaluate(`!!document.querySelector('.ant-select-dropdown:not(.ant-select-dropdown-hidden) .ant-select-item-option')`), 'bounded destination selector loaded');
  await clickText('.ant-select-dropdown:not(.ant-select-dropdown-hidden) .ant-select-item-option', '客户');
  await clickText(publicationModal + ' .ant-modal-footer button', '发布');
  await poll(() => evaluate(`document.querySelector('${publicationModal} .ant-alert-info')?.textContent.includes('已取消')`), 'confirmed cancellation is displayed');
  const cancelledWrite = fixture.publication.writes.filter(write => write.path.endsWith('/publication')).at(-1);
  const writesAfterCancellation = fixture.publication.writes.length;
  await new Promise(resolve => setTimeout(resolve, 3300));
  assert.equal(fixture.publication.writes.length, writesAfterCancellation, 'cancelled publications stop polling');
  assert.equal(fixture.publication.releases.size, 0, 'cancellation does not activate the page');
  fixture.publication.loseResponses();
  fixture.publication.stagePublication('STAGING');
  await clickText(publicationModal + ' .ant-modal-footer button', '发布');
  await poll(() => evaluate(`document.querySelector('${publicationModal} .app-form-publication-progress')?.textContent.includes('数据核算 · 10 / 10')`), 'acknowledged staging counters');
  assert.equal(fixture.publication.releases.size, 0, '100 percent staged is not an activated page');
  fixture.publication.stagePublication('APPLYING');
  await poll(() => evaluate(`document.querySelector('${publicationModal} .app-form-publication-progress')?.textContent.includes('数据写入 · 10 / 10')`), 'phase-specific application counters');
  assert.equal(await evaluate(`!!document.querySelector('${publicationModal} .ant-alert-success')`), false, '100 percent applied still awaits final confirmation');
  assert.equal(fixture.publication.releases.size, 0);
  fixture.publication.stagePublication();
  await poll(() => evaluate(`!!document.querySelector('${publicationModal} .ant-alert-error')`), 'lost publication response is recoverable');
  assert.equal(fixture.publication.versions.get('design-form-1').length, 1);
  assert.equal(fixture.publication.releases.size, 1);
  await clickText(publicationModal + ' .ant-modal-footer button', '重试本次发布');
  await poll(() => evaluate(`!!document.querySelector('${publicationModal} .ant-alert-success')`), 'exact publication retry confirms activated page');
  const publicationWrites = fixture.publication.writes.filter(write => write.path.endsWith('/publication')
    && write.data.idempotencyKey !== cancelledWrite.data.idempotencyKey);
  assert(publicationWrites.length >= 4, 'bounded progress, failed acknowledgement and retry each reuse the original intent');
  for (const write of publicationWrites) assert.deepEqual(write.data, publicationWrites[0].data);
  assert.equal(await evaluate(`!!document.querySelector('${publicationModal} .app-form-publication-progress')`), false, 'confirmation clears nonterminal counters');
  assert.equal(publicationWrites[0].path, cancelledWrite.path, 'a new request can publish the same immutable version');
  assert.equal([...fixture.publication.intents.values()].filter(intent => intent.status === 'CANCELLED').length, 1,
    'publishing a new attempt preserves the cancelled history');
  fixture.publication.calculations.enable(textField.fieldId);
  await clickText(publicationModal + ' .ant-modal-footer button', '查看数据');
  const dataDrawer = '.app-published-form-data.ant-drawer-open';
  await clickText(dataDrawer + ' button', '新增记录');
  await poll(() => evaluate(`!!document.querySelector('.ant-drawer-open #form_main_${textField.fieldId}')`), 'published SimpleTable creates fields from the saved design');
  await fill(`.ant-drawer-open #form_main_${textField.fieldId}`, '发布后客户');
  await smokeCalculationRuntime({clickMenu, clickReady, clickText, fill, poll, evaluate,
    calculations: fixture.publication.calculations, nameId: textField.fieldId, writes: fixture.publication.writes});
  await clickText('.sp-simple-table-drawer.ant-drawer-open button', '打开弹窗');
  await fill(`${dialog} #form_${dialogScene.sceneId}_${addressField.fieldId}`, '東京');
  await clickText(dialog + ' button', '打开抽屉');
  await fill(`${drawer} #form_${drawerScene.sceneId}_${countField.fieldId}`, '3');
  await clickText(drawer + ' button', '确认'); await clickText(dialog + ' button', '确认');
  const detailDefinition = draft().document.details[0], detailField = detailDefinition.fields[0];
  const detailRows = `.sp-simple-table-drawer.ant-drawer-open [data-detail-id="${detailDefinition.detailId}"]`;
  await clickReady(detailRows + ' button[aria-label="添加明细"]');
  await fill(detailRows + ' .sp-form-detail-cell input', '明细加载回归');
  try {
    await poll(() => evaluate(`document.querySelector('${detailRows}')?.textContent.includes('preview-row:明细加载回归')`), 'owned calculated field previews within the same inline row');
  } catch (error) {
    console.error('Calculated detail diagnostics', JSON.stringify({reads: fixture.publication.calculations.reads.slice(-3),
      view: await evaluate(`({text:document.querySelector('${detailRows}')?.textContent,inputs:[...document.querySelectorAll('${detailRows} input')].map(e=>({id:e.id,value:e.value})),status:document.querySelector('.sp-simple-table-drawer.ant-drawer-open')?.textContent})`)}));
    throw error;
  }
  await clickText(detailRows + ' button', '完成');
  await clickText('.ant-drawer-open button', '提交');
  await poll(() => fixture.publication.records.size === 1, 'published data facade receives a version-pinned record');
  await poll(() => evaluate(`document.querySelector('${dataDrawer} .ant-table-tbody')?.textContent.includes('发布后客户')`), 'saved record is read back into the platform table');
  assert.equal([...fixture.publication.records.values()][0].values[addressField.fieldId], '東京');
  await clickReady(dataDrawer + ' [data-row-key="published-record-1"] .ant-checkbox-input');
  await clickText(dataDrawer + ' button', '编辑记录');
  await poll(() => evaluate(`document.querySelector('.ant-drawer-open #form_main_${textField.fieldId}')?.value==='发布后客户'`), 'existing record opens for optimistic editing');
  await clickText('.sp-simple-table-drawer.ant-drawer-open button', '打开弹窗');
  await poll(() => evaluate(`!!document.querySelector('${dialog} #form_${dialogScene.sceneId}_${addressField.fieldId}')`), 'edited record dialog ready');
  assert.equal(await evaluate(`document.querySelector('${dialog} #form_${dialogScene.sceneId}_${addressField.fieldId}')?.textContent`), '東京');
  assert.equal(await evaluate(`!!document.querySelector('${dialog} input[id="form_${dialogScene.sceneId}_${addressField.fieldId}"]')`), false);
  await clickText(dialog + ' button', '打开抽屉');
  await poll(() => evaluate(`!!document.querySelector('${drawer} #form_${drawerScene.sceneId}_${countField.fieldId}')`), 'edited record nested drawer ready');
  assert.equal(await evaluate(`document.querySelector('${drawer} #form_${drawerScene.sceneId}_${countField.fieldId}')?.textContent`), '3');
  assert.equal(await evaluate(`!!document.querySelector('${drawer} input[id="form_${drawerScene.sceneId}_${countField.fieldId}"]')`), false);
  await clickText(drawer + ' button', '确认'); await clickText(dialog + ' button', '确认');
  await poll(() => evaluate(`document.querySelector('${detailRows}')?.textContent.includes('明细加载回归')`),
    'async complete-record loading opens editor with children omitted from list results');
  await clickText(detailRows + ' button', '编辑');
  await fill(detailRows + ' .sp-form-detail-cell input', '完整加载后修改');
  await poll(() => evaluate(`document.querySelector('${detailRows}')?.textContent.includes('preview-row:完整加载后修改')`), 'existing owned row recalculates without writing its computed cell');
  await clickText(detailRows + ' button', '完成');
  await fill(`.ant-drawer-open #form_main_${textField.fieldId}`, '编辑后客户');
  fixture.publication.loseRecordResponse();
  await clickText('.ant-drawer-open button', '提交');
  await poll(() => fixture.publication.records.get('published-record-1')?.version === 1, 'published record updated with its expected version');
  await poll(() => evaluate(`document.querySelector('.sp-simple-table-drawer.ant-drawer-open .ant-alert-error')?.textContent.includes('写入响应')`), 'table update awaiting exact retry');
  assert.equal(await evaluate(`document.querySelector('.sp-simple-table-drawer.ant-drawer-open input[type="text"]')?.readOnly
    || document.querySelector('.sp-simple-table-drawer.ant-drawer-open input[type="text"]')?.disabled`), true);
  await clickText('.sp-simple-table-drawer.ant-drawer-open button', '重试');
  await poll(() => evaluate(`document.querySelector('${dataDrawer} .ant-table-tbody')?.textContent.includes('编辑后客户')`), 'updated record reloaded');
  assert.equal(fixture.publication.records.get('published-record-1').values[detailDefinition.detailId][0].values[detailField.fieldId], '完整加载后修改');
  if (!await evaluate(`document.querySelector('${dataDrawer} [data-row-key="published-record-1"] .ant-checkbox-input')?.checked`))
    await clickReady(dataDrawer + ' [data-row-key="published-record-1"] .ant-checkbox-input');
  await clickText(dataDrawer + ' button', '删除记录');
  fixture.publication.loseRecordResponse();
  await clickText('.ant-modal button', '确定');
  await poll(() => evaluate(`document.querySelector('.sp-simple-table-delete .ant-alert-error')?.textContent.includes('写入响应')`), 'delete acknowledgement lost');
  await clickText('.sp-simple-table-delete button', '确定');
  await poll(() => fixture.publication.records.size === 0, 'published record removed through the version-pinned delete contract');
  await clickReady(dataDrawer + ' .ant-drawer-close');
  await poll(() => evaluate(`document.querySelector('${property('fieldLabelLocalization')}')?.disabled===false`), 'closing the data workspace restores the editable design session');
  await fill(property('fieldLabelLocalization'), '第二版字段');
  await save();
  fixture.publication.interruptBeforeData();
  await action('发布');
  await clickText(publicationModal + ' .ant-modal-footer button', '发布当前草稿');
  await clickText(publicationModal + ' .ant-modal-footer button', '发布');
  await poll(() => evaluate(`!!document.querySelector('${publicationModal} .ant-alert-error')`), 'intent survives failure before data preparation');
  const interrupted = [...fixture.publication.intents.values()].find(item => item.status === 'DATA_PREPARING');
  assert.equal(interrupted.formVersion, 2);
  await clickText(publicationModal + ' .ant-modal-footer button', '关闭');
  // Destroy all React state. The remaining intent must be discovered from the server catalog.
  // The shared harness seeds the platform tenant on every document; this fixture
  // owns a tenant workspace and must restore that same test identity on reload.
  await send('Page.addScriptToEvaluateOnNewDocument', {source:
    `localStorage.setItem('sp.tenantId',${JSON.stringify(workspace.tenantId)});localStorage.setItem('sp.preference.workspace.v1',${JSON.stringify(JSON.stringify({smoke: workspace.tenantId}))});`});
  await reload();
  await poll(() => evaluate(`document.readyState==='complete' && !!document.querySelector('.ant-menu')`), 'host reloaded');
  await clickMenu('应用工作台测试');
  await poll(() => evaluate(`!!document.querySelector('${workspaceRoot} [data-row-key="app-created"]')`), 'application catalog restored after reload');
  await clickText(workspaceRoot + ' [data-row-key="app-created"] button', '查看');
  await clickText(detail + ' [role=tab]', '表单管理');
  await clickText(detail + ' [data-row-key="design-form-1"] button', '设计表单');
  await poll(() => evaluate(`!!document.querySelector('${root} .sp-form-designer')`), 'bound page directly restores its designer after reload');
  await clickReady(`${root} [data-design-node="${firstControl}"]`);
  await poll(() => evaluate(`!!document.querySelector('${root} .sp-form-designer-properties[data-component-id="${firstControl}"] #design_property_fieldLabelLocalization')`), 'reloaded selected control properties ready');
  await fill(property('fieldLabelLocalization'), '尚未发布的新草稿');
  await save();
  await action('历史');
  const historyDrawer = '.app-form-release-history.ant-drawer-open';
  const cancelledIntent = [...fixture.publication.intents.values()].find(item => item.status === 'CANCELLED');
  await clickReady(historyDrawer + ` [data-row-key="${cancelledIntent.id}"] .ant-checkbox-input`);
  await poll(() => evaluate(`[...document.querySelectorAll('${historyDrawer} button')]
    .find(button=>button.textContent.replaceAll(' ','')==='继续发布')?.disabled===true`), 'cancelled history cannot be resumed');
  await clickReady(historyDrawer + ` [data-row-key="${cancelledIntent.id}"] .ant-checkbox-input`);
  await clickReady(historyDrawer + ` [data-row-key="${interrupted.id}"] .ant-checkbox-input`);
  await clickText(historyDrawer + ' button', '继续发布');
  await poll(() => interrupted.status === 'ACTIVE', 'server history resumes the original target');
  await poll(() => evaluate(`!!document.querySelector('${historyDrawer} .ant-alert-success')`), 'recovered publication displayed');
  await poll(() => evaluate(`document.querySelector('${historyDrawer} .ant-table-thead')?.textContent.includes('表单版本')
    && document.querySelector('${historyDrawer} .ant-table-tbody')?.textContent.includes('已启用')`), 'publication history uses localized schema fields and statuses');
  await poll(() => evaluate(`[...document.querySelectorAll('${historyDrawer} button')]
    .find(button=>button.textContent.replaceAll(' ','')==='继续发布')?.disabled===true`), 'an active publication cannot be resumed again');
  if (process.env.MF_SMOKE_RELEASE_HISTORY_SCREENSHOT) {
    await poll(() => evaluate(`!document.getAnimations().some(animation=>animation.playState==='running'
      && animation.effect?.target?.closest('.app-form-release-history'))`), 'history drawer finishes its transition');
    const screenshot = await send('Page.captureScreenshot', {format: 'png'});
    await writeFile(process.env.MF_SMOKE_RELEASE_HISTORY_SCREENSHOT, Buffer.from(screenshot.data, 'base64'));
  }
  assert.equal(fixture.publication.versions.get('design-form-1').length, 2, 'resume must not freeze the newer draft');
  const publishedVersion = fixture.publication.versions.get('design-form-1').find(item => item.version === 2);
  assert.equal(publishedVersion.document.fields.find(item => item.fieldId === textField.fieldId).label, '第二版字段');
  assert.equal(fixture.drafts.get('design-form-1').document.fields.find(item => item.fieldId === textField.fieldId).label, '尚未发布的新草稿');
  assert.equal([...fixture.publication.intents.values()].filter(item => item.status === 'RETIRED').length, 1);
  await clickText(historyDrawer + ' button', '查看数据');
  await poll(() => evaluate(`document.querySelector('${dataDrawer} .ant-table-thead')?.textContent.includes('第二版字段')`), 'history opens the recovered published schema');
  await clickReady(dataDrawer + ' .ant-drawer-close');
  fixture.publication.interruptBeforeData();
  await action('发布');
  await poll(() => evaluate(`!!document.querySelector('${publicationModal} #app-form-publication-page')`), 'new publication selector ready');
  await evaluate(`document.querySelector('${publicationModal} #app-form-publication-page').closest('.ant-select').dispatchEvent(new MouseEvent('mousedown',{bubbles:true}))`);
  await clickText('.ant-select-dropdown:not(.ant-select-dropdown-hidden) .ant-select-item-option', '客户');
  await clickText(publicationModal + ' .ant-modal-footer button', '发布');
  await poll(() => evaluate(`!!document.querySelector('${publicationModal} .ant-alert-error')`), 'cancellable publication saved');
  const toCancel = [...fixture.publication.intents.values()].find(item => item.status === 'DATA_PREPARING');
  assert.equal(toCancel.formVersion, 3);
  await clickText(publicationModal + ' .ant-modal-footer button', '关闭');
  await action('历史');
  await clickReady(historyDrawer + ` [data-row-key="${toCancel.id}"] .ant-checkbox-input`);
  await clickText(historyDrawer + ' button', '取消本次发布');
  await poll(() => evaluate(`document.querySelector('${historyDrawer} .ant-alert-info')?.textContent.includes('已取消')`), 'authorized cancellation confirmed');
  assert.equal(toCancel.status, 'CANCELLED');
  assert.equal(interrupted.status, 'ACTIVE', 'cancellation preserves the published page');
  assert.equal(fixture.publication.versions.get('design-form-1').length, 3, 'cancellation never freezes another version');
  await poll(() => evaluate(`[...document.querySelectorAll('${historyDrawer} button')]
    .find(button=>button.textContent.replaceAll(' ','')==='取消本次发布')?.disabled===true`), 'confirmed cancellation is not offered again');
  const cancellationWrites = fixture.publication.writes.length;
  await new Promise(resolve => setTimeout(resolve, 3300));
  assert.equal(fixture.publication.writes.length, cancellationWrites, 'history stops polling after cancellation');
  await clickReady(historyDrawer + ' .ant-drawer-close');
  fixture.publication.blockNextPublication();
  await action('发布');
  await clickText(publicationModal + ' .ant-modal-footer button', '重试本次发布');
  await poll(() => evaluate(`document.querySelector('${publicationModal} .ant-alert-info')?.textContent.includes('已取消')`), 'the old dialog confirms the cancellation from history');
  await clickText(publicationModal + ' .ant-modal-footer button', '发布');
  await poll(() => evaluate(`document.querySelector('${publicationModal} .app-publication-inspection')?.textContent.includes('9007199254740993')`),
    'publication inspection preserves exact aggregate counts');
  const blockedIntent = [...fixture.publication.intents.values()].find(item => item.errorCode === 'PUBLICATION_DATA_CONFLICT');
  assert.ok(blockedIntent); assert.equal(interrupted.status, 'ACTIVE', 'blocked publication retains the old active page');
  const blockedWrites = fixture.publication.writes.length;
  await new Promise(resolve => setTimeout(resolve, 3300));
  assert.equal(fixture.publication.writes.length, blockedWrites, 'blocked reports stop automatic retries');
  await clickText(publicationModal + ' .ant-modal-footer button', '关闭');
  await action('历史');
  await clickReady(historyDrawer + ` [data-row-key="${blockedIntent.id}"] .ant-checkbox-input`);
  await clickText(historyDrawer + ' button', '查看检查结果');
  await poll(() => evaluate(`document.querySelector('${historyDrawer} .app-publication-inspection')?.textContent.includes('9007199254740993')`),
    'saved report can be read after closing the publication dialog');
  await clickText(historyDrawer + ' .app-publication-inspection button', '查看并修正数据');
  await poll(() => evaluate(`document.querySelector('${dataDrawer} .ant-table-thead')?.textContent.includes('第二版字段')`), 'repair opens the authorized old page');
  await clickReady(dataDrawer + ' .ant-drawer-close');
  await action('历史');
  await clickReady(historyDrawer + ` [data-row-key="${blockedIntent.id}"] .ant-checkbox-input`);
  await clickText(historyDrawer + ' button', '继续发布');
  await poll(() => blockedIntent.status === 'ACTIVE', 'repair retries the original publication intent');
  assert.equal(fixture.publication.versions.get('design-form-1').length, 3, 'retry does not freeze a new version');
  await clickReady(historyDrawer + ' .ant-drawer-close');
  if (process.env.MF_SMOKE_FORM_DESIGNER_SCREENSHOT) {
    const screenshot = await send('Page.captureScreenshot', {format: 'png'});
    await writeFile(process.env.MF_SMOKE_FORM_DESIGNER_SCREENSHOT, Buffer.from(screenshot.data, 'base64'));
  }
  fixture.readonly(true);
  await evaluate(`localStorage.setItem(${JSON.stringify('sp.contextId:' + workspace.tenantId)},'designer-readonly');window.dispatchEvent(new CustomEvent('sp-set-context-id',{detail:{tenantId:${JSON.stringify(workspace.tenantId)},contextId:'designer-readonly'}}));`);
  await poll(() => evaluate(`!!document.querySelector('${workspaceRoot} [data-row-key="app-created"]')`), 'authorization change resets the old design session');
  await clickText(workspaceRoot + ' [data-row-key="app-created"] button', '查看');
  await clickText(detail + ' [role=tab]', '表单管理');
  await clickText(detail + ' [data-row-key="design-form-1"] button', '设计表单');

  await poll(() => evaluate(`!!document.querySelector('${root} .sp-form-designer')`), 'view-only design ready');
  await clickReady(root + ' .sp-form-designer-toolbar button[aria-label="操作"]');
  await poll(() => evaluate(`!!document.querySelector('${actionMenu}')`), 'readonly action menu');
  assert.equal(await evaluate(`[...document.querySelectorAll('${actionMenu} .ant-dropdown-menu-item')].some(b=>['保存','发布'].includes(b.textContent.replaceAll(' ','')))`), false);
  await clickReady(root + ' .app-form-editor-name');
  assert.equal(await evaluate(`[...document.querySelectorAll('${root} .sp-form-designer-palette button')].every(b=>b.disabled)`), true);
  await clickText(root + ' .sp-form-designer .ant-tabs-tab', '数据设计');
  assert.equal(await evaluate(`[...document.querySelectorAll('${root} .sp-form-data-editor button')]
    .filter(b=>['新增字段','编辑字段','添加到当前场景'].includes(b.textContent.replaceAll(' ',''))).every(b=>b.disabled)`), true);
  await clickText(root + ' .sp-form-data-editor .ant-tabs-tab', '索引');
  assert.equal(await evaluate(`[...document.querySelectorAll('${root} .sp-form-data-editor button')]
    .filter(b=>['新增索引','编辑索引','移除索引'].includes(b.textContent.replaceAll(' ',''))).every(b=>b.disabled)`), true);
  await clickText(root + ' .sp-form-designer .ant-tabs-tab', '交互规则');
  assert.equal(await evaluate(`[...document.querySelectorAll('${root} .sp-form-rule-editor button')]
    .filter(b=>['新增规则','编辑规则','移除规则','上移','下移'].includes(b.textContent.replaceAll(' ',''))).every(b=>b.disabled)`), true);
  await action('历史');
  await poll(() => evaluate(`!!document.querySelector('${historyDrawer} [data-row-key="${interrupted.id}"]')`), 'readonly history is discoverable');
  assert.equal(await evaluate(`[...document.querySelectorAll('${historyDrawer} button')].some(button=>button.textContent.replaceAll(' ','')==='继续发布')`), false);
  await clickReady(historyDrawer + ' .ant-drawer-close');
  const readonlyWrites = fixture.writes.length + fixture.publication.writes.length;
  await new Promise(resolve => setTimeout(resolve, 1800));
  assert.equal(fixture.writes.length + fixture.publication.writes.length, readonlyWrites);
  console.log('PASS: application/form creation, real pointer drag, nested scenes, draft recovery/conflicts, publication response-loss and reload recovery, immutable resumed version, published CRUD and readonly/background lifecycle');
}
