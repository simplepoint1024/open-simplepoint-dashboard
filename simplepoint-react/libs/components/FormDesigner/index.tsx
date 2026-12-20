import {calculationPreviewDocument} from './calculationModel';
import {designIssues} from './calculationDiagnostics';
import type {CalculationPreviewLoader} from '../FormRuntime/calculationPreview';
import {DesignerCalculationContext, type DesignerCalculations} from './CalculationFieldEditor';
import {DesignerRelationContext} from './relations/Context';
import type {DesignerRelationDirectory} from './relations/catalog';
import {detailDesignDocument} from './relations/model';
import {NumberingContext, type NumberingSettings} from '../SerialNumberDesigner/context';
import {FormSettingsContent} from './FormProperties';
import FormPreview from './Preview';
import type {DesignerPropertyRegistry} from './extensions';
import {platformComponentBehaviors} from '../FormComponents/modelRegistry';
import {SERIAL_NUMBER} from '../FormComponents/SerialNumber/model';
import {useEffect, useMemo, useRef, useState, type KeyboardEvent, type ReactNode} from 'react';
import {Alert, App, Badge, Collapse, Empty, Input, Segmented, Tabs} from 'antd';
import {
  DndContext,
  DragOverlay,
  KeyboardSensor,
  PointerSensor,
  closestCenter,
  pointerWithin,
  useSensor,
  useSensors,
  type DragEndEvent,
  type DragStartEvent,
} from '@dnd-kit/core';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import PageSection from '@simplepoint/shared/page/Section';
import TableActions from '../Table/Actions';
import type {TableButtonProps, TableProps} from '../Table';
import HelpTip from '../HelpTip';
import {createIcon} from '@simplepoint/shared/types/icon';
import {componentGroup, componentIcon} from './presentation';
import FormRuntime, {platformFormComponents, type FormComponentRegistry} from '../FormRuntime';
import type {ComponentDescriptor, DesignDocument, DesignField} from './contracts.ts';
import type {FormFieldWritePolicy} from '../FormRuntime/contracts.ts';
import {
  addScene,
  copyComponent,
  insertComponent,
  locate,
  moveComponent,
  newDataField,
  pasteComponent,
  recordHistory,
  redo,
  removeComponent,
  removeScene,
  undo,
  validateStructure,
  DesignError,
  type Clipboard,
  type DesignHistory,
} from './model.ts';
import CanvasNode, {PaletteItem, type DragSource, type DropTarget, type NodeActions} from './Canvas';
import Properties from './Properties';
import ResizableSidebar from '../ResizableSidebar';
import DataSchemaEditor from './DataSchemaEditor';
import RuleEditor, {type RuleLaunchIntent} from './RuleEditor';
import DesignerNavigator from './DesignerNavigator';
import DesignerOutline from './DesignerOutline';
import FieldDefinitionDialog from './FieldDefinitionDialog';
import {DetailCanvasContext, type SelectedDetailField} from './DetailCanvasContext';
import {designFields, fieldKey, fieldUsages, type FieldTarget} from './fieldAnalysis';
import type {DesignerCalculationTrial} from './CalculationTrial';
import {componentLabels, designError} from './labels';
import './style.css';

export type FormDesignerActions = {
  buttons: TableButtonProps[];
  onButtonEvents: NonNullable<TableProps<unknown>['onButtonEvents']>;
  active: boolean;
};

export type FormDesignerProps = {
  document: DesignDocument;
  components: readonly ComponentDescriptor[];
  numbering?: NumberingSettings;
  writePolicies?: readonly FormFieldWritePolicy[];
  calculations?: DesignerCalculations;
  relations?: DesignerRelationDirectory;
  calculationPreview?: CalculationPreviewLoader;
  calculationTrial?: DesignerCalculationTrial;
  propertyRegistry?: DesignerPropertyRegistry;
  /** Optional host-provided automation panel shown inside the "规则与自动化" workspace. */
  automationPanel?: ReactNode;
  /** Hosts compose persistence actions with editor-owned history without taking over editor state. */
  toolbar?: {
    leading?: ReactNode;
    title?: ReactNode;
    beforePreview?: ReactNode;
    renderActions?: (actions: FormDesignerActions) => ReactNode;
  };
  registry?: FormComponentRegistry;
  labels?: Record<string, string>;
  disabled?: boolean;
  onChange: (document: DesignDocument) => void;
};

