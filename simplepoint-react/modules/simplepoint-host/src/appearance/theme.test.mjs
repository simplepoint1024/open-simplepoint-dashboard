import assert from 'node:assert/strict';
import test from 'node:test';
import {createElement} from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import {ConfigProvider, theme} from 'antd';
import {applyAppearanceSurfaces, materialPalette, previewPalette} from './palette.ts';
import {createAppearanceTheme} from './theme.ts';

function luminance(hex) {
  const [red, green, blue] = hex.slice(1).match(/../g).map(pair => parseInt(pair, 16) / 255)
    .map(channel => channel <= 0.04045 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4);
  return 0.2126 * red + 0.7152 * green + 0.0722 * blue;
}

for (const mode of ['light', 'dark']) {
  test(`Google ${mode} uses the same accessible roles in the picker and live Ant components`, () => {
    const config = createAppearanceTheme('google', mode);
    const roles = materialPalette[mode];
    function Probe() {
      const {token} = theme.useToken();
      assert.equal(token.colorPrimary, previewPalette('google', mode).primary);
      assert.equal(token.colorBgContainer, roles.surface);
      assert.equal(token.colorBgLayout, roles.workspace);
      assert.equal(token.colorText, roles.onSurface);
      assert.equal(token.colorError, roles.error);
      assert.equal(token.boxShadowTertiary, roles.elevation.surface);
      assert.equal(token.boxShadowSecondary, roles.elevation.raised);
      assert.equal(token.boxShadow, roles.elevation.dialog);
      return null;
    }
    renderToStaticMarkup(createElement(ConfigProvider, {theme: config}, createElement(Probe)));
    const css = new Map();
    applyAppearanceSurfaces({style: {setProperty: (key, value) => css.set(key, value)}}, 'google', mode);
    assert.equal(css.get('--sp-popover-shadow'), roles.elevation.popover);
    assert.equal(config.components.Table.headerBg, css.get('--sp-surface'));
    assert.equal(config.components.Select.optionSelectedBg, css.get('--sp-selected'));
    assert.equal(config.components.Select.optionSelectedColor, css.get('--sp-on-selected'));
    assert.equal(config.components.Select.optionActiveBg, css.get('--sp-surface-container-high'));
    assert.equal(config.components.Modal.contentBg, css.get('--sp-surface-container'));
    for (const [text, background] of [
      [roles.onSurface, roles.surface], [roles.onSurfaceVariant, roles.workspace],
      [roles.onSurfaceVariant, roles.surfaceContainer], [roles.onSurfaceVariant, roles.surfaceContainerHigh],
      [roles.onSelected, roles.selected], [roles.primary, roles.selected],
      [config.components.Button.primaryColor, roles.primary], [roles.onPrimary, roles.primaryHover],
      [roles.onPrimary, roles.primaryPressed], [config.components.Button.dangerColor, roles.error],
    ]) {
      const a = luminance(text), b = luminance(background);
      assert.ok((Math.max(a, b) + .05) / (Math.min(a, b) + .05) >= 4.5, `${text} on ${background}`);
    }
    assert.equal(config.components.Table.cellPaddingBlockSM, createAppearanceTheme('classic', mode).components.Table.cellPaddingBlockSM);
  });
}
