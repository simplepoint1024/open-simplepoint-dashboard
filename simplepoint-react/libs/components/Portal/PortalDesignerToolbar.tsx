import {createIcon} from '@simplepoint/shared/types/icon';
import {Tag, Typography} from 'antd';
import TableActions from '../Table/Actions';
import {resolvePortalText} from './model';
import type {PortalDesignerMeta} from './PortalDesigner';
import {MAX_PORTAL_WIDGETS} from './types';

export interface PortalDesignerToolbarProps {
  meta: PortalDesignerMeta;
  locale: string;
  widgetCount: number;
  blockingErrorCount: number;
  dirty?: boolean;
  saving: boolean;
  previewMode: boolean;
  canUndo: boolean;
  canRedo: boolean;
  canPreview: boolean;
  canRevisions: boolean;
  canSave: boolean;
  canPublish: boolean;
  t: (key: string, fallback?: string) => string;
  onBack: () => void;
  onOpenSettings: () => void;
  onUndo: () => void;
  onRedo: () => void;
  onTogglePreview: () => void;
  onOpenRevisions: () => void;
  onSaveDraft: () => void;
  onSaveAndPublish: () => void;
}

export function PortalDesignerToolbar({
  meta,
  locale,
  widgetCount,
  blockingErrorCount,
  dirty = false,
  saving,
  previewMode,
  canUndo,
  canRedo,
  canPreview,
  canRevisions,
  canSave,
  canPublish,
  t,
  onBack,
  onOpenSettings,
  onUndo,
  onRedo,
  onTogglePreview,
  onOpenRevisions,
  onSaveDraft,
  onSaveAndPublish,
}: PortalDesignerToolbarProps) {
  return (
    <header className="sp-portal-designer-header">
      <div className="sp-portal-designer-header-left">
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'back',
              sort: 0,
              icon: 'ArrowLeftOutlined',
              text: t('portal.action.back', '返回列表'),
              disabled: saving,
              onClick: onBack,
            },
          ]}
        />
        <Typography.Text strong ellipsis>
          {resolvePortalText(meta.nameLocalization, meta.name, locale) || '未命名企业门户'}
        </Typography.Text>
        <Tag color="blue">
          {t('portal.switcher.priority', `优先级 ${meta.priority}`).replace('{{priority}}', String(meta.priority))}
        </Tag>
        <Tag>
          {widgetCount} / {MAX_PORTAL_WIDGETS}
        </Tag>
        {blockingErrorCount > 0 && (
          <Tag color="red" icon={createIcon('WarningOutlined')}>
            {blockingErrorCount} 项待补齐
          </Tag>
        )}
      </div>
      <div className="sp-portal-designer-header-right">
        <Tag color={saving ? 'processing' : dirty ? 'warning' : 'success'} style={{marginInlineEnd: 0}}>
          {saving
            ? t('portal.status.saving', '正在保存')
            : dirty
              ? t('portal.status.unsaved', '未保存')
              : t('portal.status.saved', '已保存')}
        </Tag>
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'settings',
              sort: 0,
              icon: 'SettingOutlined',
              text: t('portal.action.settings', '门户属性与受众'),
              disabled: saving,
              onClick: onOpenSettings,
            },
            {
              key: 'undo',
              sort: 1,
              icon: 'UndoOutlined',
              text: t('portal.action.undo', '撤销'),
              disabled: saving || previewMode || !canUndo,
              onClick: onUndo,
            },
            {
              key: 'redo',
              sort: 2,
              icon: 'RedoOutlined',
              text: t('portal.action.redo', '重做'),
              disabled: saving || previewMode || !canRedo,
              onClick: onRedo,
            },
            ...(canPreview
              ? [
                  {
                    key: 'preview',
                    sort: 3,
                    icon: 'EyeOutlined',
                    type: previewMode ? ('primary' as const) : ('default' as const),
                    text: previewMode
                      ? t('portal.action.exitPreview', '退出预览')
                      : t('portal.action.preview', '视角预览'),
                    disabled: saving,
                    onClick: onTogglePreview,
                  },
                ]
              : []),
            ...(meta.id && canRevisions
              ? [
                  {
                    key: 'revisions',
                    sort: 3.5,
                    icon: 'HistoryOutlined',
                    text: t('portal.revisions.button', '版本历史'),
                    disabled: saving,
                    onClick: onOpenRevisions,
                  },
                ]
              : []),
            ...(canSave
              ? [
                  {
                    key: 'saveDraft',
                    sort: 4,
                    icon: 'SaveOutlined',
                    text: t('portal.action.saveDraft', '保存草稿'),
                    loading: saving,
                    disabled: saving,
                    onClick: onSaveDraft,
                  },
                ]
              : []),
            ...(canSave && canPublish
              ? [
                  {
                    key: 'publish',
                    sort: 5,
                    icon: 'RocketOutlined',
                    type: 'primary' as const,
                    text: t('portal.action.saveAndPublish', '保存并发布'),
                    loading: saving,
                    disabled: saving,
                    onClick: onSaveAndPublish,
                  },
                ]
              : []),
          ]}
        />
      </div>
    </header>
  );
}
