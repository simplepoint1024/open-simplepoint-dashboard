import LocalizedText, {type LanguageOption} from '../LocalizedText';
import type {LocalizedText as LocalizedTextValue} from '@simplepoint/shared/i18n/localizedText';
import TableActions from '../Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {createIcon} from '@simplepoint/shared/types/icon';
import {Alert, App, Drawer, Empty, Input, InputNumber, Select, Space, Spin, Tag, Typography} from 'antd';
import {useCallback, useEffect, useState} from 'react';

const DEFAULT_LANGUAGES: LanguageOption[] = [
  {code: 'zh-CN', name: '简体中文'},
  {code: 'en-US', name: 'English'},
];

function createLocalized(defaultValue: string, locale = 'zh-CN'): LocalizedTextValue {
  return {
    defaultValue,
    defaultLocale: locale,
    translations: {[locale]: defaultValue},
  };
}

function resolveLoc(loc: LocalizedTextValue | null | undefined, fallback: string, locale: string): string {
  if (!loc) return fallback;
  return loc.translations?.[locale] || loc.defaultValue || fallback;
}

export interface AnalyticsNavDirectoryItem {
  id: string;
  parentId?: string | null;
  code: string;
  name: string;
  nameLocalization?: LocalizedTextValue | null;
  icon?: string | null;
  sortOrder: number;
}

export interface AnalyticsNavPlacementItem {
  dashboardId: string;
  code: string;
  name: string;
  resourceCode?: string | null;
  directoryId?: string | null;
  sortOrder: number;
}

export interface AnalyticsNavigationState {
  rootName: string;
  rootNameLocalization?: LocalizedTextValue | null;
  rootIcon?: string | null;
  tenantParentCode?: string | null;
  navigationRevision: number;
  directories: AnalyticsNavDirectoryItem[];
  placements: AnalyticsNavPlacementItem[];
}

export interface SaveAnalyticsNavigationPayload {
  rootName: string;
  rootNameLocalization?: LocalizedTextValue | null;
  rootIcon?: string | null;
  tenantParentCode?: string | null;
  directories: Array<{
    id?: string | null;
    parentId?: string | null;
    name: string;
    nameLocalization?: LocalizedTextValue | null;
    icon?: string | null;
    sortOrder?: number | null;
  }>;
  placements: Array<{
    dashboardId: string;
    directoryId?: string | null;
    sortOrder?: number | null;
  }>;
}

export interface AnalyticsParentDirectoryItem {
  id: string;
  code: string;
  name: string;
  nameLocalization?: LocalizedTextValue | null;
  icon?: string | null;
}

export interface AnalyticsNavigationDrawerProps {
  open: boolean;
  locale: string;
  t: (key: string, fallback?: string) => string;
  loadNavigation: () => Promise<AnalyticsNavigationState>;
  saveNavigation: (payload: SaveAnalyticsNavigationPayload) => Promise<AnalyticsNavigationState>;
  searchParentDirectories: (keyword?: string) => Promise<AnalyticsParentDirectoryItem[]>;
  onClose: () => void;
  onSaved?: () => void;
}

interface EditableDirectory {
  id: string;
  parentId?: string | null;
  name: string;
  nameLocalization?: LocalizedTextValue | null;
  icon?: string | null;
  sortOrder: number;
}

