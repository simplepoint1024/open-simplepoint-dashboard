import assert from 'node:assert/strict';

/** Exercise actual pointer geometry, not synthetic change events. No design document mutation. */
export async function smokeFormInspectors({root, clickReady, clickText, poll, evaluate, send}) {
  const size = selector => evaluate(`document.querySelector('${selector}')?.getBoundingClientRect().width ?? 0`);
  const drag = async (selector, delta) => {
    await poll(() => evaluate("!document.getAnimations().some(a=>a.playState==='running'&&a.effect?.getTiming().iterations!==Infinity)"), 'settled drag target');
    const p = await evaluate(`(() => {const r=document.querySelector('${selector}').getBoundingClientRect();return{x:r.left+r.width/2,y:r.top+Math.min(r.height/2,100)};})()`);
    await send('Input.dispatchMouseEvent', {type:'mouseMoved', ...p});
    await send('Input.dispatchMouseEvent', {type:'mousePressed', button:'left', clickCount:1, ...p});
    for (let i=1;i<=6;i++) await send('Input.dispatchMouseEvent', {type:'mouseMoved', buttons:1, x:p.x+delta*i/6,y:p.y});
    await send('Input.dispatchMouseEvent', {type:'mouseReleased', button:'left', clickCount:1,x:p.x+delta,y:p.y});
    await evaluate('new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve)))');
    await poll(() => evaluate("!document.getAnimations().some(a=>a.playState==='running'&&a.effect?.getTiming().iterations!==Infinity)"), 'settled resized geometry');
  };
  assert.equal(await evaluate(`document.querySelectorAll('${root} .sp-form-designer-palette .sp-form-panel-heading').length`), 0);
  assert.equal(await evaluate(`[...document.querySelectorAll('${root} .sp-form-component-group')].every(g=>g.querySelector('.anticon'))`), true);
  const panel=root+' .sp-resizable-sidebar-panel';
  const before=await size(panel);
  await drag(root+' .ant-splitter-bar-dragger',-90);
  await poll(async () => (await size(panel))>before+60, 'component inspector grows on real pointer drag');
  const expanded=await size(panel), canvas=await size(root+' .sp-form-designer-center');
  await clickReady(root+' .ant-splitter-bar-collapse-bar-end');
  await poll(async () => (await size(panel))<1, 'component inspector collapsed');
  assert.ok((await size(root+' .sp-form-designer-center'))>canvas+expanded-5);
  await clickReady(root+' .ant-splitter-bar-collapse-bar-start');
  await poll(async () => Math.abs((await size(panel))-expanded)<2, 'component inspector restores chosen width');
  await drag(root+' .ant-splitter-bar-dragger',90);
  await clickText(root+' .sp-form-designer-tabs .ant-tabs-tab', '表单设置');
  await poll(() => evaluate(`!!document.querySelector('${root} .sp-form-settings-workspace')`), 'inline form settings workspace visible');
  await clickText(root+' .sp-form-settings-workspace .ant-tabs-tab', '新增与编辑权限');
  await poll(() => evaluate(`document.querySelector('${root} .sp-form-settings-workspace .ant-tabs-tab-active')?.textContent.includes('新增与编辑权限')`), 'field access tab active');
  await clickText(root+' .sp-form-designer-tabs .ant-tabs-tab', '画布设计');
  await poll(() => evaluate(`!!document.querySelector('${root} .sp-form-canvas-scroll')`), 'returns to canvas workspace');
  console.log('PASS: group icons, draggable/collapsible component inspector and inline form settings workspace');
}
