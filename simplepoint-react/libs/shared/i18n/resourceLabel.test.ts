import {describe, expect, it, vi} from 'vitest';
import {resolveResourceLabel} from './resourceLabel.ts';

describe('resolveResourceLabel', () => {
  it('returns fallback when value is null, undefined, or empty', () => {
    const t = vi.fn((_key: string, fallback: string) => fallback);
    expect(resolveResourceLabel(null, 'Default', t)).toBe('Default');
    expect(resolveResourceLabel(undefined, 'Default', t)).toBe('Default');
    expect(resolveResourceLabel('', 'Default', t)).toBe('Default');
    expect(t).not.toHaveBeenCalled();
  });

  it('returns literal resource labels directly without invoking translator', () => {
    const t = vi.fn((_key: string, fallback: string) => fallback);
    expect(resolveResourceLabel('Customer Orders', 'Default', t)).toBe('Customer Orders');
    expect(t).not.toHaveBeenCalled();
  });

  it('translates i18n-prefixed aliases and falls back when key is untranslated or still prefixed', () => {
    expect(resolveResourceLabel('i18n:menu.orders', 'Orders', () => '订单管理')).toBe('订单管理');
    expect(resolveResourceLabel('i18n:menu.missing', 'Fallback', key => key)).toBe('Fallback');
    expect(resolveResourceLabel('i18n:menu.nested', 'Fallback', () => 'i18n:menu.other')).toBe('Fallback');
  });
});
