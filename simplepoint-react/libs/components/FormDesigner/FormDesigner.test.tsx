import {afterEach, describe, expect, it, vi} from 'vitest';
import {cleanup, fireEvent, render, screen, waitFor} from '@testing-library/react';
import {App} from 'antd';
import {QueryClient, QueryClientProvider} from '@tanstack/react-query';
import {useState} from 'react';
import PageSection from '@simplepoint/shared/page/Section';
import FormDesigner from './index';
import type {ComponentDescriptor, DesignDocument} from './contracts';
import type {FormFieldWritePolicy} from '../FormRuntime/contracts';
import {relationTargetDirectory} from './relations/catalog';
import {
  applyFieldAccessMode,
  availableFieldAccessModes,
  canvasNodeBadges,
  formulaStarterTemplates,
  hasActiveAdvancedSettings,
  hasSceneLabelOverride,
  isWidthPreset,
  resolveFieldAccessMode,
  summarizeFieldRules,
} from './propertyInspectorModel';

const descriptor = (
  type: string,
  container = false,
  types: ComponentDescriptor['supportedFieldTypes'] = [],
): ComponentDescriptor => ({
  type,
  version: '1',
  container,
  fieldRequired: Boolean(types.length),
  supportedFieldTypes: types,
  allowedChildTypes: [],
  allowedParentTypes: [],
  propertySchema: {},
});

const components: ComponentDescriptor[] = [
  descriptor('layout.form', true),
  descriptor('layout.group', true),
  descriptor('field.text', false, ['STRING']),
  descriptor('field.number', false, ['DECIMAL', 'INT32']),
  descriptor('field.select', false, ['STRING']),
  descriptor('field.reference', false, ['UUID']),
  descriptor('data.detail'),
];

const writePolicies: FormFieldWritePolicy[] = ['EDITABLE', 'CREATE_ONLY', 'UNTIL_SUBMITTED'];

function sampleDocument(): DesignDocument {
  return {
    contractVersion: '1',
    fields: [
      {
        fieldId: 'title',
        storageCode: 'title',
        label: '报销事由',
        storageLabel: '报销事由',
        type: 'STRING',
        length: 255,
        storageMode: 'STORED',
        storageRequired: false,
        submitRequired: true,
        choices: [],
        dynamicDefault: 'CURRENT_USER',
      },
      {
        fieldId: 'total',
        storageCode: 'total',
        label: '合计金额',
        storageLabel: '合计金额',
        type: 'DECIMAL',
        precision: 18,
        scale: 2,
        storageMode: 'COMPUTED',
        storageRequired: false,
        submitRequired: false,
        choices: [],
        calculation: {languageVersion: '1', expression: 'SUM([lines.amount])'},
      },
    ],
    details: [
      {
        detailId: 'lines',
        storageCode: 'lines',
        label: '费用明细',
        fields: [
          {
            fieldId: 'item_name',
            storageCode: 'item_name',
            label: '费用项目',
            storageLabel: '费用项目',
            type: 'STRING',
            length: 120,
            storageMode: 'STORED',
            storageRequired: false,
            submitRequired: true,
            choices: [],
          },
          {
            fieldId: 'amount',
            storageCode: 'amount',
            label: '金额',
            storageLabel: '金额',
            type: 'DECIMAL',
            precision: 18,
            scale: 2,
            storageMode: 'STORED',
            storageRequired: false,
            submitRequired: true,
            choices: [],
          },
        ],
        indexes: [],
      },
    ],
    indexes: [],
    rules: [
      {
        ruleId: 'rule-1',
        targetComponentId: 'node-title',
        effect: 'REQUIRE',
        condition: {operator: 'IS_NOT_EMPTY', fieldId: 'total', values: [], children: []},
      },
    ],
    scenes: [
      {
        sceneId: 'main',
        code: 'main',
        name: '费用报销单',
        type: 'MAIN',
        root: {
          componentId: 'root',
          componentType: 'layout.form',
          componentVersion: '1',
          columnSpan: 24,
          readOnly: false,
          properties: {},
          children: [
            {
              componentId: 'node-title',
              componentType: 'field.text',
              componentVersion: '1',
              fieldId: 'title',
              columnSpan: 12,
              readOnly: false,
              properties: {},
              children: [],
            },
            {
              componentId: 'node-total',
              componentType: 'field.number',
              componentVersion: '1',
              fieldId: 'total',
              columnSpan: 12,
              readOnly: false,
              properties: {},
              children: [],
            },
            {
              componentId: 'node-detail',
              componentType: 'data.detail',
              componentVersion: '1',
              columnSpan: 24,
              readOnly: false,
              properties: {detailId: {kind: 'STRING', value: 'lines'}},
              children: [],
            },
          ],
        },
      },
    ],
  };
}

