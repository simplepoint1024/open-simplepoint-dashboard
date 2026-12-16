import {fireEvent, screen, waitFor, within} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {installTestI18n, renderWithPlatform} from '../__tests__/testUtils';
import TableActions from '../Table/Actions';
import DataTable, {type ColumnsType} from './index';

vi.mock('@simplepoint/shared/api/methods', async importOriginal => {
  const actual = await importOriginal<typeof import('@simplepoint/shared/api/methods')>();
  return {
    ...actual,
    get: vi.fn(async () => undefined),
    put: vi.fn(async () => undefined),
  };
});

interface TaskRow {
  id: string;
  name: string;
  priority: number;
  createdAt: string;
}

const sampleTasks: TaskRow[] = [
  {id: '1', name: 'Alpha Task', priority: 2, createdAt: '2026-01-01T08:00:00Z'},
  {id: '2', name: 'Gamma Task', priority: 3, createdAt: '2026-01-03T08:00:00Z'},
  {id: '3', name: 'Beta Task', priority: 1, createdAt: '2026-01-02T08:00:00Z'},
];

const baseColumns: ColumnsType<TaskRow> = [
  {key: 'name', title: '任务名称', dataIndex: 'name'},
  {key: 'priority', title: '优先级', dataIndex: 'priority'},
  {key: 'createdAt', title: '创建时间', dataIndex: 'createdAt'},
];

