import {fireEvent, screen, waitFor, within} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import * as apiMethods from '@simplepoint/shared/api/methods';
import type {TableSchemaProps} from '@simplepoint/shared/hooks/useSchema';
import type {Page} from '@simplepoint/shared/types/request';
import {installTestI18n, renderWithPlatform} from '../__tests__/testUtils';
import SimpleTable from './index';

vi.mock('@simplepoint/shared/api/methods', async importOriginal => {
  const actual = await importOriginal<typeof import('@simplepoint/shared/api/methods')>();
  return {
    ...actual,
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
    del: vi.fn(),
  };
});

interface ProductRow {
  id: string;
  name: string;
  code: string;
}

const productSchema: TableSchemaProps = {
  schema: {
    type: 'object',
    properties: {
      name: {type: 'string', title: '产品名称', 'x-order': 1},
      code: {type: 'string', title: '产品编码', 'x-order': 2},
    },
    required: ['name'],
  },
  buttons: [
    {key: 'add', sort: 0, text: '新增', icon: 'PlusOutlined', argumentMaxSize: 0},
    {key: 'edit', sort: 1, text: '编辑', icon: 'EditOutlined', argumentMinSize: 1, argumentMaxSize: 1},
    {key: 'delete', sort: 2, text: '删除', icon: 'DeleteOutlined', color: 'danger', argumentMinSize: 1},
  ],
};

function makeProductPage(items: ProductRow[]): Page<ProductRow> {
  return {
    content: items,
    page: {
      size: 50,
      number: 0,
      totalElements: items.length,
      totalPages: Math.max(1, Math.ceil(items.length / 50)),
    },
  };
}

