import {useQueryClient} from '@tanstack/react-query';
import {Alert, Descriptions, Tag, Tree} from 'antd';
import type {TreeDataNode} from 'antd';
import {useMemo, useRef, useState} from 'react';
import EntitySelect from '@simplepoint/components/EntitySelect';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import SForm from '@simplepoint/components/SForm/Lazy';
import type {SFormHandle} from '@simplepoint/components/SForm';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post} from '@simplepoint/shared/api/methods';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {localizedTextSchema} from '@simplepoint/shared/i18n/localizedSchema';
import {resolveLocalizedText, type LocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {localizedDraft} from '@simplepoint/shared/i18n/localizedSchema';
import {createIcon} from '@simplepoint/shared/types/icon';
import {applicationsUrl, draftPage, type ApplicationPage, type ApplicationSummary} from './model';
import {containsDirectory, menuEntries, moveMenuEntry, type MenuEntry, type Navigation} from './navigationTree';

type View = {revision: number; pending: boolean; configuration: Navigation};
const canonical = (value: unknown) => JSON.stringify(value, (_key, child) => child && typeof child === 'object' && !Array.isArray(child)
  ? Object.fromEntries(Object.entries(child).sort(([a], [b]) => a.localeCompare(b))) : child);

export function useApplicationNavigation(applicationId: string, canEdit: boolean, onSaved: () => void) {
  const {t} = useI18n();
  const operation = useOperationScope(applicationId);
  const client = useQueryClient(), scope = useQueryScope();
  const endpoint = applicationsUrl + '/' + encodeURIComponent(applicationId) + '/navigation';
  const key = ['app-navigation', applicationId];
  const query = useOwnedData<View>(key, ({signal}) => get(endpoint, undefined, {signal}),
    {enabled: operation.selected, retry: false});
  const [draft, setDraft] = useState<{baseline: View; configuration: Navigation}>();
  const [error, setError] = useState('');
  const baseline = draft?.baseline ?? query.data;
  const configuration = draft?.configuration ?? query.data?.configuration;
  const dirty = !!draft && canonical(draft.configuration) !== canonical(draft.baseline.configuration);
  const pending = baseline?.pending === true;
  const stale = !!draft && !!query.data && (query.data.revision !== draft.baseline.revision || query.data.pending);
  const disabled = !canEdit || operation.busy || !operation.selected || pending || stale || !!query.error;
  const update = (change: (current: Navigation) => Navigation) => {
    if (disabled || operation.isBusy() || !operation.isSelected()) return;
    setDraft(current => {
      const source = current?.baseline ?? query.data;
      if (!source) return current;
      const next = change(current?.configuration ?? source.configuration);
      return canonical(next) === canonical(source.configuration) ? undefined : {baseline: source, configuration: next};
    });
  };

  const write = async (cancel = false) => {
    if (!canEdit || !configuration || !baseline || stale || query.error || (!pending && (!dirty || cancel))) return;
    const controller = operation.begin();
    if (!controller) return;
    setError('');
    const committed = (updated: View) => {
      client.setQueryData(scopedQueryKey(scope, key), updated);
      setDraft(undefined);
      // The current role's accessible menu and retained route entries are refreshed by authorization version.
      void client.invalidateQueries({queryKey: scopedQueryKey(scope, [])});
      onSaved();
    };
    try {
      const updated = await post<View>(endpoint + (cancel ? '/cancel' : ''), {
        expectedRevision: baseline.revision, configuration,
      }, {signal: controller.signal, notifyOnError: false});
      if (operation.current(controller.signal)) committed(updated);
    } catch (cause) {
      if (!operation.current(controller.signal)) return;
      setError(resolveApiErrorMessage(cause, t('app.navigation.failed', '目录同步未完成，请重试或取消待同步操作')));
      const fresh = await query.refetch();
      if (!operation.current(controller.signal) || !fresh.data) return;
      const matches = canonical(fresh.data.configuration) === canonical(configuration);
      if (matches && fresh.data.pending) setDraft(undefined);
      if ((cancel || matches) && !fresh.data.pending && fresh.data.revision === baseline.revision + 1) {
        setError('');
        committed(fresh.data);
      }
    } finally {
      operation.finish(controller);
    }
  };
  const reload = async () => {
    const result = await query.refetch();
    if (!result.error && operation.current() && operation.isSelected()) {
      setDraft(undefined);
      setError('');
    }
  };
  return {query, endpoint, configuration, dirty, pending, stale, disabled, busy: operation.busy,
    update, write, reload, error};
}
export type ApplicationNavigationState = ReturnType<typeof useApplicationNavigation>;

export function ApplicationInformation({application, navigation, canEdit, form}: {
  application: ApplicationSummary; navigation: ApplicationNavigationState; canEdit: boolean;
  form: React.RefObject<SFormHandle | null>;
}) {
  const {t, locale} = useI18n();
  const persistedDescription = navigation.query.data?.configuration.description;
  const description = persistedDescription ?? application.description ?? '';
  return <div className="app-application-information">
    {canEdit && navigation.configuration ? <SForm ref={form} idPrefix="app-information" hideSubmit disabled={navigation.disabled}
      schema={{type: 'object', required: ['name'], properties: {
        name: localizedTextSchema(t('app.application.name', '应用名称'), 100),
        description: {type: 'string', maxLength: 500, title: t('app.application.description', '说明')},
      }}} uiSchema={{description: {'ui:widget': 'textarea'}}}
      formData={{name: navigation.configuration.name, description: navigation.configuration.description ?? description}}
      onChange={({formData}, changed) => {
        if (changed && formData) navigation.update(current => ({...current, name: formData.name,
          description: (formData.description ?? '') === description ? persistedDescription : formData.description ?? ''}));
      }} onSubmit={() => void navigation.write()}/> : <Descriptions size="small" column={1} items={[
      {key: 'name', label: t('app.application.name', '应用名称'), children: application.name},
      {key: 'description', label: t('app.application.description', '说明'), children: application.description || '—'},
    ]}/>}
    <Descriptions className="app-application-meta" size="small" column={2} items={[
      {key: 'main', label: t('app.application.mainPage', '主页面'), children: application.mainPageName},
      {key: 'updated', label: t('app.application.updatedAt', '更新时间'),
        children: application.updatedAt ? formatDateTime(application.updatedAt, locale) : '—'},
    ]}/>
  </div>;
}

type MenuTreeNode = TreeDataNode & {entry: MenuEntry; children?: MenuTreeNode[]};
type Editing = {entry: MenuEntry; creating?: boolean};

export function ApplicationMenu({applicationId, pages, navigation, canEdit, canAddPage, canDeletePage, locked,
  onEditingChange, onAddPage, onDeletePage}: {
  applicationId: string; pages: ApplicationPage[]; navigation: ApplicationNavigationState; canEdit: boolean;
  canAddPage: boolean; canDeletePage: boolean; locked: boolean; onEditingChange: (open: boolean) => void;
  onAddPage: () => void; onDeletePage: (page: ApplicationPage) => void;
}) {
  const {t, locale} = useI18n();
  const [editing, setEditing] = useState<Editing>();
  const [expanded, setExpanded] = useState<React.Key[]>();
  const [moveFailed, setMoveFailed] = useState(false);
  const rowForm = useRef<SFormHandle>(null);
  const {configuration} = navigation;
  const label = (name: LocalizedText) => resolveLocalizedText(name, locale, undefined, 'TENANT').text;
  const pageById = useMemo(() => new Map(pages.map(page => [page.id, page])), [pages]);
  const pageOrder = useMemo(() => new Map(pages.map(page => [page.id, page.sortOrder])), [pages]);
  const tooLarge = pages.length > 500;
  const entries = useMemo(() => {
    if (!configuration) return [];
    const known = new Set(configuration.pages.map(page => page.id));
    return menuEntries({...configuration, pages: [...configuration.pages,
      ...pages.filter(page => !known.has(page.id)).map(page => ({
        id: page.id, name: localizedDraft(page.name, page.nameLocalization, locale),
      }))]}, pageOrder);
  }, [configuration, pages, pageOrder, locale]);
  const editable = !navigation.disabled && !tooLarge;
  const disabled = locked || !editable;
  const closeEditor = () => {setEditing(undefined); onEditingChange(false);};
  const openEditor = (entry: MenuEntry, creating = false) => {
    if (disabled) return;
    setMoveFailed(false);
    setEditing({entry, creating});
    onEditingChange(true);
  };
  const move = (key: string, parent: string | null, sibling?: {key: string; after: boolean}) => {
    if (!configuration || disabled) return;
    const next = moveMenuEntry(configuration, entries, key, parent, sibling);
    setMoveFailed(!next);
    if (!next) return;
    navigation.update(() => next);
    if (parent) setExpanded(previous => [...new Set([...(previous ?? entries.filter(item => item.kind === 'directory').map(item => item.key)), 'directory:' + parent])]);
  };
  const siblings = new Map<string | null, MenuEntry[]>();
  for (const entry of entries) {
    const group = siblings.get(entry.parent) ?? [];
    group.push(entry);
    siblings.set(entry.parent, group);
  }
  const buildTree = (parent: string | null): MenuTreeNode[] => (siblings.get(parent) ?? []).map(entry => ({
    key: entry.key, title: label(entry.name), entry, isLeaf: entry.kind === 'page',
    children: entry.kind === 'directory' ? buildTree(entry.id) : undefined,
  }));
  const options = [{const: '', title: t('app.navigation.root', '应用根目录')},
    ...entries.filter(item => item.kind === 'directory'
      && (editing?.entry.kind !== 'directory' || !containsDirectory(entries, editing.entry.id, item.id)))
      .map(item => ({const: item.id, title: label(item.name)}))];
  const saveEntry = (values: {name: LocalizedText; parent?: string; icon?: string}) => {
    if (!editing || !configuration || !editable) return;
    const {entry, creating} = editing;
    const parent = values.parent || null;
    const changed: Navigation = entry.kind === 'directory'
      ? {...configuration, directories: creating
        ? [...configuration.directories, {...entry.value, parentId: parent, name: values.name, icon: values.icon}]
        : configuration.directories.map(item => item.id === entry.id ? {...item, name: values.name, icon: values.icon} : item)}
      : {...configuration, pages: configuration.pages.map(item => item.id === entry.id ? {...item, name: values.name} : item)};
    const next = creating || parent !== entry.parent
      ? moveMenuEntry(changed, menuEntries(changed, pageOrder), entry.key, parent) : changed;
    if (!next) {setMoveFailed(true); return;}
    navigation.update(() => next);
    setMoveFailed(false);
    closeEditor();
  };
  return <div className="app-application-menu">
    <div className="app-menu-controls">
      {canEdit && configuration && <div className="app-menu-mount">
        <label htmlFor="app-menu-parent">{t('app.navigation.mount', '挂载到租户目录')}</label>
        <EntitySelect id="app-menu-parent" endpoint={navigation.endpoint + '/directories'} value={configuration.tenantParentCode}
          placeholder={t('app.navigation.mountPlaceholder', '默认挂载在租户根目录')}
          disabled={disabled} allowClear
          source={{key: 'navigation:' + applicationId + ':' + locale, minSearchLength: 0, pageSize: 50,
            searchParams: (keyword, page, size) => ({keyword, page, size}),
            option: row => ({value: String(row.code), label: resolveLocalizedText(row.nameLocalization as LocalizedText, locale, undefined, 'TENANT', String(row.name)).text}),
            resolve: async (ids, signal) => (await Promise.all(ids.map(async code => {
              const result = await get<{content: {code: string; name: string; nameLocalization?: LocalizedText}[]}>(navigation.endpoint + '/directories',
                {keyword: code, page: 0, size: 1}, {signal});
              const row = result.content.find(item => item.code === code);
              return row ? {value: row.code, label: resolveLocalizedText(row.nameLocalization, locale, undefined, 'TENANT', row.name).text} : undefined;
            }))).filter((item): item is {value: string; label: string} => !!item),
          }} onChange={value => {if (!disabled) navigation.update(current => ({...current, tenantParentCode: value ?? null}));}}/>
      </div>}
      <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
        ...(canEdit ? [{key: 'directory', sort: 0, icon: 'FolderAddOutlined', text: t('app.navigation.add', '新增目录'),
          disabled: disabled || !configuration || configuration.directories.length >= 99}] : []),
        ...(canAddPage ? [{key: 'page', sort: 1, icon: 'PlusOutlined', text: t('app.page.create', '添加页面'),
          disabled: locked || navigation.dirty || navigation.pending || !!navigation.query.error || pages.length >= 500}] : []),
      ]} onButtonEvents={{directory: () => {
        const id = crypto.randomUUID();
        const name = {defaultValue: '', defaultLocale: locale, translations: {}};
        openEditor({kind: 'directory', key: 'directory:' + id, id, parent: null, sort: 0, value: {id, name}, name}, true);
      }, page: onAddPage}}/>
    </div>
    {tooLarge && <Alert type="warning" showIcon title={t('app.navigation.treeLimit', '当前应用超过菜单编辑上限，请先减少页面数量。')}/>}
    {moveFailed && !editing && <Alert type="warning" showIcon title={t('app.navigation.moveInvalid', '该位置超出目录层级限制或会造成循环。')}/>}
    {configuration && <div className="app-application-menu-tree">
      <Tree<MenuTreeNode> blockNode selectable={false} treeData={buildTree(null)}
        expandedKeys={expanded ?? entries.filter(item => item.kind === 'directory').map(item => item.key)}
        onExpand={setExpanded} draggable={!disabled}
        allowDrop={({dragNode, dropNode, dropPosition}) => dragNode.key !== dropNode.key
          && (dropPosition !== 0 || dropNode.entry.kind === 'directory')
          && (dragNode.entry.kind !== 'directory'
            || !containsDirectory(entries, dragNode.entry.id, dropPosition === 0 ? dropNode.entry.id : dropNode.entry.parent))}
        onDrop={info => {
          const target = info.node.entry;
          if (!info.dropToGap) {if (target.kind === 'directory') move(String(info.dragNode.key), target.id); return;}
          const after = info.dropPosition > Number(info.node.pos.split('-').pop());
          move(String(info.dragNode.key), target.parent, {key: target.key, after});
        }}
        titleRender={({entry}) => {
          const group = siblings.get(entry.parent) ?? [];
          const position = group.indexOf(entry);
          const page = entry.kind === 'page' ? pageById.get(entry.id) : undefined;
          const childCount = entry.kind === 'directory' ? (siblings.get(entry.id)?.length ?? 0) : 0;
          const mayDeletePage = !!page && canDeletePage && draftPage(page);
          const mayDeleteFolder = canEdit && entry.kind === 'directory' && childCount === 0;
          const actions = [
            ...(canEdit ? [
              {key: 'edit', sort: 0, icon: 'EditOutlined', text: t('app.navigation.edit', '编辑'), disabled},
              {key: 'up', sort: 1, icon: 'ArrowUpOutlined', text: t('app.navigation.moveUp', '上移'), disabled: disabled || position < 1},
              {key: 'down', sort: 2, icon: 'ArrowDownOutlined', text: t('app.navigation.moveDown', '下移'), disabled: disabled || position >= group.length - 1},
            ] : []),
            ...(mayDeletePage || mayDeleteFolder ? [{key: 'delete', sort: 3, icon: 'DeleteOutlined',
              text: t('app.navigation.delete', '删除'), danger: true,
              disabled: mayDeletePage ? locked || navigation.dirty || navigation.pending : disabled}] : []),
          ];
          const badge = entry.kind === 'directory'
            ? <span className="app-menu-tree-count">{childCount}</span>
            : page && <span className="app-menu-tree-badges">
              {page.kind === 'MAIN' && <Tag color="blue">{t('app.application.mainPage', '主页面')}</Tag>}
              {page.status === 'PUBLISHED' && <Tag color="green">{t('app.status.published', '已发布')}</Tag>}
              {page.status === 'OFFLINING' && <Tag color="processing">{t('app.resource.offlining', '下线中')}</Tag>}
              {page.status === 'OFFLINE' && <Tag>{t('app.resource.offline', '已下线')}</Tag>}
              {page.status === 'DRAFT' && page.kind !== 'MAIN' && <Tag>{t('app.status.draft', '草稿')}</Tag>}
            </span>;
          return <span className="app-menu-tree-node">
            <span className="app-menu-tree-main">
              {!disabled && <span className="app-menu-tree-grip" aria-hidden="true">{createIcon('HolderOutlined')}</span>}
              <span className={'app-menu-tree-icon ' + (entry.kind === 'directory' ? 'is-directory' : 'is-page')} aria-hidden="true">
                {createIcon(entry.kind === 'directory' ? entry.value.icon || 'FolderOutlined' : 'FileOutlined')}
              </span>
              <span className="app-menu-tree-label">{label(entry.name)}</span>
              {badge}
            </span>
            {actions.length > 0 && <span className="app-menu-tree-actions"><TableActions selectedKeys={[entry.key]} selectedRows={[entry]} menu={{trigger: 'click', disabled: locked}}
              buttons={actions} onButtonEvents={{
                edit: () => openEditor(entry),
                up: () => {if (position > 0) move(entry.key, entry.parent, {key: group[position - 1].key, after: false});},
                down: () => {if (position < group.length - 1) move(entry.key, entry.parent, {key: group[position + 1].key, after: true});},
                delete: () => {
                  if (mayDeletePage && page) onDeletePage(page);
                  else if (mayDeleteFolder && !disabled) navigation.update(current => ({...current,
                    directories: current.directories.filter(item => item.id !== entry.id)}));
                },
              }}/></span>}
          </span>;
        }}/>
    </div>}
    {!disabled && configuration && <div className="app-menu-tree-hint">
      {t('app.navigation.dragHint', '支持拖拽节点排序或移入目录，点击右侧菜单可编辑名称、图标和顺序')}
    </div>}
    {editing && <ResourceDrawer open title={editing.creating ? t('app.navigation.add', '新增目录') : t('app.navigation.edit', '编辑')}
      placement="right" defaultWidth={520} onClose={closeEditor}>
      {moveFailed && <Alert type="warning" showIcon title={t('app.navigation.moveInvalid', '该位置超出目录层级限制或会造成循环。')}/>}
      <SForm ref={rowForm} idPrefix="app-menu-entry" hideSubmit schema={{type: 'object', required: ['name'], properties: {
        name: localizedTextSchema(t('app.navigation.name', '名称'), 100),
        parent: {type: 'string', title: t('app.navigation.parent', '上级目录'), oneOf: options},
        ...(editing.entry.kind === 'directory' ? {icon: {type: 'string' as const, title: t('app.navigation.icon', '图标'), pattern: '^[A-Za-z0-9]{1,60}$'}} : {}),
      }}} formData={{name: editing.entry.name, parent: editing.entry.parent ?? '',
        icon: editing.entry.kind === 'directory' ? editing.entry.value.icon : undefined}}
        onSubmit={({formData}) => {if (formData) saveEntry(formData);}}/>
      <TableActions selectedKeys={[]} selectedRows={[]} buttons={[{key: 'apply', sort: 0, icon: 'CheckOutlined',
        text: t('app.navigation.apply', '应用'), type: 'primary', disabled: !editable}]}
        onButtonEvents={{apply: () => rowForm.current?.submit()}}/>
    </ResourceDrawer>}
  </div>;
}
