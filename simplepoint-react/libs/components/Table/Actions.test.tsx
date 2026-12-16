import {fireEvent, screen, waitFor} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {installTestI18n, renderWithPlatform} from '../__tests__/testUtils';
import TableActions, {RowActionContext} from './Actions';
import type {TableButtonProps} from './index';

interface DemoRecord {
  id: string;
  name: string;
}

describe('TableActions', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    restoreI18n = installTestI18n();
  });

  afterEach(() => {
    restoreI18n();
  });

  it('renders toolbar buttons, enforces selection cardinality rules, and dispatches click callbacks', async () => {
    const user = userEvent.setup();
    const onAdd = vi.fn();
    const onEdit = vi.fn();
    const onDelete = vi.fn();
    const onCustomClick = vi.fn();

    const buttons: TableButtonProps[] = [
      {key: 'add', sort: 0, text: '新增', icon: 'PlusOutlined', argumentMaxSize: 0},
      {key: 'edit', sort: 1, text: '编辑', icon: 'EditOutlined', argumentMinSize: 1, argumentMaxSize: 1},
      {key: 'delete', sort: 2, text: '删除', color: 'danger', argumentMinSize: 1},
      {key: 'custom', sort: 3, text: '自定义', onClick: onCustomClick},
      {key: 'orphan', sort: 4, text: '未绑定'},
    ];

    const row1: DemoRecord = {id: '1', name: 'Alpha'};
    const row2: DemoRecord = {id: '2', name: 'Beta'};

    const {rerender} = renderWithPlatform(
      <TableActions<DemoRecord>
        buttons={buttons}
        selectedKeys={[]}
        selectedRows={[]}
        onButtonEvents={{add: onAdd, edit: onEdit, delete: onDelete}}
      />,
    );

    const addBtn = screen.getByRole('button', {name: /新\s*增/});
    const editBtn = screen.getByRole('button', {name: /编\s*辑/});
    const deleteBtn = screen.getByRole('button', {name: /删\s*除/});
    const customBtn = screen.getByRole('button', {name: /自定义/});
    const orphanBtn = screen.getByRole('button', {name: /未绑定/});

    expect(addBtn).toBeEnabled();
    expect(addBtn).toHaveClass('sp-table-button');
    expect(addBtn).not.toHaveClass('sp-table-row-action');
    expect(editBtn).toBeDisabled();
    expect(deleteBtn).toBeDisabled();
    expect(deleteBtn).toHaveClass('ant-btn-dangerous');
    expect(customBtn).toBeEnabled();
    // Action with neither onClick nor onButtonEvents handler is disabled as unavailable
    expect(orphanBtn).toBeDisabled();

    await user.click(addBtn);
    expect(onAdd).toHaveBeenCalledTimes(1);
    expect(onAdd).toHaveBeenCalledWith([], [], buttons[0]);

    await user.click(customBtn);
    expect(onCustomClick).toHaveBeenCalledTimes(1);

    // Select 1 row -> add disabled (max 0), edit enabled (min 1, max 1), delete enabled (min 1)
    rerender(
      <TableActions<DemoRecord>
        buttons={buttons}
        selectedKeys={['1']}
        selectedRows={[row1]}
        onButtonEvents={{add: onAdd, edit: onEdit, delete: onDelete}}
      />,
    );

    expect(screen.getByRole('button', {name: /新\s*增/})).toBeDisabled();
    expect(screen.getByRole('button', {name: /编\s*辑/})).toBeEnabled();
    expect(screen.getByRole('button', {name: /删\s*除/})).toBeEnabled();

    await user.click(screen.getByRole('button', {name: /编\s*辑/}));
    expect(onEdit).toHaveBeenCalledWith(['1'], [row1], buttons[1]);

    // Select 2 rows -> edit disabled (max 1), delete remains enabled
    rerender(
      <TableActions<DemoRecord>
        buttons={buttons}
        selectedKeys={['1', '2']}
        selectedRows={[row1, row2]}
        onButtonEvents={{add: onAdd, edit: onEdit, delete: onDelete}}
      />,
    );

    expect(screen.getByRole('button', {name: /编\s*辑/})).toBeDisabled();
    expect(screen.getByRole('button', {name: /删\s*除/})).toBeEnabled();

    await user.click(screen.getByRole('button', {name: /删\s*除/}));
    expect(onDelete).toHaveBeenCalledWith(['1', '2'], [row1, row2], buttons[2]);
  });

  it('disables buttons when selectedRows length mismatches selectedKeys or custom rules reject them', async () => {
    const user = userEvent.setup();
    const onEdit = vi.fn();
    const buttons: TableButtonProps[] = [
      {key: 'edit', sort: 0, text: '编辑', argumentMinSize: 1, argumentMaxSize: 1},
      {key: 'hidden', sort: 1, text: '隐藏操作'},
      {key: 'locked', sort: 2, text: '已锁定'},
    ];

    renderWithPlatform(
      <TableActions<DemoRecord>
        buttons={buttons}
        selectedKeys={['1']}
        selectedRows={[]}
        onButtonEvents={{edit: onEdit, hidden: vi.fn(), locked: vi.fn()}}
        isButtonVisible={button => button.key !== 'hidden'}
        isButtonDisabled={button => button.key === 'locked'}
      />,
    );

    expect(screen.queryByRole('button', {name: /隐藏操作/})).not.toBeInTheDocument();
    expect(screen.getByRole('button', {name: /已锁定/})).toBeDisabled();

    const editBtn = screen.getByRole('button', {name: /编\s*辑/});
    expect(editBtn).toBeDisabled();
    // Hovering disabled wrapper reveals expired selection reason tooltip
    const wrapper = editBtn.parentElement;
    expect(wrapper).not.toBeNull();
    if (wrapper) {
      await user.hover(wrapper);
      await waitFor(() => {
        expect(screen.getByRole('tooltip')).toHaveTextContent('所选记录已不可用，请重新选择');
      });
    }
    expect(onEdit).not.toHaveBeenCalled();
  });

  it('renders icon+text text-button chrome in row appearance via prop or RowActionContext', async () => {
    const user = userEvent.setup();
    const onView = vi.fn();
    const onUnknown = vi.fn();
    const row: DemoRecord = {id: '1', name: 'Row 1'};
    const buttons: TableButtonProps[] = [
      {key: 'view', sort: 0, text: '查看', iconOnly: true},
      {key: 'archive', sort: 1, text: '归档'},
    ];

    const {rerender} = renderWithPlatform(
      <TableActions<DemoRecord>
        appearance="row"
        buttons={buttons}
        selectedKeys={['1']}
        selectedRows={[row]}
        onButtonEvents={{view: onView, archive: onUnknown}}
      />,
    );

    // Row actions always show icon + text even when iconOnly is set, using text chrome
    const viewBtn = screen.getByRole('button', {name: /查看/});
    const archiveBtn = screen.getByRole('button', {name: /归档/});
    expect(viewBtn).toHaveClass('sp-table-button', 'sp-table-row-action', 'ant-btn-text');
    expect(viewBtn).toHaveTextContent('查看');
    expect(viewBtn.querySelector('.anticon-eye')).toBeInTheDocument();
    // Fallback icon for unknown action key is RightOutlined
    expect(archiveBtn.querySelector('.anticon-right')).toBeInTheDocument();

    await user.click(viewBtn);
    expect(onView).toHaveBeenCalledWith(['1'], [row], buttons[0]);

    // RowActionContext automatically activates row appearance when appearance prop is omitted
    rerender(
      <RowActionContext.Provider value={true}>
        <TableActions<DemoRecord>
          buttons={[{key: 'edit', sort: 0, text: '编辑'}]}
          selectedKeys={['1']}
          selectedRows={[row]}
          onButtonEvents={{edit: onView}}
        />
      </RowActionContext.Provider>,
    );

    const contextEditBtn = screen.getByRole('button', {name: /编辑/});
    expect(contextEditBtn).toHaveClass('sp-table-row-action', 'ant-btn-text');
    expect(contextEditBtn.querySelector('.anticon-edit')).toBeInTheDocument();
  });

  it('renders icon-only toolbar buttons with accessible aria-label and no visible text', () => {
    renderWithPlatform(
      <TableActions<DemoRecord>
        appearance="toolbar"
        buttons={[{key: 'refresh', sort: 0, icon: 'ReloadOutlined', text: '刷新', iconOnly: true, onClick: vi.fn()}]}
        selectedKeys={[]}
        selectedRows={[]}
      />,
    );

    const btn = screen.getByRole('button', {name: '刷新'});
    expect(btn).toBeInTheDocument();
    expect(btn.textContent?.trim()).toBe('');
  });

  it('renders overflow dropdown menu, opens items on click, invokes callbacks, and honors disabled state', async () => {
    const user = userEvent.setup();
    const onExport = vi.fn();
    const onDirect = vi.fn();
    const onContainerClick = vi.fn();
    const row: DemoRecord = {id: '10', name: 'Row 10'};
    const buttons: TableButtonProps[] = [
      {key: 'export', sort: 0, text: '导出数据', icon: 'DownloadOutlined'},
      {key: 'direct', sort: 1, text: '直接触发', onClick: onDirect},
      {key: 'blocked', sort: 2, text: '不可用操作', disabled: true, onClick: vi.fn()},
    ];

    const {rerender} = renderWithPlatform(
      <div onClick={onContainerClick}>
        <TableActions<DemoRecord>
          buttons={buttons}
          selectedKeys={['10']}
          selectedRows={[row]}
          onButtonEvents={{export: onExport}}
          menu={{trigger: 'click', label: '批量操作', showLabel: true}}
        />
      </div>,
    );

    const trigger = screen.getByRole('button', {name: '批量操作'});
    expect(trigger).toHaveAttribute('aria-haspopup', 'menu');
    expect(trigger).toHaveAttribute('aria-expanded', 'false');

    await user.click(trigger);

    await waitFor(() => {
      expect(screen.getByText('导出数据')).toBeInTheDocument();
    });
    expect(screen.getByText('直接触发')).toBeInTheDocument();
    expect(screen.getByText('不可用操作')).toBeInTheDocument();

    onContainerClick.mockClear();
    await user.click(screen.getByText('导出数据'));
    expect(onExport).toHaveBeenCalledTimes(1);
    expect(onExport).toHaveBeenCalledWith(['10'], [row], buttons[0]);
    expect(onContainerClick).not.toHaveBeenCalled();

    // Reopen and click button with direct onClick
    await user.click(trigger);
    await waitFor(() => {
      expect(screen.getByText('直接触发')).toBeInTheDocument();
    });
    fireEvent.click(screen.getByText('直接触发'));
    expect(onDirect).toHaveBeenCalledTimes(1);

    // Disabling menu disables trigger button
    rerender(
      <TableActions<DemoRecord>
        buttons={buttons}
        selectedKeys={['10']}
        selectedRows={[row]}
        onButtonEvents={{export: onExport}}
        menu={{trigger: 'click', label: '批量操作', showLabel: true, disabled: true}}
      />,
    );
    expect(screen.getByRole('button', {name: '批量操作'})).toBeDisabled();
  });
});
