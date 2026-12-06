import assert from 'node:assert/strict';

export async function smokeWorkspacePreference({send, evaluate, poll, clickReady, clickText, origin, setUser, appearance}) {
  const active = id => poll(() => evaluate(`localStorage.getItem('sp.tenantId') === ${JSON.stringify(id)} && !!document.querySelector('.nb-tab-panel-active .sp-home-eyebrow') && document.querySelector('.nb-tenant-switcher')?.textContent.includes(${JSON.stringify(id === 'workspace-1' ? 'Workspace001' : '平台')})`), 'active workspace ' + id);
  const logout = async () => {
    await poll(async () => {
      if (await evaluate(`[...document.querySelectorAll('.ant-menu-submenu-popup .ant-menu-item')]
        .some(item => item.getClientRects().length && item.textContent.trim() === '退出登录')`)) return true;
      // Workspace restoration may replace the header while the hover-open delay is running.
      const point = await evaluate(`(() => {
        const el = document.querySelector('.nb-header-user');
        if (!el) return;
        const r = el.getBoundingClientRect(), x = r.x + r.width / 2, y = r.y + r.height / 2;
        return el.contains(document.elementFromPoint(x, y)) ? {x, y} : undefined;
      })()`);
      if (point) {
        await send('Input.dispatchMouseEvent', {type: 'mouseMoved', x: 2, y: 400});
        await send('Input.dispatchMouseEvent', {type: 'mouseMoved', ...point});
        await new Promise(resolve => setTimeout(resolve, 250));
      }
      return false;
    }, 'current account menu opens');
    await clickText('.ant-menu-submenu-popup .ant-menu-item', '退出登录');
    await poll(() => evaluate(`document.body.textContent === 'Logged out'`), 'actual logout form navigation');
  };
  const login = async () => {await send('Page.navigate', {url: origin});};
  const preset = value => poll(() => evaluate(`document.documentElement.dataset.preset === ${JSON.stringify(value)}`),
    'active account preset ' + value);
  await active('__platform__');
  await evaluate("location.hash='#/settings'");
  await clickReady('.nb-tab-panel-active .settings-page label:has(input[value="google"])');
  await poll(() => JSON.parse(appearance() ?? 'null')?.preset === 'google', 'save style for the first account');
  await evaluate("location.hash='#/dashboard'");
  await active('__platform__');
  await clickReady('.nb-tenant-switcher');
  await clickText('.nb-workspace-picker [role="option"]:not(:disabled) .sp-tenant-name', 'Workspace001');
  await active('workspace-1');
  await preset('google');
  await poll(() => evaluate(`JSON.parse(localStorage.getItem('sp.preference.workspace.v1'))?.smoke === 'workspace-1'`), 'choice saved');
  await logout();
  await evaluate("localStorage.removeItem('sp.preference.v1.smoke.appearance.v1')");
  await login(); await active('workspace-1');
  await preset('google');
  await poll(() => evaluate(`document.querySelector('.nb-tenant-switcher').textContent.includes('Workspace001')`), 'restored workspace label');
  await logout(); setUser('another-account'); await login(); await active('__platform__');
  await preset('classic');
  assert.equal(appearance(), undefined);
  await logout(); setUser('smoke'); await login(); await active('workspace-1');
  await preset('google');
  console.log('PASS: workspace switch, real logout POST/navigation, next-login restoration and separate-account isolation');
}