describe('SimpleTable', () => {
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

  it('loads schema and list data, renders permission toolbar buttons, and creates a record via drawer', async () => {
    const user = userEvent.setup();
    const getMock = vi.mocked(apiMethods.get);
    const postMock = vi.mocked(apiMethods.post);

    let rows: ProductRow[] = [
      {id: 'p-1', name: '云网关', code: 'GW-001'},
      {id: 'p-2', name: '审计中心', code: 'AUD-002'},
    ];

    getMock.mockImplementation(async (url: string) => {
      if (url.startsWith('/common/users/preferences')) return undefined;
      if (url === '/api/products/schema') return productSchema;
      if (url === '/api/products') return makeProductPage(rows);
      return undefined;
    });

    postMock.mockImplementation(async (_url, payload) => {
      const created = payload as {name: string; code: string};
      rows = [...rows, {id: 'p-3', name: created.name, code: created.code}];
      return rows[rows.length - 1];
    });

    renderWithPlatform(
      <SimpleTable<ProductRow, {name?: string; code?: string}>
        baseUrl="/api/products"
        name="products"
        i18nNamespaces={[]}
        virtual={false}
        cards={false}
        drawerTitle="产品表单"
        renderForm={({formData, onChange, onSubmit}) => (
          <form
            onSubmit={event => {
              event.preventDefault();
              void onSubmit(formData);
            }}
          >
            <label htmlFor="product-name">名称输入</label>
            <input
              id="product-name"
              value={formData.name ?? ''}
              onChange={event => onChange({...formData, name: event.target.value})}
            />
            <label htmlFor="product-code">编码输入</label>
            <input
              id="product-code"
              value={formData.code ?? ''}
              onChange={event => onChange({...formData, code: event.target.value})}
            />
            <button type="submit">提交保存</button>
          </form>
        )}
      />,
    );

    // Wait for schema and page data to render
    await waitFor(() => {
      expect(screen.getByText('云网关')).toBeInTheDocument();
      expect(screen.getByText('审计中心')).toBeInTheDocument();
    });

    // Toolbar buttons reflect permission schema & selection rules
    const addBtn = screen.getByRole('button', {name: /新\s*增/});
    const editBtn = screen.getByRole('button', {name: /编\s*辑/});
    const deleteBtn = screen.getByRole('button', {name: /删\s*除/});
    expect(addBtn).toBeEnabled();
    expect(editBtn).toBeDisabled();
    expect(deleteBtn).toBeDisabled();

    // Open create drawer and submit new record
    await user.click(addBtn);
    const drawer = await waitFor(() => screen.getByRole('dialog'));
    expect(within(drawer).getByText('产品表单')).toBeInTheDocument();

    await user.type(within(drawer).getByLabelText('名称输入'), '流程引擎');
    await user.type(within(drawer).getByLabelText('编码输入'), 'WF-003');
    await user.click(within(drawer).getByRole('button', {name: '提交保存'}));

    await waitFor(() => {
      expect(postMock).toHaveBeenCalledTimes(1);
    });
    expect(postMock).toHaveBeenCalledWith(
      '/api/products',
      {name: '流程引擎', code: 'WF-003'},
      expect.objectContaining({notifyOnError: false}),
    );

    // Drawer closes and refreshed list displays new item
    await waitFor(() => {
      expect(screen.getByText('流程引擎')).toBeInTheDocument();
    });
  });

  it('selects a row, opens edit drawer via loadEditingRecord, and submits PUT update', async () => {
    const user = userEvent.setup();
    const getMock = vi.mocked(apiMethods.get);
    const putMock = vi.mocked(apiMethods.put);

    let rows: ProductRow[] = [{id: 'p-1', name: '旧网关', code: 'GW-001'}];

    getMock.mockImplementation(async (url: string) => {
      if (url.startsWith('/common/users/preferences')) return undefined;
      if (url === '/api/products/schema') return productSchema;
      if (url === '/api/products') return makeProductPage(rows);
      return undefined;
    });

    putMock.mockImplementation(async (_url, payload) => {
      const updated = payload as ProductRow;
      rows = rows.map(row => (row.id === updated.id ? {...row, ...updated} : row));
      return updated;
    });

    const loadEditingRecord = vi.fn(async (row: ProductRow) => ({
      ...row,
      name: `${row.name}-详情`,
    }));

    renderWithPlatform(
      <SimpleTable<ProductRow, Partial<ProductRow>>
        baseUrl="/api/products"
        name="products-edit"
        i18nNamespaces={[]}
        virtual={false}
        cards={false}
        loadEditingRecord={loadEditingRecord}
        renderForm={({formData, onChange, onSubmit}) => (
          <form
            onSubmit={event => {
              event.preventDefault();
              void onSubmit(formData);
            }}
          >
            <input
              aria-label="编辑名称"
              value={formData.name ?? ''}
              onChange={event => onChange({...formData, name: event.target.value})}
            />
            <button type="submit">保存编辑</button>
          </form>
        )}
      />,
    );

    await waitFor(() => {
      expect(screen.getByText('旧网关')).toBeInTheDocument();
    });

    // Select row p-1 by clicking the row
    fireEvent.click(screen.getByText('旧网关'));

    const editBtn = screen.getByRole('button', {name: /编\s*辑/});
    await waitFor(() => {
      expect(editBtn).toBeEnabled();
    });

    await user.click(editBtn);

    const drawer = await waitFor(() => screen.getByRole('dialog'));
    expect(loadEditingRecord).toHaveBeenCalledTimes(1);
    const input = within(drawer).getByLabelText('编辑名称');
    expect(input).toHaveValue('旧网关-详情');

    await user.clear(input);
    await user.type(input, '新网关');
    await user.click(within(drawer).getByRole('button', {name: '保存编辑'}));

    await waitFor(() => {
      expect(putMock).toHaveBeenCalledTimes(1);
    });
    expect(putMock).toHaveBeenCalledWith(
      '/api/products',
      expect.objectContaining({id: 'p-1', name: '新网关', code: 'GW-001'}),
      expect.objectContaining({notifyOnError: false}),
    );
    await waitFor(() => {
      expect(screen.getByText('新网关')).toBeInTheDocument();
    });
  });

  it('opens delete confirmation modal, surfaces delete error, and deletes on confirmed retry', async () => {
    const user = userEvent.setup();
    const getMock = vi.mocked(apiMethods.get);
    const delMock = vi.mocked(apiMethods.del);

    let rows: ProductRow[] = [
      {id: 'p-1', name: '待删除项', code: 'DEL-01'},
      {id: 'p-2', name: '保留项', code: 'KEEP-02'},
    ];

    getMock.mockImplementation(async (url: string) => {
      if (url.startsWith('/common/users/preferences')) return undefined;
      if (url === '/api/products/schema') return productSchema;
      if (url === '/api/products') return makeProductPage(rows);
      return undefined;
    });

    delMock
      .mockRejectedValueOnce(new Error('仍被业务引用'))
      .mockImplementationOnce(async (_url, ids) => {
        const removed = new Set(Array.isArray(ids) ? ids.map(String) : [String(ids)]);
        rows = rows.filter(row => !removed.has(row.id));
        return undefined;
      });

    renderWithPlatform(
      <SimpleTable<ProductRow>
        baseUrl="/api/products"
        name="products-delete"
        i18nNamespaces={[]}
        virtual={false}
        cards={false}
      />,
    );

    await waitFor(() => {
      expect(screen.getByText('待删除项')).toBeInTheDocument();
    });

    fireEvent.click(screen.getByText('待删除项'));

    const deleteBtn = screen.getByRole('button', {name: /删\s*除/});
    await waitFor(() => {
      expect(deleteBtn).toBeEnabled();
    });

    await user.click(deleteBtn);

    const modal = await waitFor(() => screen.getByRole('dialog'));
    expect(within(modal).getByText('确认删除')).toBeInTheDocument();
    expect(within(modal).getByText('确定要删除选中的 1 条数据吗？')).toBeInTheDocument();

    // First confirmation fails -> modal remains open with error alert
    const okBtn = within(modal).getByRole('button', {name: /OK|确\s*定/i});
    await user.click(okBtn);

    await waitFor(() => {
      expect(within(modal).getByText(/删除失败/)).toBeInTheDocument();
    });

    // Second confirmation succeeds -> modal closes and deleted item disappears
    await user.click(okBtn);

    await waitFor(() => {
      expect(delMock).toHaveBeenCalledTimes(2);
      expect(screen.queryByText('待删除项')).not.toBeInTheDocument();
    });
    expect(screen.getByText('保留项')).toBeInTheDocument();
  });

  it('renders error alert with retry when schema loading fails and recovers on retry', async () => {
    const user = userEvent.setup();
    const getMock = vi.mocked(apiMethods.get);
    let failSchema = true;

    getMock.mockImplementation(async (url: string) => {
      if (url.startsWith('/common/users/preferences')) return undefined;
      if (url === '/api/broken/schema') {
        if (failSchema) {
          throw new Error('Schema service down');
        }
        return productSchema;
      }
      if (url === '/api/broken') {
        return makeProductPage([{id: 'p-1', name: '恢复后的记录', code: 'REC-1'}]);
      }
      return undefined;
    });

    renderWithPlatform(
      <SimpleTable<ProductRow>
        baseUrl="/api/broken"
        name="broken-schema"
        i18nNamespaces={[]}
        virtual={false}
        cards={false}
      />,
    );

    await waitFor(() => {
      expect(screen.getByText('加载失败')).toBeInTheDocument();
      expect(screen.getByText('Schema service down')).toBeInTheDocument();
    });

    failSchema = false;
    await user.click(screen.getByRole('button', {name: /重\s*试/}));

    await waitFor(() => {
      expect(screen.getByText('恢复后的记录')).toBeInTheDocument();
    });
  });

  it('renders controlled mode directly without fetching server schema', () => {
    const getMock = vi.mocked(apiMethods.get);
    getMock.mockResolvedValue(undefined);

    renderWithPlatform(
      <SimpleTable<ProductRow>
        mode="controlled"
        refresh={vi.fn()}
        schema={productSchema.schema}
        pageable={makeProductPage([{id: 'c-1', name: '受控记录', code: 'CTRL-1'}])}
        virtual={false}
        cards={false}
      />,
    );

    expect(screen.getByText('受控记录')).toBeInTheDocument();
    expect(screen.getByText('CTRL-1')).toBeInTheDocument();
    expect(getMock).not.toHaveBeenCalledWith('/api/products/schema', expect.anything(), expect.anything());
  });

  it('guards unsaved edits with discard confirmation, retains draft on submit error, and retries failed list loads', async () => {
    const user = userEvent.setup();
    const getMock = vi.mocked(apiMethods.get);
    const postMock = vi.mocked(apiMethods.post);

    let failList = true;
    getMock.mockImplementation(async (url: string) => {
      if (url.startsWith('/common/users/preferences')) return undefined;
      if (url === '/api/guarded/schema') return productSchema;
      if (url === '/api/guarded') {
        if (failList) {
          throw new Error('List query timeout');
        }
        return makeProductPage([
          {id: 'g-1', name: '正常记录', code: 'G-1'},
          // Unidentifiable row without id triggers restricted identity info alert
          {id: '', name: '受限记录', code: 'G-2'},
        ]);
      }
      return undefined;
    });

    postMock.mockRejectedValueOnce(new Error('编码已存在'));

    renderWithPlatform(
      <SimpleTable<ProductRow, {name?: string; code?: string}>
        baseUrl="/api/guarded"
        name="products-guarded"
        i18nNamespaces={[]}
        virtual={false}
        cards={false}
        confirmDiscard
        drawerTitle="新建产品"
        renderForm={({formData, onChange, onSubmit}) => (
          <form
            onSubmit={event => {
              event.preventDefault();
              void onSubmit(formData);
            }}
          >
            <input
              aria-label="草稿名称"
              value={formData.name ?? ''}
              onChange={event => onChange({...formData, name: event.target.value})}
            />
            <button type="submit">保存草稿</button>
          </form>
        )}
      />,
    );

    // Page load fails -> safe localized error alert with retry recovers
    await waitFor(() => {
      expect(screen.getByText('列表数据加载失败，请稍后重试。')).toBeInTheDocument();
    });
    failList = false;
    await user.click(screen.getByRole('button', {name: /重\s*试/}));

    await waitFor(() => {
      expect(screen.getByText('正常记录')).toBeInTheDocument();
      expect(
        screen.getByText('部分记录的标识不可用，无法选择、展开或执行记录操作。请检查当前角色的字段权限。'),
      ).toBeInTheDocument();
    });

    // Open create drawer, type dirty draft, and submit failing POST -> draft preserved + error shown
    await user.click(screen.getByRole('button', {name: /新\s*增/}));
    const drawer = await waitFor(() => screen.getByRole('dialog'));
    const draftInput = within(drawer).getByLabelText('草稿名称');
    await user.type(draftInput, '未保存产品');
    await user.click(within(drawer).getByRole('button', {name: '保存草稿'}));

    await waitFor(() => {
      expect(within(drawer).getByText('编码已存在')).toBeInTheDocument();
    });
    expect(draftInput).toHaveValue('未保存产品');

    // Attempt to close dirty drawer -> discard confirmation appears
    await user.click(within(drawer).getByRole('button', {name: /Close/i}));
    await waitFor(() => {
      expect(screen.getByText('放弃未保存的修改？')).toBeInTheDocument();
    });

    // Continue editing keeps drawer open
    await user.click(screen.getByRole('button', {name: '继续编辑'}));
    expect(within(drawer).getByLabelText('草稿名称')).toHaveValue('未保存产品');

    // Close again and confirm discard closes drawer
    await user.click(within(drawer).getByRole('button', {name: /Close/i}));
    await waitFor(() => {
      expect(screen.getByText('放弃未保存的修改？')).toBeInTheDocument();
    });
    await user.click(screen.getByRole('button', {name: '放弃修改'}));

    await waitFor(() => {
      expect(screen.queryByLabelText('草稿名称')).not.toBeInTheDocument();
    });
  });
});