export default function AnalyticsNavigationDrawer({
  open,
  locale,
  t,
  loadNavigation,
  saveNavigation,
  searchParentDirectories,
  onClose,
  onSaved,
}: AnalyticsNavigationDrawerProps) {
  const {message} = App.useApp();
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [nav, setNav] = useState<AnalyticsNavigationState | null>(null);
  const [rootName, setRootName] = useState('经营分析驾驶舱');
  const [rootNameLoc, setRootNameLoc] = useState<LocalizedTextValue>(() => createLocalized('经营分析驾驶舱'));
  const [rootIcon, setRootIcon] = useState('DashboardOutlined');
  const [tenantParentCode, setTenantParentCode] = useState<string | undefined>(undefined);
  const [directories, setDirectories] = useState<EditableDirectory[]>([]);
  const [placements, setPlacements] = useState<AnalyticsNavPlacementItem[]>([]);
  const [parentOptions, setParentOptions] = useState<AnalyticsParentDirectoryItem[]>([]);

  const loadData = useCallback(async () => {
    setLoading(true);
    try {
      const [navRes, parentsRes] = await Promise.all([
        loadNavigation(),
        searchParentDirectories().catch(() => [] as AnalyticsParentDirectoryItem[]),
      ]);
      setNav(navRes);
      setRootName(navRes.rootName || '经营分析驾驶舱');
      setRootNameLoc(navRes.rootNameLocalization ?? createLocalized(navRes.rootName || '经营分析驾驶舱', locale));
      setRootIcon(navRes.rootIcon || 'DashboardOutlined');
      setTenantParentCode(navRes.tenantParentCode ?? undefined);
      setDirectories(
        (navRes.directories ?? []).map(dir => ({
          id: dir.id,
          parentId: dir.parentId ?? null,
          name: dir.name,
          nameLocalization: dir.nameLocalization ?? createLocalized(dir.name, locale),
          icon: dir.icon || 'FolderOutlined',
          sortOrder: dir.sortOrder ?? 0,
        })),
      );
      setPlacements(navRes.placements ?? []);
      setParentOptions(parentsRes ?? []);
    } catch (err) {
      message.error(resolveApiErrorMessage(err, t('app.analytics.nav.loadFailed', '加载驾驶舱导航配置失败')));
    } finally {
      setLoading(false);
    }
  }, [loadNavigation, searchParentDirectories, locale, message, t]);

  useEffect(() => {
    if (open) {
      void loadData();
    }
  }, [open, loadData]);

  const handleAddDirectory = () => {
    const id = `dir_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 6)}`;
    const defaultName = t('app.analytics.nav.newDirDefault', '新驾驶舱目录');
    setDirectories(prev => [
      ...prev,
      {
        id,
        parentId: null,
        name: defaultName,
        nameLocalization: createLocalized(defaultName, locale),
        icon: 'FolderOutlined',
        sortOrder: (prev.length + 1) * 10,
      },
    ]);
  };

  const handleRemoveDirectory = (dirId: string) => {
    setDirectories(prev =>
      prev
        .filter(d => d.id !== dirId)
        .map(d => (d.parentId === dirId ? {...d, parentId: null} : d)),
    );
    setPlacements(prev =>
      prev.map(p => (p.directoryId === dirId ? {...p, directoryId: null} : p)),
    );
  };

  const handleSave = async () => {
    setSaving(true);
    try {
      await saveNavigation({
        rootName: rootName.trim() || '经营分析驾驶舱',
        rootNameLocalization: rootNameLoc,
        rootIcon: rootIcon.trim() || 'DashboardOutlined',
        tenantParentCode: tenantParentCode?.trim() || null,
        directories: directories.map((d, idx) => ({
          id: d.id,
          parentId: d.parentId ?? null,
          name: d.name.trim() || t('app.analytics.nav.newDirDefault', '驾驶舱目录'),
          nameLocalization: d.nameLocalization ?? createLocalized(d.name, locale),
          icon: d.icon?.trim() || 'FolderOutlined',
          sortOrder: Number.isFinite(d.sortOrder) ? d.sortOrder : idx * 10,
        })),
        placements: placements.map(p => ({
          dashboardId: p.dashboardId,
          directoryId: p.directoryId ?? null,
          sortOrder: p.sortOrder,
        })),
      });
      message.success(t('app.analytics.nav.saved', '驾驶舱目录与菜单已同步'));
      onSaved?.();
      onClose();
    } catch (err) {
      message.error(resolveApiErrorMessage(err, t('app.analytics.nav.saveFailed', '保存驾驶舱导航配置失败')));
    } finally {
      setSaving(false);
    }
  };

  const dirSelectOptions = [
    {value: '__ROOT__', label: t('app.analytics.nav.mountRoot', '直接挂载到根目录')},
    ...directories.map(d => ({
      value: d.id,
      label: resolveLoc(d.nameLocalization, d.name, locale),
    })),
  ];

  return (
    <Drawer
      title={
        <Space size={8}>
          {createIcon('ApartmentOutlined')}
          <span>{t('app.analytics.nav.drawerTitle', '驾驶舱目录与菜单配置')}</span>
          {nav && <Tag style={{marginInlineEnd: 0}}>rev {nav.navigationRevision}</Tag>}
        </Space>
      }
      open={open}
      width={680}
      onClose={onClose}
      destroyOnHidden
      extra={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'cancel',
              sort: 0,
              text: t('cancel', '取消'),
              disabled: saving,
              onClick: onClose,
            },
            {
              key: 'save',
              sort: 1,
              type: 'primary',
              icon: 'CheckOutlined',
              text: t('app.analytics.nav.save', '保存并同步菜单'),
              loading: saving,
              disabled: loading || saving,
              onClick: () => void handleSave(),
            },
          ]}
        />
      }
    >
      <Spin spinning={loading}>
        <Space direction="vertical" size={16} style={{width: '100%'}}>
          <Alert
            type="info"
            showIcon
            title={t(
              'app.analytics.nav.hint',
              '已发布的经营分析驾驶舱会自动注册为托管资源并开放独立数据权限（与底层表单数据权限严格取交集），可在此配置自定义目录与菜单归属并在角色管理中按需授权。',
            )}
          />

          <section style={{display: 'flex', flexDirection: 'column', gap: 10}}>
            <Typography.Text strong>
              {t('app.analytics.nav.rootSection', '根导航目录设置')}
            </Typography.Text>
            <div>
              <Typography.Text type="secondary" style={{fontSize: 12, display: 'block', marginBottom: 4}}>
                {t('app.analytics.nav.parentDir', '挂载到上级平台目录（可选）')}
              </Typography.Text>
              <Select
                allowClear
                showSearch
                style={{width: '100%'}}
                placeholder={t('app.analytics.nav.parentDirPlaceholder', '留空则作为顶级导航目录展示')}
                value={tenantParentCode}
                onChange={val => setTenantParentCode(val || undefined)}
                options={parentOptions.map(opt => ({
                  value: opt.code,
                  label: `${resolveLoc(opt.nameLocalization, opt.name, locale)} (${opt.code})`,
                }))}
              />
            </div>
            <div>
              <Typography.Text type="secondary" style={{fontSize: 12, display: 'block', marginBottom: 4}}>
                {t('app.analytics.nav.rootName', '根目录名称')}
              </Typography.Text>
              <LocalizedText
                value={rootNameLoc}
                locale={locale}
                languages={DEFAULT_LANGUAGES}
                maxLength={100}
                onChange={next => {
                  setRootNameLoc(next);
                  setRootName(next.defaultValue);
                }}
              />
            </div>
            <div>
              <Typography.Text type="secondary" style={{fontSize: 12, display: 'block', marginBottom: 4}}>
                {t('app.analytics.nav.rootIcon', '根目录图标')}
              </Typography.Text>
              <Input
                value={rootIcon}
                maxLength={64}
                placeholder="DashboardOutlined"
                onChange={e => setRootIcon(e.target.value)}
              />
            </div>
          </section>

          <section style={{display: 'flex', flexDirection: 'column', gap: 10}}>
            <div style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between'}}>
              <Typography.Text strong>
                {t('app.analytics.nav.directoriesSection', '自定义子目录分组')}
              </Typography.Text>
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'addDir',
                    sort: 0,
                    icon: 'FolderAddOutlined',
                    text: t('app.analytics.nav.addDirectory', '新增目录'),
                    disabled: saving || directories.length >= 50,
                    onClick: handleAddDirectory,
                  },
                ]}
              />
            </div>
            {directories.length === 0 ? (
              <Empty
                image={Empty.PRESENTED_IMAGE_SIMPLE}
                description={t('app.analytics.nav.noDirectories', '暂未创建子目录，已发布驾驶舱将直接挂载在根目录下')}
              />
            ) : (
              <Space direction="vertical" size={8} style={{width: '100%'}}>
                {directories.map(dir => (
                  <div
                    key={dir.id}
                    style={{
                      border: '1px solid var(--ant-color-border-secondary)',
                      borderRadius: 8,
                      padding: 10,
                      display: 'flex',
                      flexDirection: 'column',
                      gap: 8,
                    }}
                  >
                    <div style={{display: 'flex', alignItems: 'center', gap: 8}}>
                      <div style={{flex: 1}}>
                        <LocalizedText
                          value={dir.nameLocalization ?? createLocalized(dir.name, locale)}
                          locale={locale}
                          languages={DEFAULT_LANGUAGES}
                          maxLength={100}
                          onChange={next =>
                            setDirectories(prev =>
                              prev.map(item =>
                                item.id === dir.id
                                  ? {...item, name: next.defaultValue, nameLocalization: next}
                                  : item,
                              ),
                            )
                          }
                        />
                      </div>
                      <TableActions
                        appearance="row"
                        selectedKeys={[]}
                        selectedRows={[]}
                        buttons={[
                          {
                            key: 'removeDir',
                            sort: 0,
                            icon: 'DeleteOutlined',
                            iconOnly: true,
                            danger: true,
                            title: t('action.delete', '删除'),
                            onClick: () => handleRemoveDirectory(dir.id),
                          },
                        ]}
                      />
                    </div>
                    <Space size={8} wrap>
                      <Select
                        size="small"
                        style={{minWidth: 180}}
                        value={dir.parentId ?? '__ROOT__'}
                        onChange={val =>
                          setDirectories(prev =>
                            prev.map(item =>
                              item.id === dir.id
                                ? {...item, parentId: val === '__ROOT__' ? null : val}
                                : item,
                            ),
                          )
                        }
                        options={[
                          {value: '__ROOT__', label: t('app.analytics.nav.mountRoot', '直接挂载到根目录')},
                          ...directories
                            .filter(other => other.id !== dir.id)
                            .map(other => ({
                              value: other.id,
                              label: resolveLoc(other.nameLocalization, other.name, locale),
                            })),
                        ]}
                      />
                      <Input
                        size="small"
                        style={{width: 150}}
                        value={dir.icon ?? ''}
                        placeholder="FolderOutlined"
                        onChange={e =>
                          setDirectories(prev =>
                            prev.map(item =>
                              item.id === dir.id ? {...item, icon: e.target.value} : item,
                            ),
                          )
                        }
                      />
                      <InputNumber
                        size="small"
                        min={0}
                        max={9999}
                        value={dir.sortOrder}
                        addonBefore={t('app.analytics.nav.sort', '排序')}
                        onChange={val =>
                          setDirectories(prev =>
                            prev.map(item =>
                              item.id === dir.id
                                ? {...item, sortOrder: typeof val === 'number' ? val : 0}
                                : item,
                            ),
                          )
                        }
                      />
                    </Space>
                  </div>
                ))}
              </Space>
            )}
          </section>

          <section style={{display: 'flex', flexDirection: 'column', gap: 10}}>
            <Typography.Text strong>
              {t('app.analytics.nav.placementsSection', '已发布驾驶舱归属目录')}
            </Typography.Text>
            {placements.length === 0 ? (
              <Empty
                image={Empty.PRESENTED_IMAGE_SIMPLE}
                description={t(
                  'app.analytics.nav.noPublishedDashboards',
                  '暂无已发布驾驶舱；发布驾驶舱后将自动注册为托管资源并出现在此处',
                )}
              />
            ) : (
              <Space direction="vertical" size={8} style={{width: '100%'}}>
                {placements.map(item => (
                  <div
                    key={item.dashboardId}
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'space-between',
                      gap: 10,
                      padding: '8px 12px',
                      border: '1px solid var(--ant-color-border-secondary)',
                      borderRadius: 8,
                      flexWrap: 'wrap',
                    }}
                  >
                    <div style={{minWidth: 180, flex: 1}}>
                      <Typography.Text strong>{item.name}</Typography.Text>
                      <div>
                        <Typography.Text type="secondary" style={{fontSize: 12}}>
                          {item.resourceCode || item.code}
                        </Typography.Text>
                      </div>
                    </div>
                    <Space size={8}>
                      <Select
                        size="small"
                        style={{minWidth: 180}}
                        value={item.directoryId ?? '__ROOT__'}
                        options={dirSelectOptions}
                        onChange={val =>
                          setPlacements(prev =>
                            prev.map(p =>
                              p.dashboardId === item.dashboardId
                                ? {...p, directoryId: val === '__ROOT__' ? null : val}
                                : p,
                            ),
                          )
                        }
                      />
                      <InputNumber
                        size="small"
                        style={{width: 96}}
                        min={0}
                        max={9999}
                        value={item.sortOrder}
                        onChange={val =>
                          setPlacements(prev =>
                            prev.map(p =>
                              p.dashboardId === item.dashboardId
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
          </section>
        </Space>
      </Spin>
    </Drawer>
  );
}