function Harness({
  initial = sampleDocument(),
  onChangeSpy,
}: {
  initial?: DesignDocument;
  onChangeSpy?: (doc: DesignDocument) => void;
}) {
  const [doc, setDoc] = useState(initial);
  const [client] = useState(() => new QueryClient({defaultOptions: {queries: {retry: false}}}));
  return (
    <QueryClientProvider client={client}>
      <App>
        <PageSection selected>
          <FormDesigner
            document={doc}
            components={components}
            writePolicies={writePolicies}
            automationPanel={<div data-testid="automation-panel">自动化联动入口</div>}
            toolbar={{
              leading: <button type="button">返回</button>,
              title: <span>费用报销单</span>,
            }}
            onChange={(next) => {
              setDoc(next);
              onChangeSpy?.(next);
            }}
          />
        </PageSection>
      </App>
    </QueryClientProvider>
  );
}

afterEach(() => {
  cleanup();
});

describe('propertyInspectorModel helpers', () => {
  it('handles presets, access modes, badges, rules, and formula templates', () => {
    const doc = sampleDocument();
    const titleNode = doc.scenes[0].root.children[0];
    const titleField = doc.fields[0];
    expect(isWidthPreset(12)).toBe(true);
    expect(isWidthPreset(10)).toBe(false);
    expect(resolveFieldAccessMode(titleNode, titleField)).toBe('EDITABLE');

    const clonedNode = structuredClone(titleNode);
    const clonedField = structuredClone(titleField);
    applyFieldAccessMode(clonedNode, clonedField, 'UNTIL_SUBMITTED', writePolicies);
    expect(resolveFieldAccessMode(clonedNode, clonedField)).toBe('UNTIL_SUBMITTED');

    applyFieldAccessMode(clonedNode, clonedField, 'SYSTEM_LOCKED', writePolicies);
    expect(resolveFieldAccessMode(clonedNode, clonedField)).toBe('SYSTEM_LOCKED');

    applyFieldAccessMode(clonedNode, clonedField, 'UI_READ_ONLY', writePolicies);
    expect(resolveFieldAccessMode(clonedNode, clonedField)).toBe('UI_READ_ONLY');

    expect(availableFieldAccessModes(true, titleField, writePolicies)).toContain('SYSTEM_LOCKED');
    expect(hasSceneLabelOverride(titleNode, titleField)).toBe(false);
    expect(hasActiveAdvancedSettings(titleNode, titleField)).toBe(false);

    const rules = summarizeFieldRules(doc, 'node-title', 'title');
    expect(rules.targeted).toHaveLength(1);
    expect(canvasNodeBadges(doc, titleNode).map((b) => b.kind)).toEqual(['rules', 'dynamic']);

    const templates = formulaStarterTemplates(
      [
        {id: 'qty', label: '数量', type: 'INT32', group: ''},
        {id: 'price', label: '单价', type: 'DECIMAL', group: ''},
        {id: 'lines.amount', label: '金额', type: 'DECIMAL', group: '费用明细'},
      ],
      [
        {
          name: 'SUM',
          category: 'AGGREGATE',
          resultType: 'DECIMAL',
          minArguments: 1,
          maxArguments: 1,
          parameters: ['DECIMAL'],
        },
      ],
      'parent',
    );
    expect(templates.map((item) => item.expression)).toContain('SUM([lines.amount])');
    expect(templates.map((item) => item.expression)).toContain('[qty] * [price]');
  });
});

