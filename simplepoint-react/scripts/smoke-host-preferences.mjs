import assert from 'node:assert/strict';

export async function smokeHostPreferences({clickMenu, clickReady, clickText, fill, poll, evaluate, send, chooseFile, fixture}) {
  const root = '.nb-tab-panel-active';
  await clickMenu('首页');
  await evaluate("location.hash='#/profile'");
  await poll(() => evaluate("!!document.querySelector('" + root + " .sp-settings-nav-links')"), 'profile navigation');
  await clickText(root + ' .sp-settings-nav-links button', '关于我');
  const form = root + ' .profile-detail-form', save = root + ' .profile-detail-actions button';
  await poll(() => evaluate("!!document.querySelector('" + form + " input#root_nickname')"), 'platform personal-profile form');
  assert.equal(await evaluate("!!document.querySelector('" + form + "').classList.contains('rjsf')"), true);
  assert.equal(await evaluate("document.querySelectorAll('" + root + " .sp-settings-main .ant-card').length"), 0);
  assert.equal(await evaluate("document.querySelector('" + save + "').disabled"), true);
  const initialBirthday = fixture.profile().birthdate;
  await fill(form + ' input#root_nickname', 'Unsaved profile draft');
  await fill(form + ' input#root_name', '真实姓名测试');
  const file = root + ' .oss-image-upload input[type=file]';
  fixture.failUpload(413);
  const beforeFail = fixture.pictureSaves.length;
  await chooseFile(file, 1024, 'image/png', 'avatar.png');
  await poll(() => evaluate("document.querySelector('" + root + " .oss-image-upload [role=alert]')?.textContent.includes('服务端上传大小限制')"), 'avatar upload failure remains visible');
  assert.equal(fixture.pictureSaves.length, beforeFail);
  fixture.failUpload(200); fixture.failSave(500);
  await chooseFile(file, 1024, 'image/png', 'avatar.png');
  await poll(() => evaluate("document.querySelector('" + root + " .oss-image-upload [role=alert]')?.textContent.includes('头像资料保存失败')"), 'field-only avatar persistence failure');
  assert.deepEqual(fixture.pictureSaves.at(-1), {picture: '/common/object-storage/images/smoke-upload'});
  fixture.failSave(200);
  const beforeRetry = fixture.pictureSaves.length;
  await chooseFile(file, 1024, 'image/png', 'avatar.png');
  await poll(() => fixture.pictureSaves.length === beforeRetry + 1 && evaluate("!!document.querySelector('" + root + " .oss-image-upload img[src=\"/common/object-storage/images/smoke-upload\"]') && !document.querySelector('" + root + " .oss-image-upload .ant-btn-loading') && !document.querySelector('" + form + " input#root_nickname').disabled"), 'avatar succeeds without losing a dirty draft');
  assert.equal(await evaluate("document.querySelector('" + form + " input#root_nickname').value"), 'Unsaved profile draft');
  assert.notEqual(fixture.profile().nickname, 'Unsaved profile draft');
  assert.equal(await evaluate("document.querySelector('" + form + " input#root_name').value"), '真实姓名测试');
  assert.notEqual(fixture.profile().name, '真实姓名测试', 'avatar-only persistence must not save a name draft');
  fixture.delay = 250;
  let before = fixture.profileSaves.length;
  await evaluate("(() => {const button=document.querySelector('" + save + "');button.click();button.click();})()");
  await poll(() => fixture.profileSaves.length === before + 1, 'profile same-frame single flight');
  assert.equal(await evaluate("document.querySelector('" + form + " input#root_nickname').disabled"), true);
  await poll(() => evaluate("document.querySelector('" + save + "').disabled && !document.querySelector('" + form + " input#root_nickname').disabled"), 'saved form is clean');
  assert.equal(fixture.profileSaves.length, before + 1);
  assert.equal(fixture.profileSaves.at(-1).name, '真实姓名测试', 'explicit full name is persisted with the profile');
  assert.equal(fixture.profileSaves.at(-1).birthdate, initialBirthday, 'unchanged picker retains the original instant');
  for (const field of ['gender', 'locale', 'zoneinfo']) assert.equal(fixture.profileSaves.at(-1)[field], fixture.profile()[field]);
  await fill(form + ' input#root_nickname', ''); before = fixture.profileSaves.length;
  await clickReady(save);
  await poll(() => evaluate("!!document.querySelector('" + form + " .ant-form-item-has-error')"), 'required nickname is validated inline');
  assert.equal(fixture.profileSaves.length, before);
  await fill(form + ' input#root_nickname', fixture.profile().nickname);
  await poll(() => evaluate("document.querySelector('" + save + "').disabled"), 'reverting the draft clears dirty state');
  if (fixture.profile().birthdate) {
    await evaluate("document.querySelector('" + form + " input#root_birthdate').closest('.ant-picker').querySelector('.ant-picker-clear').click()");
    await poll(() => evaluate("!document.querySelector('" + save + "').disabled"), 'clearing an optional date is an explicit dirty edit');
    await clickReady(save);
    await poll(() => fixture.profile().birthdate === null && evaluate("document.querySelector('" + save + "').disabled"), 'empty date passes validation and persists null');
  }
  await clickText(root + ' .sp-settings-nav-links button', '账户安全');
  const passwordForm = root + ' .profile-password-form';
  await poll(() => evaluate("!!document.querySelector('" + passwordForm + " input#root_currentPassword')"), 'platform password form');
  assert.equal(await evaluate("document.querySelector('" + passwordForm + " input#root_currentPassword').autocomplete"), 'current-password');
  assert.equal(await evaluate("document.querySelector('" + passwordForm + " input#root_newPassword').autocomplete"), 'new-password');
  await fill(passwordForm + ' input#root_currentPassword', 'old-test-password');
  await fill(passwordForm + ' input#root_newPassword', 'new-test-password');
  await fill(passwordForm + ' input#root_confirmPassword', 'mismatched-password');
  const passwordAction = root + ' .profile-content-group:last-child .sp-table-button';
  before = fixture.passwordSaves.length;
  await clickReady(passwordAction);
  await poll(() => evaluate("document.querySelector('" + passwordForm + "').textContent.includes('两次输入的密码不一致')"), 'password mismatch is inline');
  assert.equal(fixture.passwordSaves.length, before);
  await fill(passwordForm + ' input#root_confirmPassword', 'new-test-password');
  await evaluate("(() => {const button=document.querySelector('" + passwordAction + "');button.click();button.click();})()");
  await poll(() => fixture.passwordSaves.length === before + 1, 'password mutation single flight');
  await poll(() => evaluate("document.querySelector('" + passwordForm + " input#root_currentPassword').value==='' && !document.querySelector('" + passwordAction + "').disabled"), 'passwords are cleared only after success');
  assert.equal(fixture.passwordSaves.length, before + 1); fixture.delay = 0;
  await clickText(root + ' .sp-settings-nav-links button', '关于我');
  const draftInput = form + ' input#root_nickname';
  await poll(() => evaluate(`!!document.querySelector(${JSON.stringify(draftInput)})`), 'open profile editor');
  await fill(draftInput, 'Retained appearance draft');
  await evaluate("location.hash='#/settings'");
  const settings = root + ' .settings-page';
  const choosePreset = preset => clickReady(settings + ` label:has(input[type=radio][value="${preset}"])`);
  const hasTheme = (preset, mode) => evaluate(`document.documentElement.dataset.preset === ${JSON.stringify(preset)}
    && document.documentElement.dataset.theme === ${JSON.stringify(mode)}
    && !!document.querySelector(${JSON.stringify('.nb-root.theme-' + mode)})`);
  const saved = () => JSON.parse(fixture.appearance() ?? 'null');
  await poll(() => evaluate(`!!document.querySelector('${settings} #root_mode')`), 'platform appearance form');
  assert.match(await evaluate(`document.querySelector('${settings} .ant-descriptions').textContent`), /Ant Design 6\./);
  const choose = async (id, label) => {
    await evaluate(`document.querySelector('${settings} #${id}').closest('.ant-select').dispatchEvent(new MouseEvent('mousedown',{bubbles:true}))`);
    await clickText('.ant-select-dropdown:not(.ant-select-dropdown-hidden) .ant-select-item-option', label);
  };
  await choosePreset('google');
  await poll(() => hasTheme('google', 'light'), 'apply Google style across the host');
  await clickReady('.nb-workspace-tools button[aria-expanded]');
  await poll(() => evaluate("!!document.querySelector('.nb-workspace-extra-tools button[data-action=toggle-size]')?.offsetWidth"),
    'secondary display tools remain accessible');
  await clickReady('.nb-workspace-tools button[aria-expanded]');
  for (const width of [768, 320, 390]) {
    await send('Emulation.setDeviceMetricsOverride', {width, height: 844, deviceScaleFactor: 1, mobile: false});
    await poll(() => evaluate(`(() => {
      const search = document.querySelector('.nb-search-bar'), bounds = search.getBoundingClientRect();
      return bounds.width >= 32 && search.contains(document.elementFromPoint(bounds.x+bounds.width/2,bounds.y+bounds.height/2))
        && document.documentElement.scrollWidth <= innerWidth;
    })()`), 'search remains operable at ' + width + 'px');
  }
  await poll(() => evaluate("document.querySelector('.nb-content-wrapper').getBoundingClientRect().width >= innerWidth-16"),
    'phone workspace uses full page width with navigation closed');
  await clickReady('.nb-menu-toggle');
  await poll(() => evaluate("!!document.querySelector('.nb-navigation-drawer .nb-sider-menu .ant-menu-item')?.offsetWidth"),
    'mobile navigation opens the authorized menu');
  await clickReady('.nb-navigation-drawer .ant-drawer-close');
  await clickReady('.nb-search-bar');
  await poll(() => evaluate("!!document.querySelector('.ant-modal input')?.offsetWidth"), 'phone search opens the menu search dialog');
  const optionCount = await evaluate("document.querySelectorAll('.nb-menu-search [role=option]').length");
  assert.ok(optionCount > 0 && optionCount <= 50);
  await poll(() => evaluate("document.activeElement === document.querySelector('.nb-menu-search input')"),
    'opened search focuses the query');
  const beforeComposition = await evaluate("location.hash");
  await evaluate(`(() => {
    const input = document.querySelector('.nb-menu-search input');
    for (const key of ['ArrowDown', 'Enter']) {
      input.dispatchEvent(new KeyboardEvent('keydown', {key, bubbles: true, isComposing: true}));
    }
  })()`);
  assert.ok(await evaluate(`location.hash === ${JSON.stringify(beforeComposition)}
    && document.querySelector('.nb-menu-search [aria-selected=true]')?.getAttribute('data-idx') === '0'
    && document.querySelector('.nb-menu-search input')?.offsetWidth > 0`), 'IME confirmation keeps the search open');
  for (let i = 0; i <= optionCount; i++) {
    await send('Input.dispatchKeyEvent', {type: 'keyDown', key: 'ArrowDown', code: 'ArrowDown', windowsVirtualKeyCode: 40});
    await send('Input.dispatchKeyEvent', {type: 'keyUp', key: 'ArrowDown', code: 'ArrowDown', windowsVirtualKeyCode: 40});
  }
  await poll(() => evaluate(`(() => {
    const modal = document.querySelector('.nb-menu-search');
    const selected = modal.querySelector('[role=option][aria-selected=true]');
    return selected?.id === modal.querySelector('input').getAttribute('aria-activedescendant')
      && selected?.getAttribute('data-idx') === String(${optionCount - 1});
  })()`), 'keyboard selection stays on the final displayed search result');

  await send('Input.dispatchKeyEvent', {type: 'keyDown', key: 'Escape', code: 'Escape', windowsVirtualKeyCode: 27});
  await send('Input.dispatchKeyEvent', {type: 'keyUp', key: 'Escape', code: 'Escape', windowsVirtualKeyCode: 27});
  await send('Emulation.setDeviceMetricsOverride', {width: 1440, height: 900, deviceScaleFactor: 1, mobile: false});
  await poll(() => evaluate(`(() => {
    const search = document.querySelector('.nb-search-bar').getBoundingClientRect();
    const label = document.querySelector('.nb-search-bar-placeholder');
    return search.width <= 440 && search.height <= 40 && label.clientWidth > 0 && label.scrollWidth <= label.clientWidth;
  })()`), 'desktop menu search stays compact with its full label visible');
  await choose('root_size', '大');
  await poll(() => saved()?.preset === 'google' && saved().size === 'large', 'persist style and independent density');
  await evaluate("location.hash='#/profile'");
  await poll(() => evaluate(`document.querySelector('${draftInput}')?.value === 'Retained appearance draft'`),
    'restyling keeps an opened editor and its unsaved changes');
  await clickReady('button[data-action="toggle-theme"]');
  await poll(() => hasTheme('google', 'dark'), 'top bar shares theme mode with settings');
  assert.equal(await evaluate(`document.querySelector('${draftInput}').value`), 'Retained appearance draft');
  await evaluate("location.hash='#/settings'");
  await poll(() => evaluate(`!!document.querySelector('${settings} #root_mode')`), 'return to retained settings');
  await poll(() => saved()?.mode === 'dark', 'quick switch reaches the account');
  fixture.failAppearanceOnce();
  await choose('root_mode', '跟随系统');
  await send('Emulation.setEmulatedMedia', {features: [{name: 'prefers-color-scheme', value: 'dark'}]});
  await poll(() => hasTheme('google', 'dark'), 'Google navigation and workspace follow system dark');
  await send('Emulation.setEmulatedMedia', {features: [{name: 'prefers-color-scheme', value: 'light'}]});
  await poll(() => hasTheme('google', 'light'), 'system change immediately updates the menu and workspace');
  await clickText(settings + ' [role=alert] button', '重试');
  await poll(() => saved()?.mode === 'system', 'retry saves the local choice that failed to sync');
  assert.deepEqual(saved(), {preset: 'google', mode: 'system', size: 'large'});
  await evaluate("localStorage.removeItem('sp.preference.v1.smoke.appearance.v1')");
  await send('Page.reload', {ignoreCache: true});
  await poll(() => hasTheme('google', 'light').catch(error => {
    // Chrome may discard the previous execution context between Page.reload and this probe.
    if (error.message.includes('Inspected target navigated or closed')
      || error.message.includes('Execution context was destroyed')) return false;
    throw error;
  }), 'fresh browser load restores the account style');
  await poll(() => evaluate(`document.querySelector('${settings} input[value="google"]')?.checked`), 'settings reflects restored style');
  await clickReady(settings + ' .settings-form:first-child .sp-table-button');
  await poll(() => hasTheme('classic', 'light'), 'reset restores classic in place');
  await poll(() => saved()?.preset === 'classic' && saved().mode === 'light' && saved().size === 'middle',
    'reset persists all three defaults');
  await choose('root_language', 'English');
  await poll(() => evaluate("document.querySelector('" + root + " .settings-page').textContent.includes('Appearance')"), 'real language changes immediately');
  await clickReady(root + ' .settings-form:nth-of-type(2) .sp-table-button');
  await poll(() => evaluate("document.querySelector('" + root + " .settings-page').textContent.includes('外观')"), 'language reset uses the actual provider');
  console.log('PASS: profile SForm validation/dates/preferences; field-only avatar with dirty draft; profile/password single flight; real settings and live theme preview');
}
