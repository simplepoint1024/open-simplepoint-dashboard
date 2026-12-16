import {describe, expect, it, vi} from 'vitest';
import {ButtonDisabledRules} from './ButtonDisabledRules';
import type {ButtonEventProps} from './ButtonEvents';

interface SampleRow {
  id: string;
  name: string;
}

function makeProps(selectedCount: number): ButtonEventProps<SampleRow> {
  const rows: SampleRow[] = Array.from({length: selectedCount}, (_, index) => ({
    id: `row-${index + 1}`,
    name: `Item ${index + 1}`,
  }));
  return {
    api: '/api/items',
    selectedRowKeys: rows.map(row => row.id),
    selectedRows: rows,
    openEdit: vi.fn(),
  };
}

describe('ButtonDisabledRules', () => {
  it('enables add only when zero rows are selected', () => {
    expect(ButtonDisabledRules.add(makeProps(0))).toBe(false);
    expect(ButtonDisabledRules.add(makeProps(1))).toBe(true);
    expect(ButtonDisabledRules.add(makeProps(3))).toBe(true);
  });

  it('enables edit only when exactly one row is selected', () => {
    expect(ButtonDisabledRules.edit(makeProps(0))).toBe(true);
    expect(ButtonDisabledRules.edit(makeProps(1))).toBe(false);
    expect(ButtonDisabledRules.edit(makeProps(2))).toBe(true);
  });

  it('enables del when one or more rows are selected', () => {
    expect(ButtonDisabledRules.del(makeProps(0))).toBe(true);
    expect(ButtonDisabledRules.del(makeProps(1))).toBe(false);
    expect(ButtonDisabledRules.del(makeProps(4))).toBe(false);
  });
});