/** Shared controlled editor: no networking, SQL, permissions or publication state live in the canvas. */
export default function FormDesigner({
  document,
  components,
  registry = platformFormComponents,
  labels: customLabels,
  disabled = false,
  numbering,
  onChange,
  writePolicies = [],
  toolbar,
  propertyRegistry,
  calculations,
  relations,
  calculationPreview,
  calculationTrial,
  automationPanel,
}: FormDesignerProps) {
  const {t} = useI18n(),
    {message} = App.useApp();
  const selected = usePageSelected();
  const [sceneId, setSceneId] = useState(() => document.scenes.find((scene) => scene.type === 'MAIN')!.sceneId);
  const [selectedId, setSelectedId] = useState('');
  const [selectedDetailField, setSelectedDetailField] = useState<SelectedDetailField>();
  const [leftTab, setLeftTab] = useState<'palette' | 'outline'>('palette');
  const [paletteSearch, setPaletteSearch] = useState('');
  const [navigation, setNavigation] = useState<'tree' | 'fields' | 'checks'>();
  const [editingField, setEditingField] = useState<FieldTarget>();
  const [ruleLaunch, setRuleLaunch] = useState<RuleLaunchIntent>();
  const [mode, setMode] = useState('design');
  const [preview, setPreview] = useState(false),
    [previewValues, setPreviewValues] = useState<Record<string, unknown>>({});
  const [previewNotice, setPreviewNotice] = useState(false);
  const [failure, setFailure] = useState('');
  const [activeDrag, setActiveDrag] = useState<DragSource>();
  const [clipboard, setClipboard] = useState<Clipboard>();
  const [history, setHistory] = useState<DesignHistory>({past: [], present: document, future: []});
  const historyRef = useRef(history);
  historyRef.current = history;
  const sensors = useSensors(
    useSensor(PointerSensor, {activationConstraint: {distance: 6}}),
    useSensor(KeyboardSensor),
  );
  const labels = {...componentLabels(t), ...customLabels};
  const supported = useMemo(
    () =>
      components.filter((item) => {
        try {
          registry.resolve({componentType: item.type, componentVersion: item.version});
          return true;
        } catch {
          return false;
        }
      }),
    [components, registry],
  );
  const structuralIssue = useMemo(() => {
    try {
      validateStructure(document, supported);
      return undefined;
    } catch (error) {
      return {
        message: designError(error, t),
        componentId: error instanceof DesignError ? error.componentId : undefined,
      };
    }
  }, [document, supported, t]);
  const structuralError = structuralIssue?.message ?? '';
  const liveIssues = useMemo(
    () => designIssues(document, calculations?.functions),
    [document, calculations?.functions],
  );
  const scene =
    document.scenes.find((scene) => scene.sceneId === sceneId) ??
    document.scenes.find((scene) => scene.type === 'MAIN')!;
  const current = locate(document, selectedId);
  const selection = current?.scene.sceneId === scene.sceneId ? current : locate(document, scene.root.componentId)!;

  useEffect(() => {
    if (!selectedDetailField) return;
    const detail = document.details?.find((item) => item.detailId === selectedDetailField.detailId);
    const exists = detail?.fields.some((item) => item.fieldId === selectedDetailField.fieldId);
    if (!exists || selection.node.componentId !== selectedDetailField.componentId) {
      setSelectedDetailField(undefined);
    }
  }, [document.details, selectedDetailField, selection.node.componentId]);

  useEffect(() => {
    if (mode !== 'design' || !selectedId) return;
    const frame = requestAnimationFrame(() => {
      const target = [...globalThis.document.querySelectorAll<HTMLElement>('[data-design-node]')].find(
        (element) => element.dataset.designNode === selectedId && element.getClientRects().length,
      );
      target?.scrollIntoView({block: 'nearest', inline: 'nearest'});
    });
    return () => cancelAnimationFrame(frame);
  }, [selectedId, mode, scene.sceneId]);

  const locked = disabled || !selected || preview || Boolean(structuralError);
  const parentId = supported.find(
    (item) => item.type === selection.node.componentType && item.version === selection.node.componentVersion,
  )?.container
    ? selection.node.componentId
    : (selection.parent?.componentId ?? scene.root.componentId);
  const parent = locate(document, parentId)!.node;
  const commitHistory = (next: DesignHistory) => {
    if (locked || next === historyRef.current) return;
    historyRef.current = next;
    setHistory(next);
    onChange(next.present);
    setFailure('');
  };
  const commit = (next: DesignDocument) => {
    validateStructure(next, supported);
    commitHistory(recordHistory(historyRef.current, next));
  };
  const selectNode = (componentId: string) => {
    const target = locate(document, componentId);
    if (!target) return;
    setMode('design');
    setSceneId(target.scene.sceneId);
    setSelectedId(componentId);
    setSelectedDetailField(undefined);
  };
  const locateField = (target: FieldTarget) => {
    if (!selected) return;
    const usage = fieldUsages(document, target)[0];
    if (usage) selectNode(usage.componentId);
    else setMode('data');
    setEditingField(target);
  };
  const edited = editingField && designFields(document).find((item) => item.key === fieldKey(editingField));
  const editedDetail = document.details?.find((detail) => detail.detailId === editingField?.scope);
  const attempt = (action: () => void) => {
    if (locked) return false;
    try {
      action();
      return true;
    } catch (error) {
      setFailure(designError(error, t));
      return false;
    }
  };
  const add = (item: ComponentDescriptor, destination = parentId, index = parent.children.length, fieldId?: string) =>
    attempt(() => {
      const result = insertComponent(
        document,
        destination,
        index,
        item,
        labels[item.type] ?? item.type,
        supported,
        fieldId,
      );
      commit(result.document);
      setSelectedId(result.componentId);
      setSelectedDetailField(undefined);
    });
  const addDetailColumn = (detailId: string, componentId: string) =>
    attempt(() => {
      const detail = document.details?.find((item) => item.detailId === detailId);
      if (!detail || detail.fields.length >= 48) return;
      const detailDoc = detailDesignDocument(document, detail);
      const created = newDataField(detailDoc, 'STRING', t('app.designer.newColumnName', '明细列'));
      const next: DesignDocument = {
        ...document,
        details: document.details?.map((item) =>
          item.detailId === detailId ? {...item, fields: [...item.fields, created]} : item,
        ),
      };
      commit(next);
      setSelectedId(componentId);
      setSelectedDetailField({detailId, fieldId: created.fieldId, componentId});
    });
  const destinationFor = (id: string) => {
    const target = locate(document, id)!;
    return supported.find(
      (item) => item.type === target.node.componentType && item.version === target.node.componentVersion,
    )?.container
      ? target.node.componentId
      : (target.parent?.componentId ?? target.scene.root.componentId);
  };
  const notifyCopy = (next: DesignDocument) => {
    const count = (doc: DesignDocument) => designFields(doc).filter((item) => item.field.serialNumber).length;
    if (count(next) > count(document)) message.info(t('numbering.copyEffect', '副本使用独立的流水号字段。'));
  };
  const removeLayout = (next: DesignDocument) => {
    const detached = designFields(document).filter(
      (item) => item.field.serialNumber && fieldUsages(document, item).length && !fieldUsages(next, item).length,
    );
    commit(next);
    if (detached.length)
      message.info(
        t('numbering.removedEffect', '已移除最后一个显示位置。字段仍会取号：{fields}', {
          fields: detached.map((item) => item.label).join('、'),
        }),
      );
  };
  const clone = (id = selection.node.componentId) =>
    attempt(() => {
      const result = pasteComponent(document, destinationFor(id), copyComponent(document, id), supported);
      commit(result.document);
      notifyCopy(result.document);
      setSelectedId(result.componentId);
      setSelectedDetailField(undefined);
    });
  const paste = (id = selection.node.componentId) =>
    attempt(() => {
      if (!clipboard) return;
      const result = pasteComponent(document, destinationFor(id), clipboard, supported);
      commit(result.document);
      notifyCopy(result.document);
      setSelectedId(result.componentId);
      setSelectedDetailField(undefined);
    });
  const remove = (id = selection.node.componentId) =>
    attempt(() => {
      const target = locate(document, id)!;
      if (!target.parent) return;
      removeLayout(removeComponent(document, id, supported));
      setSelectedId(target.parent.componentId);
      setSelectedDetailField(undefined);
    });
  const move = (delta: number, id = selection.node.componentId) =>
    attempt(() => {
      const target = locate(document, id)!;
      if (target.parent)
        commit(moveComponent(document, id, target.parent.componentId, target.index + (delta < 0 ? -1 : 2), supported));
    });
  const nodeActions = (id: string): NodeActions => {
    const target = locate(document, id)!;
    const structural = platformComponentBehaviors.get(target.node)?.structural;
    return {
      buttons: [
        {
          key: 'copy',
          sort: 0,
          icon: 'CopyOutlined',
          text: t('app.designer.copy', '复制'),
          disabled: locked || structural || !target.parent,
        },
        {
          key: 'paste',
          sort: 1,
          icon: 'SnippetsOutlined',
          text: t('app.designer.paste', '粘贴'),
          disabled: locked || !clipboard,
        },
        {
          key: 'duplicate',
          sort: 2,
          icon: 'CopyOutlined',
          text:
            target.node.componentType === SERIAL_NUMBER
              ? t('numbering.duplicate', '创建独立取号副本')
              : t('app.designer.duplicate', '创建副本'),
          disabled: locked || structural || !target.parent,
        },
        {
          key: 'up',
          sort: 3,
          icon: 'ArrowUpOutlined',
          text: t('app.designer.up', '上移'),
          disabled: locked || structural || !target.parent || target.index === 0,
        },
        {
          key: 'down',
          sort: 4,
          icon: 'ArrowDownOutlined',
          text: t('app.designer.down', '下移'),
          disabled: locked || structural || !target.parent || target.index === target.parent.children.length - 1,
        },
        {
          key: 'remove',
          sort: 5,
          icon: 'DeleteOutlined',
          text: t('app.designer.removeControl', '移除控件'),
          danger: true,
          disabled: locked || structural || !target.parent,
        },
      ],
      onButtonEvents: {
        copy: () => attempt(() => setClipboard(copyComponent(document, id))),
        paste: () => paste(id),
        duplicate: () => clone(id),
        up: () => move(-1, id),
        down: () => move(1, id),
        remove: () => remove(id),
      },
    };
  };
  const createScene = (type: 'DIALOG' | 'DRAWER') =>
    attempt(() => {
      const result = addScene(
        document,
        type,
        type === 'DIALOG' ? t('app.designer.dialog', '弹窗') : t('app.designer.drawer', '抽屉'),
        supported,
      );
      commit(result.document);
      setSceneId(result.sceneId);
      setSelectedId('');
      setSelectedDetailField(undefined);
    });
  const reuse = (field: DesignField) => {
    let item: ComponentDescriptor | undefined;
    for (const candidate of document.scenes) {
      const visit = (node: typeof scene.root) => {
        if (node.fieldId === field.fieldId)
          item = supported.find((item) => item.type === node.componentType && item.version === node.componentVersion);
        node.children.forEach(visit);
      };
      visit(candidate.root);
    }
    item ??= supported.find((item) =>
      field.serialNumber
        ? item.type === SERIAL_NUMBER
        : item.fieldRequired && item.type !== SERIAL_NUMBER && item.supportedFieldTypes.includes(field.type),
    );
    if (item) add(item, parentId, parent.children.length, field.fieldId);
  };
  const drop = (event: DragEndEvent) => {
    setActiveDrag(undefined);
    attempt(() => {
      const source = event.active.data.current as DragSource | undefined;
      const target = event.over?.data.current as DropTarget | undefined;
      if (!source || !target) return;
      if (source.source === 'node')
        commit(moveComponent(document, source.componentId, target.parentId, target.index, supported));
      else {
        const item = supported.find((item) => item.type === source.type && item.version === source.version);
        if (item) add(item, target.parentId, target.index, source.fieldId);
      }
    });
  };
  const activeDragMeta = useMemo(() => {
    if (!activeDrag) return undefined;
    if (activeDrag.source === 'palette') {
      return {
        icon: componentIcon(activeDrag.type),
        label: labels[activeDrag.type] ?? activeDrag.type,
      };
    }
    const found = locate(document, activeDrag.componentId);
    if (!found) return undefined;
    const field = document.fields.find((item) => item.fieldId === found.node.fieldId);
    return {
      icon: componentIcon(found.node.componentType),
      label: found.node.label || field?.label || labels[found.node.componentType] || found.node.componentType,
    };
  }, [activeDrag, document, labels]);
  const keyboard = (event: KeyboardEvent) => {
    if (
      locked ||
      !event.currentTarget.contains(event.target as HTMLElement) ||
      (event.target as HTMLElement).closest('input,textarea,select,[contenteditable="true"]')
    )
      return;
    const command = event.ctrlKey || event.metaKey;
    if (command && event.key.toLowerCase() === 'z') {
      event.preventDefault();
      commitHistory(event.shiftKey ? redo(historyRef.current) : undo(historyRef.current));
    } else if (command && event.key.toLowerCase() === 'c' && selection.parent) {
      event.preventDefault();
      attempt(() => setClipboard(copyComponent(document, selection.node.componentId)));
    } else if (command && event.key.toLowerCase() === 'v') {
      event.preventDefault();
      paste();
    } else if (event.key === 'Delete' && selection.parent) {
      event.preventDefault();
      remove();
    }
  };

  const previewDocument = useMemo(() => calculationPreviewDocument(document), [document]);
  const previewMain = document.scenes.find((scene) => scene.type === 'MAIN')!;
  const sceneActions = (id: string): NodeActions => ({
    buttons: [
      {key: 'dialog', sort: 0, icon: 'ExpandOutlined', text: t('app.designer.addDialog', '新建弹窗'), disabled: locked},
      {key: 'drawer', sort: 1, icon: 'LayoutOutlined', text: t('app.designer.addDrawer', '新建抽屉'), disabled: locked},
      {
        key: 'removeScene',
        sort: 2,
        icon: 'DeleteOutlined',
        text: t('app.designer.removeScene', '移除场景'),
        danger: true,
        disabled: locked || document.scenes.find((item) => item.sceneId === id)?.type === 'MAIN',
      },
    ],
    onButtonEvents: {
      dialog: () => createScene('DIALOG'),
      drawer: () => createScene('DRAWER'),
      removeScene: () =>
        attempt(() => {
          removeLayout(removeScene(document, id, supported));
          if (id === scene.sceneId) {
            setSceneId(previewMain.sceneId);
            setSelectedId('');
            setSelectedDetailField(undefined);
          }
        }),
    },
  });

  const historyActions: FormDesignerActions = {
    active: selected && !preview,
    buttons: [
      {
        key: 'undo',
        sort: 0,
        icon: 'UndoOutlined',
        text: t('app.designer.undo', '撤销'),
        disabled: locked || !history.past.length,
      },
      {
        key: 'redo',
        sort: 1,
        icon: 'RedoOutlined',
        text: t('app.designer.redo', '重做'),
        disabled: locked || !history.future.length,
      },
    ],
    onButtonEvents: {
      undo: () => commitHistory(undo(historyRef.current)),
      redo: () => commitHistory(redo(historyRef.current)),
    },
  };

  const paletteTerm = paletteSearch.trim().toLocaleLowerCase();
  const paletteGroups = [
    {key: 'fields', icon: 'FormOutlined', label: t('app.designer.groupFields', '基础字段')},
    {key: 'layout', icon: 'LayoutOutlined', label: t('app.designer.groupLayout', '布局与展示')},
    {key: 'business', icon: 'AppstoreOutlined', label: t('app.designer.groupBusiness', '业务组件')},
    {key: 'actions', icon: 'ThunderboltOutlined', label: t('app.designer.groupActions', '操作组件')},
  ]
    .map((group) => {
      const items = supported.filter(
        (item) =>
          item.type !== 'layout.form' &&
          platformComponentBehaviors.get({componentType: item.type, componentVersion: item.version})?.palette !==
            false &&
          componentGroup(item.type) === group.key &&
          (!paletteTerm ||
            (labels[item.type] ?? item.type).toLocaleLowerCase().includes(paletteTerm) ||
            item.type.toLocaleLowerCase().includes(paletteTerm)),
      );
      return {...group, items};
    })
    .filter((group) => group.items.length > 0);

  const openRuleWorkspace = (intent: RuleLaunchIntent) => {
    setRuleLaunch(intent);
    setMode('rules');
  };

  const designer = (
    <DesignerRelationContext.Provider value={relations}>
      <DesignerCalculationContext.Provider
        value={{document, catalog: calculations, trial: calculationTrial, onLocate: locateField}}
      >
        <DetailCanvasContext.Provider
          value={{
            selectedDetailField,
            disabled: locked,
            onSelectDetailField: (target) => {
              setSelectedId(target.componentId);
              setSelectedDetailField(target);
            },
            onAddDetailField: addDetailColumn,
          }}
        >
          <div className="sp-form-designer" onKeyDown={keyboard}>
            {(failure || structuralError) && (
              <Alert
                type="error"
                showIcon
                title={failure || structuralError}
                action={
                  structuralIssue?.componentId && (
                    <TableActions
                      selectedKeys={[]}
                      selectedRows={[]}
                      buttons={[{key: 'locate', sort: 0, icon: 'AimOutlined', text: t('app.designer.locate', '定位')}]}
                      onButtonEvents={{locate: () => selectNode(structuralIssue.componentId!)}}
                    />
                  )
                }
              />
            )}
            <PageSection selected={!preview}>
              <div className="sp-form-designer-header">
                <div className="sp-form-designer-header-left">
                  {toolbar?.leading}
                  <div className="sp-form-designer-title">{toolbar?.title}</div>
                </div>
                <Tabs
                  className="sp-form-designer-tabs"
                  activeKey={mode}
                  onChange={setMode}
                  items={[
                    {key: 'design', icon: createIcon('LayoutOutlined'), label: t('app.designer.layout', '画布设计')},
                    {
                      key: 'data',
                      icon: createIcon('DatabaseOutlined'),
                      label: t('app.designer.dataAndRelations', '数据与关联'),
                    },
                    {
                      key: 'rules',
                      icon: createIcon('BranchesOutlined'),
                      label: document.rules.length
                        ? `${t('app.rules.workspaceTitle', '规则与自动化')} (${document.rules.length})`
                        : t('app.rules.workspaceTitle', '规则与自动化'),
                    },
                    {
                      key: 'settings',
                      icon: createIcon('SettingOutlined'),
                      label: t('app.designer.formSettings', '表单设置'),
                    },
                  ]}
                />
                <div className="sp-form-designer-toolbar">
                  {toolbar?.beforePreview}
                  <Badge count={liveIssues.length} size="small" offset={[-4, 4]}>
                    <TableActions
                      selectedKeys={[]}
                      selectedRows={[]}
                      buttons={[
                        {
                          key: 'check',
                          sort: 0,
                          type: 'text',
                          iconOnly: true,
                          icon: 'CheckCircleOutlined',
                          text: t('app.designer.check', '配置检查'),
                          disabled: !selected,
                        },
                      ]}
                      onButtonEvents={{check: () => setNavigation('checks')}}
                    />
                  </Badge>
                  <TableActions
                    selectedKeys={[]}
                    selectedRows={[]}
                    buttons={[
                      {
                        key: 'preview',
                        sort: 0,
                        type: 'text',
                        icon: 'EyeOutlined',
                        text: t('app.designer.preview', '预览'),
                        disabled: !selected || Boolean(structuralError),
                      },
                    ]}
                    onButtonEvents={{
                      preview: () => {
                        setPreviewValues({});
                        setPreviewNotice(false);
                        setPreview(true);
                      },
                    }}
                  />
                  {toolbar?.renderActions ? (
                    toolbar.renderActions(historyActions)
                  ) : (
                    <TableActions
                      selectedKeys={[]}
                      selectedRows={[]}
                      buttons={historyActions.buttons}
                      onButtonEvents={historyActions.onButtonEvents}
                      menu={{
                        trigger: ['hover', 'click'],
                        label: t('app.designer.actions', '操作'),
                        disabled: !historyActions.active,
                      }}
                    />
                  )}
                  <HelpTip>
                    {t('app.designer.addHint', '拖入画布，或点击添加到选中的布局。')}
                    <br />
                    {t(
                      'app.designer.contextHint',
                      '右键控件或点击更多操作，可复制、粘贴、移动和移除。支持 Ctrl/Cmd+C、V、Z 和 Delete。',
                    )}
                    <br />
                    {t('app.designer.removeHint', '移除控件会保留数据字段，可从“数据与关联”重新添加。')}
                  </HelpTip>
                </div>
              </div>
              {mode === 'data' ? (
                <DataSchemaEditor
                  document={document}
                  components={supported}
                  writePolicies={writePolicies}
                  disabled={locked}
                  onChange={commit}
                  onReuse={(field) => {
                    reuse(field);
                    setMode('design');
                  }}
                />
              ) : mode === 'rules' ? (
                <div className="sp-form-rules-workspace">
                  <RuleEditor
                    document={document}
                    disabled={locked}
                    onChange={commit}
                    launchIntent={ruleLaunch}
                    onLaunchHandled={() => setRuleLaunch(undefined)}
                  />
                  {automationPanel}
                </div>
              ) : mode === 'settings' ? (
                <div className="sp-form-settings-workspace">
                  <FormSettingsContent
                    document={document}
                    disabled={locked}
                    active={mode === 'settings'}
                    onChange={(next) => attempt(() => commit(next))}
                  />
                </div>
              ) : (
                <DndContext
                  sensors={sensors}
                  onDragStart={(event: DragStartEvent) =>
                    setActiveDrag(event.active.data.current as DragSource | undefined)
                  }
                  onDragCancel={() => setActiveDrag(undefined)}
                  onDragEnd={drop}
                  collisionDetection={(args) => {
                    const matches = pointerWithin(args);
                    return matches.length ? matches : closestCenter(args);
                  }}
                >
                  <div className="sp-form-designer-workspace">
                    <aside className="sp-form-designer-palette">
                      <div className="sp-form-sidebar-switcher">
                        <Segmented
                          block
                          size="small"
                          value={leftTab}
                          onChange={(value) => setLeftTab(value as 'palette' | 'outline')}
                          options={[
                            {
                              value: 'palette',
                              icon: createIcon('AppstoreOutlined'),
                              label: t('app.designer.palette', '组件库'),
                            },
                            {
                              value: 'outline',
                              icon: createIcon('ApartmentOutlined'),
                              label: t('app.designer.outline', '大纲树'),
                            },
                          ]}
                        />
                      </div>
                      {leftTab === 'outline' ? (
                        <DesignerOutline
                          document={document}
                          selectedId={selection.node.componentId}
                          onSelect={selectNode}
                        />
                      ) : (
                        <div className="sp-form-palette-body">
                          <div className="sp-form-sidebar-search">
                            <Input
                              allowClear
                              size="small"
                              prefix={createIcon('SearchOutlined')}
                              placeholder={t('app.designer.searchComponents', '搜索组件')}
                              value={paletteSearch}
                              onChange={(event) => setPaletteSearch(event.target.value)}
                            />
                          </div>
                          {paletteGroups.length ? (
                            <Collapse
                              ghost
                              defaultActiveKey={['fields', 'layout', 'business', 'actions']}
                              items={paletteGroups.map((group) => ({
                                key: group.key,
                                label: (
                                  <span className="sp-form-component-group">
                                    {createIcon(group.icon)}
                                    {group.label}
                                  </span>
                                ),
                                children: (
                                  <div className="sp-form-palette-grid">
                                    {group.items.map((item) => (
                                      <PaletteItem
                                        key={`${item.type}@${item.version}`}
                                        item={item}
                                        label={labels[item.type] ?? item.type}
                                        disabled={locked}
                                        onAdd={() => add(item)}
                                      />
                                    ))}
                                  </div>
                                ),
                              }))}
                            />
                          ) : (
                            <Empty
                              image={Empty.PRESENTED_IMAGE_SIMPLE}
                              description={t('app.designer.noMatch', '未找到匹配项')}
                            />
                          )}
                        </div>
                      )}
                    </aside>
                    <ResizableSidebar
                      defaultWidth={320}
                      sidebar={
                        <Properties
                          key={`${selection.node.componentId}:${selectedDetailField?.fieldId ?? ''}`}
                          propertyRegistry={propertyRegistry}
                          document={document}
                          componentId={selection.node.componentId}
                          components={supported}
                          disabled={locked}
                          writePolicies={writePolicies}
                          selectedDetailField={selectedDetailField}
                          onClearDetailField={() => setSelectedDetailField(undefined)}
                          onAddRuleForControl={(targetComponentId) =>
                            openRuleWorkspace({
                              targetComponentId,
                              filterComponentId: targetComponentId,
                              openCreate: true,
                            })
                          }
                          onInspectRulesForControl={(filterComponentId) => openRuleWorkspace({filterComponentId})}
                          onChange={(next) => attempt(() => commit(next))}
                        />
                      }
                    >
                      <main className="sp-form-designer-center">
                        <div className="sp-form-designer-scenes">
                          <Tabs
                            activeKey={scene.sceneId}
                            onChange={(key) => {
                              setSceneId(key);
                              setSelectedId('');
                              setSelectedDetailField(undefined);
                              setFailure('');
                            }}
                            tabBarExtraContent={
                              <TableActions
                                selectedKeys={[]}
                                selectedRows={[]}
                                menu={{trigger: 'click', label: t('app.designer.sceneActions', '场景操作')}}
                                {...sceneActions(scene.sceneId)}
                              />
                            }
                            items={document.scenes.map((item) => ({
                              key: item.sceneId,
                              label: (
                                <TableActions
                                  selectedKeys={[]}
                                  selectedRows={[]}
                                  {...sceneActions(item.sceneId)}
                                  menu={{
                                    trigger: 'contextMenu',
                                    target: (
                                      <span className="sp-form-scene-label">
                                        {createIcon(
                                          item.type === 'MAIN'
                                            ? 'FormOutlined'
                                            : item.type === 'DIALOG'
                                              ? 'ExpandOutlined'
                                              : 'LayoutOutlined',
                                        )}
                                        {item.name || t('app.designer.unnamed', '未命名场景')}
                                      </span>
                                    ),
                                  }}
                                />
                              ),
                            }))}
                          />
                        </div>
                        <div className="sp-form-canvas-scroll">
                          <CanvasNode
                            node={scene.root}
                            document={document}
                            components={supported}
                            root
                            disabled={locked}
                            selectedId={selection.node.componentId}
                            labels={labels}
                            onSelect={(id) => {
                              setSelectedId(id);
                              setSelectedDetailField(undefined);
                            }}
                            actions={nodeActions}
                            emptyLabel={t('app.designer.emptyCanvas', '将组件拖到这里开始设计')}
                          />
                        </div>
                      </main>
                    </ResizableSidebar>
                  </div>
                  <DragOverlay dropAnimation={null}>
                    {activeDragMeta ? (
                      <div className="sp-form-drag-ghost">
                        <span className="sp-form-drag-ghost-icon">{createIcon(activeDragMeta.icon)}</span>
                        <span>{activeDragMeta.label}</span>
                      </div>
                    ) : null}
                  </DragOverlay>
                </DndContext>
              )}
            </PageSection>
            <DesignerNavigator
              document={document}
              selectedId={selection.node.componentId}
              open={navigation}
              catalog={calculations}
              onClose={() => setNavigation(undefined)}
              onSelect={selectNode}
              onField={locateField}
            />
            {edited && (
              <FieldDefinitionDialog
                key={edited.key}
                field={edited.field}
                scope={edited.scope}
                mode={edited.field.calculation ? 'calculated' : 'stored'}
                document={editedDetail ? detailDesignDocument(document, editedDetail) : document}
                components={supported}
                writePolicies={writePolicies}
                disabled={locked}
                onClose={() => setEditingField(undefined)}
                onDocumentChange={(next) =>
                  commit(
                    editedDetail
                      ? {
                          ...document,
                          details: document.details?.map((detail) =>
                            detail.detailId === editedDetail.detailId
                              ? {...detail, fields: next.fields, indexes: next.indexes}
                              : detail,
                          ),
                        }
                      : next,
                  )
                }
              />
            )}
            <FormPreview open={preview && selected} onClose={() => setPreview(false)}>
              {previewNotice ? (
                <Alert
                  type="success"
                  showIcon
                  title={t('app.designer.previewValid', '预览校验通过，未保存业务数据。')}
                />
              ) : (
                <div className="sp-form-editor-help">
                  <HelpTip>
                    {t('app.designer.previewHint', '可试填表单并打开弹窗和抽屉，预览不会保存业务数据。')}
                  </HelpTip>
                </div>
              )}
              <FormRuntime
                disabled={!preview || !selected}
                calculationPreview={calculationPreview}
                document={previewDocument}
                registry={registry}
                sceneId={previewMain.sceneId}
                value={previewValues}
                onChange={setPreviewValues}
                onAction={(_, values) => {
                  setPreviewValues(values);
                  setPreviewNotice(true);
                  message.success(t('app.designer.previewValid', '预览校验通过，未保存业务数据。'));
                  return true;
                }}
              />
            </FormPreview>
          </div>
        </DetailCanvasContext.Provider>
      </DesignerCalculationContext.Provider>
    </DesignerRelationContext.Provider>
  );
  return numbering ? <NumberingContext.Provider value={numbering}>{designer}</NumberingContext.Provider> : designer;
}
export type {DesignDocument, DesignerContract, FormDraft, FormSummary} from './contracts.ts';
