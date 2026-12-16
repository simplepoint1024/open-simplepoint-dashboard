import {Avatar, Input, Segmented, Space, Switch, Tag} from 'antd';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import type {TableButtonProps} from '@simplepoint/components/Table';
import {formatPhoneDisplay} from '@simplepoint/shared/format/regional';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {useEffect, useMemo, useState} from 'react';
import {
  contactsApi,
  type ContactsCapabilities,
  type ExternalContact,
  type ExternalContactScope,
  type FavoriteTargetType,
} from '@/api/contacts';
import {
  formatAvatarInitial,
  formatCompanyDepartment,
  normalizeSearchKeyword,
} from './model';

type Props = {
  active: boolean;
  capabilities: ContactsCapabilities;
  reloadNonce: number;
  busy: boolean;
  onRefresh: () => void;
  onCopy: (value: string) => Promise<void>;
  onToggleFavorite: (
    targetType: FavoriteTargetType,
    targetId: string,
    currentlyFavorite: boolean,
  ) => Promise<void>;
  onEditExternal: (record: ExternalContact) => void;
  onDeleteExternal: (record: ExternalContact) => void;
  onExport: (format: 'csv' | 'vcard', options: {keyword?: string}) => Promise<void>;
};

export default function ExternalContactsTab({
  active,
  capabilities,
  reloadNonce,
  busy,
  onRefresh,
  onCopy,
  onToggleFavorite,
  onEditExternal,
  onDeleteExternal,
  onExport,
}: Props) {
  const {t, locale} = useI18n();

  const [keyword, setKeyword] = useState('');
  const [scopeFilter, setScopeFilter] = useState<'ALL' | ExternalContactScope>('ALL');
  const [groupFilter, setGroupFilter] = useState<string | undefined>(undefined);
  const [groups, setGroups] = useState<string[]>([]);
  const [favoritesOnly, setFavoritesOnly] = useState(false);
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(DEFAULT_TABLE_PAGE_SIZE);
  const [rows, setRows] = useState<ExternalContact[]>([]);
  const [total, setTotal] = useState(0);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (!capabilities.externalContactsEnabled || !active) return;
    const controller = new AbortController();
    setLoading(true);
    Promise.all([
      contactsApi.externalContacts(
        {
          keyword: normalizeSearchKeyword(keyword),
          groupName: groupFilter,
          scope: scopeFilter === 'ALL' ? undefined : scopeFilter,
          favoritesOnly,
          page,
          size,
        },
        controller.signal,
      ),
      contactsApi.externalGroups(controller.signal),
    ])
      .then(([pageData, groupList]) => {
        if (controller.signal.aborted) return;
        setRows(pageData.content);
        setTotal(pageData.totalElements);
        setGroups(groupList);
      })
      .catch(() => {
        if (!controller.signal.aborted) {
          setRows([]);
          setTotal(0);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [
    capabilities.externalContactsEnabled,
    active,
    keyword,
    groupFilter,
    scopeFilter,
    favoritesOnly,
    page,
    size,
    reloadNonce,
  ]);

  const columns = useMemo<ColumnsType<ExternalContact>>(
    () => [
      {
        key: 'name',
        title: t('contacts.field.name', '姓名'),
        width: 180,
        render: (_, record) => (
          <div className="sp-contacts-person-cell">
            <Avatar size={34}>{formatAvatarInitial(record.name)}</Avatar>
            <div className="sp-contacts-person-meta">
              <span className="sp-contacts-person-name">
                <span>{record.name}</span>
                {record.favorite && (
                  <StatusTag label={t('contacts.status.favorite', '常用')} tone="success" />
                )}
              </span>
              {record.jobTitle && (
                <span className="sp-contacts-person-sub">{record.jobTitle}</span>
              )}
            </div>
          </div>
        ),
      },
      {
        key: 'company',
        dataIndex: 'company',
        title: t('contacts.field.company', '公司 / 单位'),
        width: 180,
        render: (_, record) => formatCompanyDepartment(record.company, record.department),
      },
      {
        key: 'phone',
        dataIndex: 'phone',
        title: t('contacts.field.phone', '手机号'),
        width: 150,
        render: (value?: string | null) => (value ? formatPhoneDisplay(value, locale) : '-'),
      },
      {
        key: 'email',
        dataIndex: 'email',
        title: t('contacts.field.email', '邮箱'),
        width: 200,
        render: (value?: string | null) => value || '-',
      },
      {
        key: 'groupName',
        dataIndex: 'groupName',
        title: t('contacts.field.groupName', '分组标签'),
        width: 120,
        render: (value?: string | null) => (value ? <Tag>{value}</Tag> : '-'),
      },
      ...(capabilities.sharedExternalContactsEnabled
        ? [
            {
              key: 'scopeType',
              dataIndex: 'scopeType',
              title: t('contacts.field.scopeType', '可见范围'),
              width: 120,
              render: (value: ExternalContactScope) => (
                <StatusTag
                  label={
                    value === 'SHARED'
                      ? t('contacts.scope.shared', '企业共享')
                      : t('contacts.scope.personal', '个人私有')
                  }
                  tone={value === 'SHARED' ? 'processing' : 'neutral'}
                />
              ),
            } as ColumnsType<ExternalContact>[number],
          ]
        : []),
      {
        key: 'remark',
        dataIndex: 'remark',
        title: t('contacts.field.remark', '备注'),
        width: 180,
        ellipsis: true,
        render: (value?: string | null) => value || '-',
      },
      {
        key: 'actions',
        title: t('contacts.field.actions', '操作'),
        fixed: 'right',
        width: 260,
        render: (_, record) => {
          const phone = record.phone;
          const rowButtons: TableButtonProps[] = [
            {
              key: 'favorite',
              sort: 0,
              text: record.favorite
                ? t('contacts.action.unfavorite', '取消常用')
                : t('contacts.action.favorite', '设为常用'),
              icon: record.favorite ? 'StarFilled' : 'StarOutlined',
              disabled: busy,
              onClick: () => void onToggleFavorite('EXTERNAL', record.id, record.favorite),
            },
            ...(phone
              ? [
                  {
                    key: 'copy',
                    sort: 1,
                    text: t('contacts.action.copyPhone', '复制手机号'),
                    icon: 'CopyOutlined',
                    disabled: busy,
                    onClick: () => void onCopy(phone),
                  } satisfies TableButtonProps,
                ]
              : []),
            ...(record.editable
              ? [
                  {
                    key: 'edit',
                    sort: 2,
                    text: t('contacts.action.editExternal', '编辑联系人'),
                    icon: 'EditOutlined',
                    disabled: busy,
                    onClick: () => onEditExternal(record),
                  } satisfies TableButtonProps,
                  {
                    key: 'delete',
                    sort: 3,
                    text: t('contacts.action.deleteExternal', '删除'),
                    icon: 'DeleteOutlined',
                    danger: true,
                    disabled: busy,
                    onClick: () => onDeleteExternal(record),
                  } satisfies TableButtonProps,
                ]
              : []),
          ];
          return (
            <TableActions
              appearance="row"
              buttons={rowButtons}
              selectedKeys={[record.id]}
              selectedRows={[record]}
            />
          );
        },
      },
    ],
    [
      busy,
      capabilities.sharedExternalContactsEnabled,
      locale,
      onCopy,
      onDeleteExternal,
      onEditExternal,
      onToggleFavorite,
      t,
    ],
  );

  return (
    <section className="sp-contacts-main-pane">
      <div className="sp-contacts-filter-bar">
        <div className="sp-contacts-filter-group">
          <Input.Search
            allowClear
            style={{width: 320}}
            value={keyword}
            placeholder={t(
              'contacts.search.externalPlaceholder',
              '搜索姓名、公司、分组、电话、邮箱或备注',
            )}
            onChange={e => {
              setKeyword(e.target.value);
              setPage(0);
            }}
            onSearch={val => {
              setKeyword(val);
              setPage(0);
            }}
          />
          {capabilities.sharedExternalContactsEnabled && (
            <Segmented
              value={scopeFilter}
              options={[
                {value: 'ALL', label: t('contacts.filter.allScopes', '全部范围')},
                {value: 'PERSONAL', label: t('contacts.scope.personal', '个人私有')},
                {value: 'SHARED', label: t('contacts.scope.shared', '企业共享')},
              ]}
              onChange={val => {
                setScopeFilter(val as 'ALL' | ExternalContactScope);
                setPage(0);
              }}
            />
          )}
          <Space size={6}>
            <Switch
              size="small"
              checked={favoritesOnly}
              onChange={checked => {
                setFavoritesOnly(checked);
                setPage(0);
              }}
            />
            <span>{t('contacts.filter.favoritesOnly', '仅看常用')}</span>
          </Space>
        </div>
        {capabilities.allowExportToDeviceContacts && (
          <TableActions
            appearance="toolbar"
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'export-csv',
                sort: 0,
                icon: 'DownloadOutlined',
                text: t('contacts.action.exportCsv', '导出 CSV'),
                disabled: busy,
              },
              {
                key: 'export-vcard',
                sort: 1,
                icon: 'IdcardOutlined',
                text: t('contacts.action.exportVcard', '导出 vCard'),
                disabled: busy,
              },
            ]}
            onButtonEvents={{
              'export-csv': () => void onExport('csv', {keyword}),
              'export-vcard': () => void onExport('vcard', {keyword}),
            }}
          />
        )}
      </div>

      {groups.length > 0 && (
        <div className="sp-contacts-group-chips">
          <Tag.CheckableTag
            className="sp-contacts-group-chip"
            checked={!groupFilter}
            onChange={() => {
              setGroupFilter(undefined);
              setPage(0);
            }}
          >
            {t('contacts.filter.allGroups', '全部分组')}
          </Tag.CheckableTag>
          {groups.map(group => (
            <Tag.CheckableTag
              key={group}
              className="sp-contacts-group-chip"
              checked={groupFilter === group}
              onChange={checked => {
                setGroupFilter(checked ? group : undefined);
                setPage(0);
              }}
            >
              {group}
            </Tag.CheckableTag>
          ))}
        </div>
      )}

      <div className="sp-contacts-table-host">
        <DataTable<ExternalContact>
          rowKey="id"
          fitContainer
          selectable={false}
          defaultOrder="provided"
          loading={loading}
          columns={columns}
          dataSource={rows}
          refresh={onRefresh}
          scroll={{x: 1180}}
          pagination={{
            current: page + 1,
            pageSize: size,
            total,
            onChange: (nextPage, nextSize) => {
              setPage(nextPage - 1);
              setSize(nextSize);
            },
          }}
        />
      </div>
    </section>
  );
}