describe('FormDesigner UX overhaul', () => {
  it('renders 4 primary workspace tabs, inline outline tree, canvas badges, and automation slot', async () => {
    render(<Harness />);

    // 4 primary workspace tabs visible in top header
    expect(screen.getByRole('tab', {name: /画布设计/})).toBeInTheDocument();
    expect(screen.getByRole('tab', {name: /数据与关联/})).toBeInTheDocument();
    expect(screen.getByRole('tab', {name: /规则与自动化/})).toBeInTheDocument();
    expect(screen.getByRole('tab', {name: /表单设置/})).toBeInTheDocument();

    // Canvas logic badges are rendered for formula, rules, and dynamic default
    expect(document.querySelector('[data-badge="formula"]')).toBeTruthy();
    expect(document.querySelector('[data-badge="rules"]')).toBeTruthy();
    expect(document.querySelector('[data-badge="dynamic"]')).toBeTruthy();

    // Palette quick search filters components
    const searchInput = screen.getByPlaceholderText('搜索组件');
    fireEvent.change(searchInput, {target: {value: '数字'}});
    expect(document.querySelector('[data-palette-type="field.number"]')).toBeTruthy();
    expect(document.querySelector('[data-palette-type="field.text"]')).toBeFalsy();
    fireEvent.change(searchInput, {target: {value: ''}});

    // Switch left sidebar to inline Outline tree
    fireEvent.click(screen.getByText('大纲树'));
    expect(screen.getByPlaceholderText('搜索组件或字段')).toBeInTheDocument();

    // Switch to Rules & Automation workspace and see host automation slot
    fireEvent.click(screen.getByRole('tab', {name: /规则与自动化/}));
    await waitFor(() => {
      expect(screen.getByTestId('automation-panel')).toBeInTheDocument();
    });

    // Switch to Form Settings workspace inline (no drawer needed)
    fireEvent.click(screen.getByRole('tab', {name: /表单设置/}));
    await waitFor(() => {
      expect(screen.getByRole('tab', {name: /新增与编辑权限/})).toBeInTheDocument();
      expect(screen.getByRole('tab', {name: /列表默认顺序/})).toBeInTheDocument();
    });
  });

  it('supports width presets, inline rule launch, collapsed advanced section, and direct detail column editing', async () => {
    const onChangeSpy = vi.fn();
    render(<Harness onChangeSpy={onChangeSpy} />);

    // Click field on canvas -> inspector shows Basic, Width presets, Rules card, and collapsed Advanced
    const titleNode = document.querySelector('[data-design-node="node-title"]') as HTMLElement;
    fireEvent.click(titleNode);

    await waitFor(() => {
      expect(screen.getByText('常用设置')).toBeInTheDocument();
      expect(screen.getByText('字段宽度')).toBeInTheDocument();
      expect(screen.getByText('显隐与必填规则')).toBeInTheDocument();
      expect(screen.getByText('高级与存储')).toBeInTheDocument();
    });

    // Click width preset '整行' (24)
    fireEvent.click(screen.getByText('整行'));
    await waitFor(() => {
      const latest = onChangeSpy.mock.calls[onChangeSpy.mock.calls.length - 1]?.[0] as DesignDocument | undefined;
      expect(latest?.scenes[0].root.children[0].columnSpan).toBe(24);
    });

    // Click detail column directly on canvas -> opens DetailFieldInspector inline!
    const detailCol = document.querySelector('[data-detail-field="lines:item_name"]') as HTMLElement;
    expect(detailCol).toBeTruthy();
    fireEvent.click(detailCol);

    await waitFor(() => {
      expect(document.querySelector('[data-detail-inspector="lines:item_name"]')).toBeTruthy();
      expect(screen.getByText('明细列')).toBeInTheDocument();
    });

    // Click '+ 添加列' directly on canvas -> adds a new column and opens its inspector immediately
    fireEvent.click(screen.getByText('添加列'));
    await waitFor(() => {
      const latest = onChangeSpy.mock.calls[onChangeSpy.mock.calls.length - 1]?.[0] as DesignDocument | undefined;
      expect(latest?.details?.[0].fields.length).toBe(3);
    });

    // Click back button in detail inspector returns to main detail node inspector
    fireEvent.click(screen.getByRole('button', {name: /费用明细/}));
    await waitFor(() => {
      expect(document.querySelector('[data-component-id="node-detail"]')).toBeTruthy();
    });

    // Click back on title node and launch quick rule creation -> switches to Rules workspace
    fireEvent.click(titleNode);
    await waitFor(() => {
      expect(screen.getByText('添加显隐/必填规则')).toBeInTheDocument();
    });
    fireEvent.click(screen.getByText('添加显隐/必填规则'));
    await waitFor(() => {
      expect(screen.getByText('页面交互规则（显隐 / 启用 / 条件必填）')).toBeInTheDocument();
    });
  });

  it('renders reference data source, filters, and autofill directly as inline tabs without drawer button', async () => {
    const target = {applicationId: 'crm', formId: 'vendors', accessResourceId: 'vendors-page'};
    const refDoc: DesignDocument = {
      ...sampleDocument(),
      fields: [
        ...sampleDocument().fields,
        {
          fieldId: 'vendor',
          storageCode: 'vendor',
          label: '供应商',
          storageLabel: '供应商',
          type: 'UUID',
          storageMode: 'REFERENCE',
          storageRequired: false,
          submitRequired: false,
          choices: [],
        },
      ],
      relations: [
        {
          contractVersion: '1',
          relationId: 'rel-vendor',
          cardinality: 'MANY_TO_ONE',
          sourceField: {fieldId: 'vendor'},
          target,
          referenceView: {
            labelFieldId: 'name',
            searchFieldIds: ['name'],
            displayFieldIds: [],
            allowDrillThrough: false,
          },
        },
      ],
      scenes: [
        {
          ...sampleDocument().scenes[0],
          root: {
            ...sampleDocument().scenes[0].root,
            children: [
              ...sampleDocument().scenes[0].root.children,
              {
                componentId: 'node-vendor',
                componentType: 'field.reference',
                componentVersion: '1',
                fieldId: 'vendor',
                columnSpan: 12,
                readOnly: false,
                properties: {},
                children: [],
              },
            ],
          },
        },
      ],
    };

    const directory = relationTargetDirectory('test-dir', '/test-relations', 'zh-CN', {
      search: async (_keyword, page, size) => ({
        page,
        size,
        total: 1,
        records: [{target, pageId: 'vendors-page', applicationName: 'CRM', pageName: '供应商', formName: '供应商'}],
      }),
      resolve: async () => [
        {target, pageId: 'vendors-page', applicationName: 'CRM', pageName: '供应商', formName: '供应商'},
      ],
      describe: async () => ({
        target,
        pageId: 'vendors-page',
        formVersion: 1,
        fields: [
          {fieldId: 'name', label: '名称', type: 'STRING', searchable: true},
          {fieldId: 'taxNo', label: '税号', type: 'STRING', searchable: true},
        ],
      }),
    });

    const onChangeSpy = vi.fn();
    function RefHarness() {
      const [doc, setDoc] = useState(refDoc);
      const [client] = useState(() => new QueryClient({defaultOptions: {queries: {retry: false}}}));
      return (
        <QueryClientProvider client={client}>
          <App>
            <PageSection selected>
              <FormDesigner
                document={doc}
                components={components}
                writePolicies={writePolicies}
                relations={directory}
                onChange={(next) => {
                  setDoc(next);
                  onChangeSpy(next);
                }}
              />
            </PageSection>
          </App>
        </QueryClientProvider>
      );
    }

    render(<RefHarness />);

    const vendorNode = document.querySelector('[data-design-node="node-vendor"]') as HTMLElement;
    fireEvent.click(vendorNode);

    await waitFor(() => {
      const tabLabels = Array.from(document.querySelectorAll('.sp-form-property-tabs [role="tab"]')).map((node) =>
        node.textContent?.trim(),
      );
      expect(tabLabels).toEqual(['属性', '数据来源', '筛选校验', '自动带出', '依赖关系']);
    });

    expect(screen.queryByText('关联配置')).not.toBeInTheDocument();
    expect(screen.queryByText('配置目标、筛选与字段带出')).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('tab', {name: /数据来源/}));
    await waitFor(() => {
      expect(document.querySelector('[data-relation-panel="dataSource"]')).toBeTruthy();
      expect(document.querySelector('#relation_settings_allowDrillThrough')).toBeTruthy();
    });

    fireEvent.click(document.querySelector('#relation_settings_allowDrillThrough') as HTMLElement);
    await waitFor(() => {
      const latest = onChangeSpy.mock.calls[onChangeSpy.mock.calls.length - 1]?.[0] as DesignDocument | undefined;
      expect(latest?.relations?.[0].referenceView?.allowDrillThrough).toBe(true);
    });

    fireEvent.click(screen.getByRole('tab', {name: /筛选校验/}));
    await waitFor(() => {
      expect(document.querySelector('[data-relation-panel="filters"]')).toBeTruthy();
      expect(document.querySelector('[data-relation-card="candidate"]')).toBeTruthy();
      expect(document.querySelector('[data-relation-card="context"]')).toBeTruthy();
      expect(document.querySelector('[data-relation-card="qualification"]')).toBeTruthy();
    });

    fireEvent.click(screen.getByRole('tab', {name: /自动带出/}));
    await waitFor(() => {
      expect(document.querySelector('[data-relation-panel="autofill"]')).toBeTruthy();
      expect(screen.getByText('新增映射')).toBeInTheDocument();
    });
  });
});