describe('DataTable', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    localStorage.clear();
    restoreI18n = installTestI18n();
  });

  afterEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
    restoreI18n();
  });

  it('renders populated rows with newest-first default ordering vs provided ordering', () => {
    const {rerender} = renderWithPlatform(
      <DataTable<TaskRow>
        rowKey="id"
        columns={baseColumns}
        dataSource={sampleTasks}
        settings={false}
        cards={false}
      />,
    );

    const rowsDefault = screen.getAllByRole('row').slice(1);
    expect(rowsDefault).toHaveLength(3);
    // Default order is newest createdAt descending: Gamma (Jan 3) -> Beta (Jan 2) -> Alpha (Jan 1)
    expect(rowsDefault[0]).toHaveTextContent('Gamma Task');
    expect(rowsDefault[1]).toHaveTextContent('Beta Task');
    expect(rowsDefault[2]).toHaveTextContent('Alpha Task');

    rerender(
      <DataTable<TaskRow>
        rowKey="id"
        columns={baseColumns}
        dataSource={sampleTasks}
        defaultOrder="provided"
        settings={false}
        cards={false}
      />,
    );

    const rowsProvided = screen.getAllByRole('row').slice(1);
    expect(rowsProvided[0]).toHaveTextContent('Alpha Task');
    expect(rowsProvided[1]).toHaveTextContent('Gamma Task');
    expect(rowsProvided[2]).toHaveTextContent('Beta Task');
  });

  it('renders platform empty state and loading spinner state', async () => {
    const onRefresh = vi.fn();
    const {container, rerender} = renderWithPlatform(
      <DataTable<TaskRow>
        rowKey="id"
        columns={baseColumns}
        dataSource={[]}
        refresh={onRefresh}
        settings={false}
        cards={false}
      />,
    );

    expect(screen.getByText('暂无数据')).toBeInTheDocument();
    expect(container.querySelector('.sp-table-empty')).toBeInTheDocument();

    rerender(
      <DataTable<TaskRow>
        rowKey="id"
        columns={baseColumns}
        dataSource={[]}
        loading
        refresh={onRefresh}
        settings={false}
        cards={false}
      />,
    );

    await waitFor(() => {
      expect(container.querySelector('.ant-spin-spinning[aria-busy="true"]')).toBeInTheDocument();
    });
    expect(screen.getByRole('button', {name: /刷\s*新/})).toHaveClass('ant-btn-loading');
  });

  it('exposes standard 50/100/200/500 pagination options, defaults to 50, and paginates rows', async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    const manyRows: TaskRow[] = Array.from({length: 65}, (_, index) => ({
      id: `row-${index + 1}`,
      name: `Task #${index + 1}`,
      priority: index + 1,
      createdAt: '2026-01-01T00:00:00Z',
    }));

    const {container} = renderWithPlatform(
      <DataTable<TaskRow>
        rowKey="id"
        columns={baseColumns}
        dataSource={manyRows}
        defaultOrder="provided"
        onChange={onChange}
        settings={false}
        cards={false}
      />,
    );

    // Default page size is 50 -> 50 visible rows + 1 header row, total shows 65
    expect(screen.getByText('共 65 条')).toBeInTheDocument();
    expect(screen.getByText('Task #1')).toBeInTheDocument();
    expect(screen.getByText('Task #50')).toBeInTheDocument();
    expect(screen.queryByText('Task #51')).not.toBeInTheDocument();

    // Open page size changer and verify 50/100/200/500 options exist
    const sizeChanger = container.querySelector<HTMLElement>('.ant-pagination-options-size-changer');
    expect(sizeChanger).toBeInTheDocument();
    if (sizeChanger) {
      await user.click(sizeChanger);
    }

    await waitFor(() => {
      const options = Array.from(document.querySelectorAll('.ant-select-item-option')).map(el => el.textContent ?? '');
      expect(options.some(text => text.includes('50'))).toBe(true);
      expect(options.some(text => text.includes('100'))).toBe(true);
      expect(options.some(text => text.includes('200'))).toBe(true);
      expect(options.some(text => text.includes('500'))).toBe(true);
    });

    // Navigate to page 2
    const page2 = container.querySelector<HTMLElement>('.ant-pagination-item-2');
    expect(page2).toBeInTheDocument();
    if (page2) {
      await user.click(page2);
    }

    await waitFor(() => {
      expect(screen.getByText('Task #51')).toBeInTheDocument();
      expect(screen.queryByText('Task #1')).not.toBeInTheDocument();
    });
    expect(onChange).toHaveBeenCalled();
  });

  it('supports local sorting, local column filtering, clearing filters, and incomplete snapshot warning', async () => {
    const user = userEvent.setup();

    const {container, rerender} = renderWithPlatform(
      <DataTable<TaskRow>
        rowKey="id"
        columns={baseColumns}
        dataSource={sampleTasks}
        defaultOrder="provided"
        settings={false}
        cards={false}
        query={{
          mode: 'local',
          scope: 'complete',
          fields: {
            name: {type: 'string'},
            priority: {type: 'integer'},
          },
        }}
      />,
    );

    expect(screen.getByText('对已完整加载的数据先筛选和排序，再进行分页。')).toBeInTheDocument();

    // Sort by priority ascending via column header click
    const priorityHeader = screen.getByRole('columnheader', {name: /优先级/});
    await user.click(priorityHeader);

    await waitFor(() => {
      const rows = screen.getAllByRole('row').slice(1);
      expect(rows[0]).toHaveTextContent('Beta Task');
      expect(rows[1]).toHaveTextContent('Alpha Task');
      expect(rows[2]).toHaveTextContent('Gamma Task');
    });

    // Open column filter dropdown on "任务名称"
    const nameHeader = screen.getByRole('columnheader', {name: /任务名称/});
    const filterTrigger = within(nameHeader).getByRole('button');
    await user.click(filterTrigger);

    await waitFor(() => {
      expect(screen.getByText('列筛选：任务名称')).toBeInTheDocument();
    });
    const filterInput = screen.getByRole('textbox');
    await user.type(filterInput, 'Gamma');
    await user.click(screen.getByRole('button', {name: /应\s*用/}));

    await waitFor(() => {
      const rows = screen.getAllByRole('row').slice(1);
      expect(rows).toHaveLength(1);
      expect(rows[0]).toHaveTextContent('Gamma Task');
    });

    // Clear all filters button restores all 3 rows
    const clearBtn = screen.getByRole('button', {name: '清除全部筛选'});
    await user.click(clearBtn);

    await waitFor(() => {
      expect(screen.getAllByRole('row').slice(1)).toHaveLength(3);
    });

    // Incomplete snapshot guard prevents local filtering over a partial server page
    rerender(
      <DataTable<TaskRow>
        rowKey="id"
        columns={baseColumns}
        dataSource={sampleTasks}
        pagination={{total: 100}}
        settings={false}
        cards={false}
        query={{
          mode: 'local',
          scope: 'complete',
          fields: {
            name: {type: 'string'},
          },
        }}
      />,
    );

    expect(screen.getByText('此数据不是完整结果集，请使用服务端查询。')).toBeInTheDocument();
    expect(container.querySelector('.sp-table-empty')).toBeInTheDocument();
  });

  it('invokes rowSelection callbacks on checkbox and row click, honors disabled rows, and wraps actions in RowActionContext', async () => {
    const user = userEvent.setup();
    const onSelectionChange = vi.fn();
    const onRefresh = vi.fn();
    const onEditRow = vi.fn();

    const columnsWithActions: ColumnsType<TaskRow> = [
      ...baseColumns,
      {
        key: 'actions',
        title: '操作',
        render: (_value, row) => (
          <TableActions
            selectedKeys={[row.id]}
            selectedRows={[row]}
            buttons={[{key: 'edit', sort: 0, text: '编辑', onClick: () => onEditRow(row.id)}]}
          />
        ),
      },
    ];

    renderWithPlatform(
      <DataTable<TaskRow>
        rowKey="id"
        columns={columnsWithActions}
        dataSource={sampleTasks}
        defaultOrder="provided"
        refresh={onRefresh}
        toolbarExtra={<span data-testid="extra-slot">自定义工具栏</span>}
        settings={false}
        cards={false}
        rowSelection={{
          onChange: onSelectionChange,
          getCheckboxProps: row => ({disabled: row.id === '3'}),
        }}
      />,
    );

    expect(screen.getByTestId('extra-slot')).toHaveTextContent('自定义工具栏');

    // Refresh toolbar button calls refresh prop
    await user.click(screen.getByRole('button', {name: '刷新'}));
    expect(onRefresh).toHaveBeenCalledTimes(1);

    // Row actions inside key="actions" column automatically receive RowActionContext (text row chrome)
    const editButtons = screen.getAllByRole('button', {name: /编\s*辑/});
    expect(editButtons[0]).toHaveClass('sp-table-row-action', 'ant-btn-text');

    // Clicking an action button inside a row must NOT trigger row selection
    await user.click(editButtons[0]);
    expect(onEditRow).toHaveBeenCalledWith('1');
    expect(onSelectionChange).not.toHaveBeenCalled();

    // Clicking a row cell toggles selection
    fireEvent.click(screen.getByText('Alpha Task'));
    expect(onSelectionChange).toHaveBeenLastCalledWith(
      ['1'],
      [sampleTasks[0]],
      expect.objectContaining({type: 'single'}),
    );

    // Clicking a disabled row does NOT select it
    onSelectionChange.mockClear();
    fireEvent.click(screen.getByText('Beta Task'));
    expect(onSelectionChange).not.toHaveBeenCalled();

    // Clicking checkbox on row 2 selects row 2 along with row 1
    const checkboxes = screen.getAllByRole('checkbox');
    // Index 0 is header select-all, 1 is row 1, 2 is row 2, 3 is row 3 (disabled)
    expect(checkboxes[3]).toBeDisabled();
    await user.click(checkboxes[2]);
    expect(onSelectionChange).toHaveBeenLastCalledWith(
      ['1', '2'],
      [sampleTasks[0], sampleTasks[1]],
      expect.anything(),
    );
  });

  it('switches to card view, opens column settings drawer, and prunes stale selected keys when data shrinks', async () => {
    const user = userEvent.setup();
    const onSelectionChange = vi.fn();

    const {rerender} = renderWithPlatform(
      <DataTable<TaskRow>
        rowKey="id"
        storageKey="test-tasks-card-settings"
        columns={baseColumns}
        dataSource={sampleTasks}
        defaultOrder="provided"
        rowSelection={{onChange: onSelectionChange}}
      />,
    );

    // Select row 1
    fireEvent.click(screen.getByText('Alpha Task'));
    expect(onSelectionChange).toHaveBeenLastCalledWith(
      ['1'],
      [sampleTasks[0]],
      expect.objectContaining({type: 'single'}),
    );

    // Toggle to card view
    const cardToggle = screen.getByRole('button', {name: '切换为卡片'});
    await user.click(cardToggle);
    await waitFor(() => {
      expect(document.querySelector('.sp-card-view')).toBeInTheDocument();
    });
    expect(screen.getByText('Alpha Task')).toBeInTheDocument();

    // Open column settings drawer
    await user.click(screen.getByRole('button', {name: '表格设置'}));
    const settingsDialog = await waitFor(() => screen.getByRole('dialog'));
    expect(within(settingsDialog).getByText('表格设置')).toBeInTheDocument();

    // Close column settings drawer
    const closeBtn = within(settingsDialog).getByRole('button', {name: /Close/i});
    await user.click(closeBtn);

    // Removing row 1 from dataSource prunes stale selection key '1'
    rerender(
      <DataTable<TaskRow>
        rowKey="id"
        storageKey="test-tasks-card-settings"
        columns={baseColumns}
        dataSource={sampleTasks.slice(1)}
        defaultOrder="provided"
        rowSelection={{onChange: onSelectionChange}}
      />,
    );

    await waitFor(() => {
      expect(onSelectionChange).toHaveBeenLastCalledWith([], [], {type: 'none'});
    });
  });
});
