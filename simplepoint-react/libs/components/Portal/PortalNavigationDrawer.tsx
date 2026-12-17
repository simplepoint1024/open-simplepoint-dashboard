import {createIcon} from '@simplepoint/shared/types/icon';
import {Alert, App, Empty, Input, InputNumber, Select, Space, Spin, Tag, Typography} from 'antd';
import {useCallback, useEffect, useState} from 'react';
import LocalizedText, {type LanguageOption} from '../LocalizedText';
import ResourceDrawer from '../ResourceDrawer';
import TableActions from '../Table/Actions';
import {
  fetchPortalNavigation,
  savePortalNavigation,
  searchPortalParentDirectories,
} from './api';
import {createLocalizedValue, resolvePortalText} from './model';
import type {
  PortalNavDirectoryView,
  PortalNavPlacementView,
  PortalNavigationView,
  PortalParentDirectoryOption,
} from './types';

const DEFAULT_LANGUAGES: LanguageOption[] = [
  {code: 'zh-CN', name: '简体中文'},
  {code: 'en-US', name: 'English'},
];

export interface PortalNavigationDrawerProps {
  open: boolean;
  locale: string;
  t: (key: string, fallback?: string) => string;
  onClose: () => void;
  onSaved?: () => void;
}

export default function PortalNavigationDrawer({
  open,
  locale,
  t,
  onClose,
  onSaved,
}: PortalNavigationDrawerProps) {
  const {message} = App.useApp();
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [nav, setNav] = useState<PortalNavigationView | null>(null);
  const [rootName, setRootName] = useState('企业门户');
  const [rootNameLoc, setRootNameLoc] = useState(() => createLocalizedValue('企业门户'));
  const [rootIcon, setRootIcon] = useState('LayoutOutlined');
  const [tenantParentCode, setTenantParentCode] = useState<string | undefined>(undefined);
  const [directories, setDirectories] = useState<PortalNavDirectoryView[]>([]);
  const [placements, setPlacements] = useState<PortalNavPlacementView[]>([]);
  const [parentOptions, setParentOptions] = useState<PortalParentDirectoryOption[]>([]);

  const load = useCallback(
    async (signal?: AbortSignal) => {
      setLoading(true);
      try {
        const [navRes, parentsRes] = await Promise.all([
          fetchPortalNavigation(signal),
          searchPortalParentDirectories({limit: 100}, signal).catch(() => ({
            content: [],
            totalElements: 0,
          })),
        ]);
        if (signal?.aborted) return;
        setNav(navRes);
        setRootName(navRes.rootName || '企业门户');
        setRootNameLoc(
          navRes.rootNameLocalization ?? createLocalizedValue(navRes.rootName || '企业门户'),
        );
        setRootIcon(navRes.rootIcon || 'LayoutOutlined');
        setTenantParentCode(navRes.tenantParentCode ?? undefined);
        setDirectories(navRes.directories ?? []);
        setPlacements(navRes.placements ?? []);
        setParentOptions(parentsRes.content ?? []);
      } catch (err) {
        if (!signal?.aborted) {
          message.error(
            err instanceof Error ? err.message : t('portal.nav.loadFailed', '加载门户目录配置失败'),
          );
        }
      } finally {
        if (!signal?.aborted) {
          setLoading(false);
        }
      }
    },
    [message, t],
  );

  useEffect(() => {
    if (!open) return;
    const controller = new AbortController();
    void load(controller.signal);
    return () => controller.abort();
  }, [open, load]);

  const handleAddDirectory = () => {
    const idx = directories.length + 1;
    const id = `dir_${Date.now()}_${idx}`;
    const name = `${t('portal.nav.newDirPrefix', '门户分组')} ${idx}`;
    setDirectories(prev => [
      ...prev,
      {
        id,
        parentId: null,
        code: `portal_dir_${idx}`,
        name,
        nameLocalization: createLocalizedValue(name),
        icon: 'FolderOutlined',
        sortOrder: idx * 10,
      },
    ]);
  };

  const handleUpdateDir = (id: string, patch: Partial<PortalNavDirectoryView>) => {
    setDirectories(prev => prev.map(dir => (dir.id === id ? {...dir, ...patch} : dir)));
  };

  const handleRemoveDir = (id: string) => {
    setDirectories(prev =>
      prev
        .filter(dir => dir.id !== id)
        .map(dir => (dir.parentId === id ? {...dir, parentId: null} : dir)),
    );
    setPlacements(prev =>
      prev.map(p => (p.directoryId === id ? {...p, directoryId: null} : p)),
    );
  };

  const handleSave = async () => {
    setSaving(true);
    try {
      const updated = await savePortalNavigation({
        rootName: rootName.trim() || '企业门户',
        rootNameLocalization: rootNameLoc,
        rootIcon: rootIcon.trim() || 'LayoutOutlined',
        tenantParentCode: tenantParentCode || null,
        directories,
        placements: placements.map(p => ({
          portalId: p.portalId,
          directoryId: p.directoryId ?? null,
          sortOrder: p.sortOrder,
        })),
      });
      setNav(updated);
      setDirectories(updated.directories ?? []);
      setPlacements(updated.placements ?? []);
      message.success(t('portal.nav.saved', '门户目录与菜单配置已同步到租户资源'));
      onSaved?.();
      onClose();
    } catch (err) {
      message.error(err instanceof Error ? err.message : t('portal.nav.saveFailed', '同步门户目录配置失败'));
    } finally {
      setSaving(false);
    }
  };

  const dirSelectOptions = [
    {value: '', label: t('portal.nav.mountRoot', '挂在门户根目录下')},
    ...directories.map(dir => ({
      value: dir.id,
      label: `${resolvePortalText(dir.nameLocalization, dir.name, locale)} (${dir.code})`,
    })),
  ];

  return (
    <ResourceDrawer
      rootClassName="sp-portal-navigation-drawer"
      placement="right"
      defaultWidth={720}
      minWidth={480}
      locked={saving}
      title={
        <Space size={8}>
          {createIcon('MenuOutlined')}
          <span>{t('portal.nav.drawerTitle', '门户目录与菜单入口配置')}</span>
          {nav && <Tag color="blue">rev.{nav.navigationRevision}</Tag>}
        </Space>
      }
      open={open}
      onClose={() => {
        if (!saving) onClose();
      }}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'cancelNav',
              sort: 0,
              text: t('cancel', '取消'),
              disabled: saving,
              onClick: onClose,
            },
            {
              key: 'saveNav',
              sort: 1,
              type: 'primary',
              icon: 'CheckOutlined',
              text: t('portal.nav.save', '保存并同步菜单'),
              loading: saving,
              disabled: loading || saving,
              onClick: () => void handleSave(),
            },
          ]}
        />
      }
    >
      <div style={{flex: 1, minHeight: 0, overflow: 'auto'}}>
      {loading ? (
        <div style={{padding: 48, textAlign: 'center'}}>
          <Spin />
        </div>
      ) : (
        <Space orientation="vertical" size={16} style={{width: '100%'}}>
          <Alert
            type="info"
            showIcon
            title={t(
              'portal.nav.hint',
              '已发布的租户门户会自动注册为租户托管资源，可在此自定义目录结构、选择上级挂载菜单并分配到角色权限。',
            )}
          />

          <div className="sp-portal-prop-section">
            <Typography.Text strong>{t('portal.nav.rootSection', '根菜单设置')}</Typography.Text>
            <div className="sp-portal-prop-field">
              <span className="sp-portal-prop-label">{t('portal.nav.rootName', '根菜单名称')}</span>
              <LocalizedText
                value={rootNameLoc}
                locale={locale}
                languages={DEFAULT_LANGUAGES}
                maxLength={100}
                onChange={next => {
                  setRootName(next.defaultValue);
                  setRootNameLoc(next);
                }}
              />
            </div>
            <Space size={12} wrap style={{width: '100%'}}>
              <div className="sp-portal-prop-field" style={{minWidth: 200}}>
                <span className="sp-portal-prop-label">{t('portal.nav.rootIcon', '根菜单图标')}</span>
                <Input
                  value={rootIcon}
                  placeholder="LayoutOutlined"
                  onChange={e => setRootIcon(e.target.value)}
                />
              </div>
              <div className="sp-portal-prop-field" style={{minWidth: 320, flex: 1}}>
                <span className="sp-portal-prop-label">
                  {t('portal.nav.parentDir', '挂载到上级租户目录（留空则作为一级目录）')}
                </span>
                <Select
                  allowClear
                  showSearch
                  optionFilterProp="label"
                  placeholder={t('portal.nav.parentDirPlaceholder', '顶级菜单（不挂载到其他目录）')}
                  value={tenantParentCode}
                  options={parentOptions.map(opt => ({
                    value: opt.code,
                    label: `${resolvePortalText(opt.nameLocalization, opt.name, locale)} (${opt.code})`,
                  }))}
                  onChange={val => setTenantParentCode(val || undefined)}
                />
              </div>
            </Space>
          </div>

          <div className="sp-portal-prop-section">
            <div className="sp-portal-prop-row">
              <Typography.Text strong>
                {t('portal.nav.directoriesSection', '自定义子目录')} ({directories.length})
              </Typography.Text>
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'addDir',
                    sort: 0,
                    size: 'small',
                    icon: 'FolderAddOutlined',
                    text: t('portal.nav.addDirectory', '新建目录'),
                    onClick: handleAddDirectory,
                  },
                ]}
              />
            </div>
            {directories.length === 0 ? (
              <Empty
                image={Empty.PRESENTED_IMAGE_SIMPLE}
                description={t('portal.nav.noDirectories', '暂无子目录，门户将直接展示在根目录下')}
              />
            ) : (
              <Space orientation="vertical" size={10} style={{width: '100%'}}>
                {directories.map(dir => (
                  <div
                    key={dir.id}
                    style={{
                      padding: 12,
                      borderRadius: 8,
                      border: '1px solid var(--ant-color-border-secondary)',
                      display: 'flex',
                      flexDirection: 'column',
                      gap: 8,
                    }}
                  >
                    <div className="sp-portal-prop-row">
                      <Space size={8}>
                        {createIcon(dir.icon || 'FolderOutlined')}
                        <Typography.Text strong>
                          {resolvePortalText(dir.nameLocalization, dir.name, locale)}
                        </Typography.Text>
                      </Space>
                      <TableActions
                        appearance="row"
                        selectedKeys={[]}
                        selectedRows={[]}
                        buttons={[
                          {
                            key: 'removeDir',
                            sort: 0,
                            icon: 'DeleteOutlined',
                            danger: true,
                            text: t('action.delete', '删除'),
                            onClick: () => handleRemoveDir(dir.id),
                          },
                        ]}
                      />
                    </div>
                    <Space size={8} wrap>
                      <Input
                        size="small"
                        style={{width: 150}}
                        placeholder={t('portal.nav.dirCode', '目录编码')}
                        value={dir.code}
                        onChange={e => handleUpdateDir(dir.id, {code: e.target.value})}
                      />
                      <Input
                        size="small"
                        style={{width: 150}}
                        placeholder={t('portal.nav.dirIcon', '图标')}
                        value={dir.icon ?? ''}
                        onChange={e => handleUpdateDir(dir.id, {icon: e.target.value})}
                      />
                      <Select
                        size="small"
                        style={{width: 190}}
                        value={dir.parentId ?? ''}
                        options={[
                          {value: '', label: t('portal.nav.mountRoot', '挂在门户根目录下')},
                          ...directories
                            .filter(candidate => candidate.id !== dir.id)
                            .map(candidate => ({
                              value: candidate.id,
                              label: resolvePortalText(
                                candidate.nameLocalization,
                                candidate.name,
                                locale,
                              ),
                            })),
                        ]}
                        onChange={val => handleUpdateDir(dir.id, {parentId: val || null})}
                      />
                      <InputNumber
                        size="small"
                        style={{width: 88}}
                        value={dir.sortOrder}
                        onChange={val => handleUpdateDir(dir.id, {sortOrder: typeof val === 'number' ? val : 0})}
                      />
                    </Space>
                    <LocalizedText
                      value={dir.nameLocalization ?? createLocalizedValue(dir.name)}
                      locale={locale}
                      languages={DEFAULT_LANGUAGES}
                      maxLength={100}
                      onChange={next =>
                        handleUpdateDir(dir.id, {
                          name: next.defaultValue,
                          nameLocalization: next,
                        })
                      }
                    />
                  </div>
                ))}
              </Space>
            )}
          </div>

          <div className="sp-portal-prop-section">
            <Typography.Text strong>
              {t('portal.nav.placementsSection', '门户菜单归属')} ({placements.length})
            </Typography.Text>
            {placements.length === 0 ? (
              <Empty
                image={Empty.PRESENTED_IMAGE_SIMPLE}
                description={t('portal.nav.noPublishedPortals', '暂无可编排的门户')}
              />
            ) : (
              <Space orientation="vertical" size={8} style={{width: '100%'}}>
                {placements.map(item => (
                  <div
                    key={item.portalId}
                    className="sp-portal-prop-row"
                    style={{
                      padding: '8px 12px',
                      borderRadius: 8,
                      border: '1px solid var(--ant-color-border-secondary)',
                    }}
                  >
                    <div style={{minWidth: 0, flex: 1}}>
                      <Space size={6} wrap>
                        <Typography.Text strong>
                          {resolvePortalText(item.portalNameLocalization, item.portalName, locale)}
                        </Typography.Text>
                        <Tag color={item.status === 'PUBLISHED' ? 'green' : 'default'}>
                          {item.status === 'PUBLISHED'
                            ? t('portal.status.PUBLISHED', '已发布')
                            : item.status === 'DRAFT'
                              ? t('portal.status.DRAFT', '草稿')
                              : item.status === 'ARCHIVED'
                                ? t('portal.status.ARCHIVED', '已归档')
                                : item.status}
                        </Tag>
                        {item.resourceCode && (
                          <Tag color="geekblue" style={{fontSize: 11}}>
                            {item.resourceCode}
                          </Tag>
                        )}
                      </Space>
                    </div>
                    <Space size={8}>
                      <Select
                        size="small"
                        style={{width: 210}}
                        value={item.directoryId ?? ''}
                        options={dirSelectOptions}
                        onChange={val =>
                          setPlacements(prev =>
                            prev.map(p =>
                              p.portalId === item.portalId ? {...p, directoryId: val || null} : p,
                            ),
                          )
                        }
                      />
                      <InputNumber
                        size="small"
                        style={{width: 78}}
                        value={item.sortOrder}
                        onChange={val =>
                          setPlacements(prev =>
                            prev.map(p =>
                              p.portalId === item.portalId
                                ? {...p, sortOrder: typeof val === 'number' ? val : 0}
                                : p,
                            ),
                          )
                        }
                      />
                    </Space>
                  </div>
                ))}
              </Space>
            )}
          </div>
        </Space>
      )}
      </div>
    </ResourceDrawer>
  );
}
