import {useEffect, useMemo, useState, type Key} from 'react';
import {Empty, Input, Tree} from 'antd';
import type {DataNode} from 'antd/es/tree';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {createIcon} from '@simplepoint/shared/types/icon';
import type {FormComponentDefinition} from '../FormRuntime/contracts';
import type {DesignDocument} from './contracts';
import {componentIcon} from './presentation';

type Props = {
  document: DesignDocument;
  selectedId: string;
  onSelect: (componentId: string) => void;
};

/** Inline searchable component outline embedded in the left sidebar and navigation drawer. */
export default function DesignerOutline({document, selectedId, onSelect}: Props) {
  const {t} = useI18n();
  const [search, setSearch] = useState('');
  const [expanded, setExpanded] = useState<Key[]>([]);

  const {nodes, ancestors, allKeys} = useMemo(() => {
    const ancestorKeys: string[] = [];
    const keys: string[] = [];
    const term = search.trim().toLocaleLowerCase();
    const build = (node: FormComponentDefinition, parents: string[], sceneName: string): DataNode | undefined => {
      keys.push(node.componentId);
      if (node.componentId === selectedId) ancestorKeys.push(...parents);
      const field = document.fields.find((item) => item.fieldId === node.fieldId);
      const label = node.label || field?.label || node.componentType;
      const children = node.children
        .map((child) => build(child, [...parents, node.componentId], sceneName))
        .filter((item): item is DataNode => Boolean(item));
      const matches = [label, field?.label, field?.storageCode, sceneName].some((value) =>
        value?.toLocaleLowerCase().includes(term),
      );
      if (term && !matches && !children.length) return undefined;
      return {
        key: node.componentId,
        title: parents.length ? label : `${sceneName} · ${label}`,
        icon: createIcon(componentIcon(node.componentType)),
        children,
      };
    };
    return {
      nodes: document.scenes
        .map((scene) => build(scene.root, [], scene.name))
        .filter((item): item is DataNode => Boolean(item)),
      ancestors: ancestorKeys,
      allKeys: keys,
    };
  }, [document, selectedId, search]);

  useEffect(() => {
    setExpanded((current) => {
      const next = [...new Set([...current, ...ancestors])];
      return next.length === current.length ? current : next;
    });
  }, [ancestors]);

  return (
    <div className="sp-form-outline">
      <div className="sp-form-sidebar-search">
        <Input
          allowClear
          size="small"
          prefix={createIcon('SearchOutlined')}
          placeholder={t('app.designer.searchOutline', '搜索组件或字段')}
          value={search}
          onChange={(event) => setSearch(event.target.value)}
        />
      </div>
      <div className="sp-form-outline-tree">
        {nodes.length ? (
          <Tree
            showIcon
            blockNode
            treeData={nodes}
            selectedKeys={selectedId ? [selectedId] : []}
            expandedKeys={search ? allKeys : expanded}
            onExpand={(keys) => setExpanded(keys)}
            onSelect={(keys) => {
              if (keys.length) onSelect(String(keys[0]));
            }}
          />
        ) : (
          <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={t('app.designer.noMatch', '未找到匹配项')} />
        )}
      </div>
    </div>
  );
}
