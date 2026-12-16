import {Avatar, Breadcrumb, Descriptions, Empty, Space, Spin, Typography} from 'antd';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import type {TableButtonProps} from '@simplepoint/components/Table';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {formatPhoneDisplay} from '@simplepoint/shared/format/regional';
import type {ContactMemberDetail, FieldVisibility} from '@/api/contacts';
import {
  formatAvatarInitial,
  formatOrgBreadcrumbPath,
  resolvePrivacyFieldDisplay,
  visibilityTone,
} from './model';

type Props = {
  open: boolean;
  loading: boolean;
  member: ContactMemberDetail | null;
  busy: boolean;
  onClose: () => void;
  onToggleFavorite: (member: ContactMemberDetail) => void;
  onCopy: (value: string) => void;
  onEditProfile: (member: ContactMemberDetail) => void;
};

export default function MemberCardDrawer({
  open,
  loading,
  member,
  busy,
  onClose,
  onToggleFavorite,
  onCopy,
  onEditProfile,
}: Props) {
  const {t, locale} = useI18n();

  const visibilityLabel = (v: FieldVisibility) => {
    if (v === 'MASKED') return t('contacts.status.masked', '已脱敏');
    if (v === 'HIDDEN') return t('contacts.status.hidden', '已隐藏');
    return '';
  };

  const quickActions: TableButtonProps[] = member
    ? [
        {
          key: 'favorite',
          sort: 0,
          text: member.favorite
            ? t('contacts.action.unfavorite', '取消常用')
            : t('contacts.action.favorite', '设为常用'),
          icon: member.favorite ? 'StarFilled' : 'StarOutlined',
          type: member.favorite ? 'default' : 'primary',
          disabled: busy,
          onClick: () => onToggleFavorite(member),
        },
        ...(member.phoneVisible && member.phone
          ? [
              {
                key: 'copyPhone',
                sort: 1,
                text: t('contacts.action.copyPhone', '复制手机号'),
                icon: 'CopyOutlined',
                disabled: busy,
                onClick: () => onCopy(member.phone!),
              } satisfies TableButtonProps,
            ]
          : []),
        ...(member.emailVisible && member.email
          ? [
              {
                key: 'copyEmail',
                sort: 2,
                text: t('contacts.action.copyEmail', '复制邮箱'),
                icon: 'CopyOutlined',
                disabled: busy,
                onClick: () => onCopy(member.email!),
              } satisfies TableButtonProps,
            ]
          : []),
        ...(member.canEditProfile
          ? [
              {
                key: 'editProfile',
                sort: 3,
                text: member.self
                  ? t('contacts.action.myProfile', '我的名片与隐私')
                  : t('contacts.action.editProfile', '编辑企业名片'),
                icon: 'EditOutlined',
                disabled: busy,
                onClick: () => onEditProfile(member),
              } satisfies TableButtonProps,
            ]
          : []),
      ]
    : [];

  return (
    <ResourceDrawer
      open={open}
      title={t('contacts.action.detail', '查看名片')}
      placement="right"
      defaultWidth={520}
      minWidth={380}
      locked={busy}
      onClose={onClose}
    >
      {loading ? (
        <div style={{display: 'flex', justifyContent: 'center', padding: 48}}>
          <Spin />
        </div>
      ) : !member ? (
        <Empty description={t('contacts.empty.members', '当前筛选条件下暂无成员')} />
      ) : (
        <div>
          <div className="sp-contacts-card-hero">
            <Avatar size={56} src={member.avatarUrl || undefined}>
              {formatAvatarInitial(member.name)}
            </Avatar>
            <div className="sp-contacts-card-hero-info">
              <Space size={8} wrap>
                <Typography.Title level={5} style={{margin: 0}}>
                  {member.name}
                </Typography.Title>
                {member.self && (
                  <StatusTag label={t('contacts.status.self', '本人')} tone="processing" />
                )}
                {member.departmentLeader && (
                  <StatusTag label={t('contacts.org.leader', '部门负责人')} tone="warning" />
                )}
                {member.favorite && (
                  <StatusTag label={t('contacts.status.favorite', '常用')} tone="success" />
                )}
              </Space>
              {member.jobTitle && (
                <Typography.Text type="secondary">{member.jobTitle}</Typography.Text>
              )}
              {member.orgPath.length > 0 && (
                <Breadcrumb
                  items={member.orgPath.map(item => ({title: item.name}))}
                />
              )}
            </div>
          </div>

          <div className="sp-contacts-card-actions">
            <TableActions
              appearance="toolbar"
              buttons={quickActions}
              selectedKeys={[member.userId]}
              selectedRows={[member]}
            />
          </div>

          <Descriptions column={1} bordered size="small">
            <Descriptions.Item label={t('contacts.field.department', '所属部门')}>
              {formatOrgBreadcrumbPath(member.orgPath, member.orgName)}
            </Descriptions.Item>
            {member.departmentLeaderName && (
              <Descriptions.Item label={t('contacts.org.leader', '部门负责人')}>
                {member.departmentLeaderName}
              </Descriptions.Item>
            )}
            <Descriptions.Item label={t('contacts.field.jobTitle', '职位')}>
              {member.jobTitle || '-'}
            </Descriptions.Item>
            <Descriptions.Item label={t('contacts.field.employeeNo', '工号')}>
              {member.employeeNo || '-'}
            </Descriptions.Item>
            <Descriptions.Item label={t('contacts.field.workLocation', '办公地点')}>
              {member.workLocation || '-'}
            </Descriptions.Item>
            <Descriptions.Item label={t('contacts.field.phone', '手机号')}>
              <Space size={8} wrap>
                <span>
                  {
                    resolvePrivacyFieldDisplay({
                      value: member.phone,
                      visibility: member.phoneVisibility,
                      hiddenText: t('contacts.status.hidden', '已隐藏'),
                      formatValue: raw => formatPhoneDisplay(raw, locale),
                    }).text
                  }
                </span>
                {member.phoneVisibility !== 'VISIBLE' && (
                  <StatusTag
                    label={visibilityLabel(member.phoneVisibility)}
                    tone={visibilityTone(member.phoneVisibility)}
                  />
                )}
              </Space>
            </Descriptions.Item>
            <Descriptions.Item label={t('contacts.field.email', '邮箱')}>
              <Space size={8} wrap>
                <span>
                  {
                    resolvePrivacyFieldDisplay({
                      value: member.email,
                      visibility: member.emailVisibility,
                      hiddenText: t('contacts.status.hidden', '已隐藏'),
                    }).text
                  }
                </span>
                {member.emailVisibility !== 'VISIBLE' && (
                  <StatusTag
                    label={visibilityLabel(member.emailVisibility)}
                    tone={visibilityTone(member.emailVisibility)}
                  />
                )}
              </Space>
            </Descriptions.Item>
          </Descriptions>
        </div>
      )}
    </ResourceDrawer>
  );
}
