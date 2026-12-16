import {afterEach, describe, expect, it, vi} from 'vitest';
import * as apiMethods from '@simplepoint/shared/api/methods';
import {ButtonEvents, type ButtonEventProps} from './ButtonEvents';

vi.mock('@simplepoint/shared/api/methods', async importOriginal => {
  const actual = await importOriginal<typeof import('@simplepoint/shared/api/methods')>();
  return {
    ...actual,
    del: vi.fn(),
  };
});

interface SampleRow {
  id: string;
  name: string;
}

describe('ButtonEvents', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('dispatches add by opening the editor in create mode', () => {
    const openEdit = vi.fn();
    const refresh = vi.fn(async () => {});
    const props: ButtonEventProps<SampleRow> = {
      api: '/api/items',
      selectedRowKeys: [],
      selectedRows: [],
      openEdit,
    };

    ButtonEvents.add(props, refresh);

    expect(openEdit).toHaveBeenCalledTimes(1);
    expect(openEdit).toHaveBeenCalledWith(true, false);
    expect(refresh).not.toHaveBeenCalled();
  });

  it('dispatches edit by opening the editor in edit mode', () => {
    const openEdit = vi.fn();
    const refresh = vi.fn(async () => {});
    const props: ButtonEventProps<SampleRow> = {
      api: '/api/items',
      selectedRowKeys: ['1'],
      selectedRows: [{id: '1', name: 'Row 1'}],
      openEdit,
    };

    ButtonEvents.edit(props, refresh);

    expect(openEdit).toHaveBeenCalledTimes(1);
    expect(openEdit).toHaveBeenCalledWith(true, true);
    expect(refresh).not.toHaveBeenCalled();
  });

  it('dispatches del by stringifying keys, calling api del, and refreshing after completion', async () => {
    const delMock = vi.mocked(apiMethods.del);
    delMock.mockResolvedValueOnce(undefined);
    const openEdit = vi.fn();
    const refresh = vi.fn(async () => {});
    const props: ButtonEventProps<SampleRow> = {
      api: '/api/items',
      selectedRowKeys: [101, '102'],
      selectedRows: [
        {id: '101', name: 'A'},
        {id: '102', name: 'B'},
      ],
      openEdit,
    };

    ButtonEvents.del(props, refresh);

    expect(delMock).toHaveBeenCalledTimes(1);
    expect(delMock).toHaveBeenCalledWith('/api/items', ['101', '102']);
    expect(openEdit).not.toHaveBeenCalled();

    await vi.waitFor(() => {
      expect(refresh).toHaveBeenCalledTimes(1);
    });
  });

  it('handles api event safely without throwing or triggering side effects', () => {
    const openEdit = vi.fn();
    const refresh = vi.fn(async () => {});
    const props: ButtonEventProps<SampleRow> = {
      api: '/api/items',
      selectedRowKeys: ['1'],
      selectedRows: [{id: '1', name: 'Row 1'}],
      openEdit,
    };

    expect(() => ButtonEvents.api(props, refresh)).not.toThrow();
    expect(openEdit).not.toHaveBeenCalled();
    expect(refresh).not.toHaveBeenCalled();
  });
});
