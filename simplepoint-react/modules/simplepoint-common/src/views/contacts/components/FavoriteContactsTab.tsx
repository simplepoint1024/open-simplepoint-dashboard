import {Avatar} from 'antd';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import type {TableButtonProps} from '@simplepoint/components/Table';
import {formatPhoneDisplay} from '@simplepoint/shared/format/regional';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {useEffect, useMemo, useState} from 'react';
import {contactsApi, type ContactFavoriteItem, type FavoriteTargetType} from '@/api/contacts';
import {buildFavoriteRowKey, formatAvatarInitial} from './model';

type Props = {
  active: boolean;
  enabled: boolean;
  reloadNonce: number;
  busy: boolean;
  onRefresh: () => void;
  onOpenMemberDetail: (userId: string) => void;
  onCopy: (value: string) => Promise<void>;
  onRemoveFavorite: (targetType: FavoriteTargetType, targetId: string) => Promise<void>;
};

export default function FavoriteContactsTab({
  active,
  enabled,
  reloadNonce,
  busy,
  onRefresh,
  onOpenMemberDetail,
  onCopy,
  onRemoveFavorite,
}: Props) {
  const {t, locale} = useI18n();

  const [page, setPage] = useState(0);
  const [size, setSize] = useState(DEFAULT_TABLE_PAGE_SIZE);
  const [rows, setRows] = useState<ContactFavoriteItem[]>([]);
  const [total, setTotal] = useState(0);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (!enabled || !active) return;
    const controller = new AbortController();
    setLoading(true);
    contactsApi
      .favorites({page, size}, controller.signal)
      .then(pageData => {
        if (controller.signal.aborted) return;
        setRows(pageData.content);
        setTotal(pageData.totalElements);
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
  }, [enabled, active, page, size, reloadNonce]);

  const columns = useMemo<ColumnsType<ContactFavoriteItem>>(
    () => [
      {
        key: 'name',
        title: t('contacts.field.name', '姓名'),
        width: 220,
        render: (_, record) => (
          <div className="sp-contacts-person-cell">
            <Avatar size={34} src={record.avatarUrl || undefined}>
              {formatAvatarInitial(record.name)}
            </Avatar>
            <div className="sp-contacts-person-meta">
              <span className="sp-contacts-person-name">
                <span>{record.name}</span>
                <StatusTag
                  label={
                    record.targetType === 'MEMBER'
                      ? t('contacts.tabs.organization', '企业通讯录')
                      : t('contacts.tabs.external', '外部联系人')
                  }
                  tone={record.targetType === 'MEMBER' ? 'processing' : 'neutral'}
                />
              </span>
              {record.subtitle && (
                <span className="sp-contacts-person-sub">{record.subtitle}</span>
              )}
            </div>
          </div>
        ),
      },
      {
        key: 'phone',
        dataIndex: 'phone',
        title: t('contacts.field.phone', '手机号'),
        width: 170,
        render: (_, record) => (record.phone ? formatPhoneDisplay(record.phone, locale) : '-'),
      },
      {
        key: 'email',
        dataIndex: 'email',
        title: t('contacts.field.email', '邮箱'),
        width: 220,
        render: (_, record) => record.email || '-',
      },
      {
        key: 'actions',
        title: t('contacts.field.actions', '操作'),
        fixed: 'right',
        width: 220,
        render: (_, record) => {
          const phone = record.phone;
          const rowButtons: TableButtonProps[] = [
            ...(record.targetType === 'MEMBER'
              ? [
                  {
                    key: 'detail',
                    sort: 0,
                    text: t('contacts.action.detail', '查看名片'),
                    icon: 'EyeOutlined',
                    disabled: busy,
                    onClick: () => onOpenMemberDetail(record.targetId),
                  } satisfies TableButtonProps,
                ]
              : []),
            ...(record.phoneVisible && phone
              ? [
                  {
                    key: 'copyPhone',
                    sort: 1,
                    text: t('contacts.action.copyPhone', '复制手机号'),
                    icon: 'CopyOutlined',
                    disabled: busy,
                    onClick: () => void onCopy(phone),
                  } satisfies TableButtonProps,
                ]
              : []),
            {
              key: 'unfavorite',
              sort: 2,
              text: t('contacts.action.unfavorite', '取消常用'),
              icon: 'StarFilled',
              disabled: busy,
              onClick: () => void onRemoveFavorite(record.targetType, record.targetId),
            },
          ];
          return (
            <TableActions
              appearance="row"
              buttons={rowButtons}
              selectedKeys={[buildFavoriteRowKey(record)]}
              selectedRows={[record]}
            />
          );
        },
      },
    ],
    [busy, locale, onCopy, onOpenMemberDetail, onRemoveFavorite, t],
  );

  return (
    <section className="sp-contacts-main-pane">
      <div className="sp-contacts-table-host">
        <DataTable<ContactFavoriteItem>
          rowKey={buildFavoriteRowKey}
          fitContainer
          selectable={false}
          defaultOrder="provided"
          loading={loading}
          columns={columns}
          dataSource={rows}
          refresh={onRefresh}
          scroll={{x: 920}}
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
