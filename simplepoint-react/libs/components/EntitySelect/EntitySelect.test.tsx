import {fireEvent, screen, waitFor} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import * as apiMethods from '@simplepoint/shared/api/methods';
import type {RawPage} from '@simplepoint/shared/types/request';
import {installTestI18n, renderWithPlatform} from '../__tests__/testUtils';
import EntitySelect, {type EntitySelectSource} from './index';

vi.mock('@simplepoint/shared/api/methods', async importOriginal => {
  const actual = await importOriginal<typeof import('@simplepoint/shared/api/methods')>();
  return {
    ...actual,
    get: vi.fn(),
  };
});

interface UserRow {
  id: string;
  name: string;
}

function makePage(rows: UserRow[], pageNumber = 0, totalPages = 1): RawPage<UserRow> {
  return {
    content: rows,
    page: {
      size: 20,
      number: pageNumber,
      totalElements: rows.length * totalPages,
      totalPages,
    },
  };
}

describe('EntitySelect', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    restoreI18n = installTestI18n();
  });

  afterEach(() => {
    vi.clearAllMocks();
    restoreI18n();
  });

  it('loads options on open, searches with debounce, selects, and clears value', async () => {
    const user = userEvent.setup();
    const search = vi.fn(async (keyword: string) => {
      const all: UserRow[] = [
        {id: 'u-1', name: 'Alice'},
        {id: 'u-2', name: 'Bob'},
      ];
      const filtered = keyword ? all.filter(row => row.name.toLowerCase().includes(keyword.toLowerCase())) : all;
      return makePage(filtered);
    });
    const source: EntitySelectSource = {
      key: 'users',
      debounceMs: 20,
      searchParams: (keyword, page, size) => ({name: keyword, page, size}),
      search,
      option: row => ({value: String(row.id), label: String(row.name)}),
    };
    const onChange = vi.fn();

    const {rerender} = renderWithPlatform(
      <EntitySelect
        endpoint="/api/users"
        ariaLabel="负责人"
        placeholder="请选择负责人"
        source={source}
        value={undefined}
        onChange={onChange}
      />,
    );

    const combobox = screen.getByRole('combobox', {name: '负责人'});
    await user.click(combobox);

    await waitFor(() => {
      expect(screen.getByText('Alice')).toBeInTheDocument();
      expect(screen.getByText('Bob')).toBeInTheDocument();
    });

    // Search filters options via debounced server query
    await user.type(combobox, 'Bob');
    await waitFor(() => {
      expect(search).toHaveBeenCalledWith('Bob', 0, 20, expect.any(AbortSignal), {});
    });
    await waitFor(() => {
      expect(screen.queryByText('Alice')).not.toBeInTheDocument();
      expect(screen.getByText('Bob')).toBeInTheDocument();
    });

    // Select Bob
    await user.click(screen.getByText('Bob'));
    expect(onChange).toHaveBeenCalledWith('u-2', {value: 'u-2', label: 'Bob'});

    // Rerender with controlled value and clear it
    rerender(
      <EntitySelect
        endpoint="/api/users"
        ariaLabel="负责人"
        placeholder="请选择负责人"
        source={source}
        value="u-2"
        onChange={onChange}
      />,
    );

    const clearBtn = document.querySelector<HTMLElement>('.ant-select-clear');
    expect(clearBtn).toBeInTheDocument();
    if (clearBtn) {
      fireEvent.mouseDown(clearBtn);
    }

    await waitFor(() => {
      expect(onChange).toHaveBeenLastCalledWith(undefined, undefined);
    });
  });

  it('hydrates pre-selected values via lookup, surfaces unavailable hints, and retries lookup failures', async () => {
    const user = userEvent.setup();
    let failLookup = true;
    const resolve = vi.fn(async (ids: string[]) => {
      if (failLookup) {
        throw new Error('Lookup failed');
      }
      return ids.filter(id => id === 'u-99').map(id => ({value: id, label: 'Hydrated User'}));
    });
    const source: EntitySelectSource = {
      key: 'hydrate-users',
      debounceMs: 20,
      searchParams: (keyword, page, size) => ({keyword, page, size}),
      search: async () => makePage([]),
      option: row => ({value: String(row.id), label: String(row.name)}),
      resolve,
    };

    const {rerender} = renderWithPlatform(
      <EntitySelect
        endpoint="/api/users"
        ariaLabel="审核人"
        source={source}
        value="u-99"
        onChange={vi.fn()}
      />,
    );

    await waitFor(() => {
      expect(screen.getByRole('alert')).toHaveTextContent('已选项加载失败，原值已保留');
    });

    // Retry lookup recovers and displays hydrated label
    failLookup = false;
    await user.click(screen.getByRole('button', {name: /重\s*试/}));

    await waitFor(() => {
      expect(screen.getByText('Hydrated User')).toBeInTheDocument();
    });

    // Value missing from server resolution shows unavailable warning hint
    rerender(
      <EntitySelect
        endpoint="/api/users"
        ariaLabel="审核人"
        source={source}
        value="u-deleted"
        onChange={vi.fn()}
      />,
    );

    await waitFor(() => {
      expect(screen.getByRole('status')).toHaveTextContent(
        '部分已选项已删除或无权访问，原值已保留，请重新选择',
      );
    });
  });

  it('loads next pages, handles browse errors with retry, and respects disabled state', async () => {
    const user = userEvent.setup();
    const getMock = vi.mocked(apiMethods.get);

    // Disabled select does not fetch
    const {unmount} = renderWithPlatform(
      <EntitySelect endpoint="/api/depts" ariaLabel="部门" disabled defaultOpen onChange={vi.fn()} />,
    );
    expect(screen.getByRole('combobox', {name: '部门'})).toBeDisabled();
    expect(getMock).not.toHaveBeenCalled();
    unmount();

    // Enabled mount with initial error -> retry -> page 0 -> load more -> page 1
    getMock
      .mockRejectedValueOnce(new Error('Directory unavailable'))
      .mockResolvedValueOnce(makePage([{id: 'd-1', name: '研发部'}], 0, 2))
      .mockResolvedValueOnce(makePage([{id: 'd-2', name: '产品部'}], 1, 2));

    renderWithPlatform(
      <EntitySelect endpoint="/api/depts" ariaLabel="部门" defaultOpen onChange={vi.fn()} />,
    );

    await waitFor(() => {
      expect(screen.getByRole('button', {name: /重\s*试/})).toBeInTheDocument();
    });

    await user.click(screen.getByRole('button', {name: /重\s*试/}));
    await waitFor(() => {
      expect(screen.getByText('研发部')).toBeInTheDocument();
    });

    await user.click(screen.getByRole('button', {name: '加载更多'}));
    await waitFor(() => {
      expect(screen.getByText('产品部')).toBeInTheDocument();
    });
  });

  it('supports inline list presentation with keyboard navigation and option selection', async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    const source: EntitySelectSource = {
      key: 'inline-roles',
      debounceMs: 20,
      searchParams: (keyword, page, size) => ({keyword, page, size}),
      search: async () =>
        makePage([
          {id: 'r-1', name: '系统管理员'},
          {id: 'r-2', name: '审计员'},
          {id: 'r-3', name: '普通成员'},
        ]),
      option: row => ({value: String(row.id), label: String(row.name)}),
    };

    renderWithPlatform(
      <EntitySelect
        endpoint="/api/roles"
        presentation="list"
        ariaLabel="角色列表"
        placeholder="搜索角色"
        source={source}
        value="r-1"
        onChange={onChange}
      />,
    );

    const listbox = screen.getByRole('listbox', {name: '角色列表'});
    await waitFor(() => {
      expect(listbox.querySelectorAll('[role="option"]')).toHaveLength(3);
    });

    const searchInput = screen.getByPlaceholderText('搜索角色');
    fireEvent.keyDown(searchInput, {key: 'ArrowDown'});
    const options = screen.getAllByRole('option');
    expect(options[0]).toHaveFocus();
    expect(options[0]).toHaveAttribute('aria-selected', 'true');

    fireEvent.keyDown(listbox, {key: 'ArrowDown'});
    expect(options[1]).toHaveFocus();

    fireEvent.keyDown(listbox, {key: 'End'});
    expect(options[2]).toHaveFocus();

    fireEvent.keyDown(listbox, {key: 'Home'});
    expect(options[0]).toHaveFocus();

    await user.click(options[1]);
    expect(onChange).toHaveBeenCalledWith('r-2', {value: 'r-2', label: '审计员'});
  });

  it('supports multiple selection mode, custom renderers, and minSearchLength searchHint', async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    const search = vi.fn(async (keyword: string) =>
      makePage(
        [
          {id: 'u-1', name: 'Alice'},
          {id: 'u-2', name: 'Alex'},
        ].filter(item => item.name.toLowerCase().includes(keyword.toLowerCase())),
      ),
    );
    const source: EntitySelectSource = {
      key: 'multi-users',
      debounceMs: 20,
      minSearchLength: 2,
      searchParams: (keyword, page, size) => ({keyword, page, size}),
      search,
      option: row => ({value: String(row.id), label: String(row.name)}),
    };

    renderWithPlatform(
      <EntitySelect
        endpoint="/api/users"
        multiple
        ariaLabel="参与人"
        searchHint="请输入至少 2 个字符开始搜索"
        source={source}
        value={[]}
        renderOption={option => <span data-testid={`opt-${option.value}`}>成员: {option.label}</span>}
        renderSelected={option => <span>已选:{option.label}</span>}
        onChange={onChange}
      />,
    );

    const combobox = screen.getByRole('combobox', {name: '参与人'});
    await user.click(combobox);

    // Below minSearchLength shows searchHint and does not fetch
    await waitFor(() => {
      expect(screen.getByText('请输入至少 2 个字符开始搜索')).toBeInTheDocument();
    });
    expect(search).not.toHaveBeenCalled();

    // Typing >= 2 characters fetches matching options and renders custom option renderer
    await user.type(combobox, 'Al');
    await waitFor(() => {
      expect(screen.getByTestId('opt-u-1')).toHaveTextContent('成员: Alice');
      expect(screen.getByTestId('opt-u-2')).toHaveTextContent('成员: Alex');
    });

    await user.click(screen.getByTestId('opt-u-1'));
    expect(onChange).toHaveBeenCalledWith(['u-1']);
  });
});
