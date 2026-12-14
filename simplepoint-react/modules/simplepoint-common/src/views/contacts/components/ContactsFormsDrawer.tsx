import {Alert, Spin} from 'antd';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import SForm from '@simplepoint/components/SForm';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useMemo} from 'react';
import {
  buildExternalContactSchema,
  buildMemberProfileSchema,
  buildMyProfileSchema,
  contactFormUiSchema,
} from './forms';
import type {
  ContactMemberDetail,
  ContactMyProfile,
  ContactProfileUpdateCommand,
  ExternalContact,
  ExternalContactInput,
} from '@/api/contacts';

export type ContactsDrawerMode =
  | {kind: 'myProfile'; initial: ContactMyProfile | null; loading: boolean}
  | {kind: 'memberProfile'; member: ContactMemberDetail}
  | {kind: 'external'; editing: ExternalContact | null; sharedSupported: boolean}
  | null;

type Props = {
  mode: ContactsDrawerMode;
  submitting: boolean;
  onClose: () => void;
  onSubmitMyProfile: (data: ContactProfileUpdateCommand) => Promise<void>;
  onSubmitMemberProfile: (userId: string, data: ContactProfileUpdateCommand) => Promise<void>;
  onSubmitExternal: (editingId: string | null, data: ExternalContactInput) => Promise<void>;
};

export default function ContactsFormsDrawer({
  mode,
  submitting,
  onClose,
  onSubmitMyProfile,
  onSubmitMemberProfile,
  onSubmitExternal,
}: Props) {
  const {t} = useI18n();

  const title = useMemo(() => {
    if (!mode) return '';
    if (mode.kind === 'myProfile') return t('contacts.action.myProfile', '我的名片与隐私');
    if (mode.kind === 'memberProfile') {
      return `${t('contacts.action.editProfile', '编辑企业名片')} · ${mode.member.name}`;
    }
    return mode.editing
      ? t('contacts.action.editExternal', '编辑联系人')
      : t('contacts.action.newExternal', '新建联系人');
  }, [mode, t]);

  const schema = useMemo(() => {
    if (!mode) return null;
    if (mode.kind === 'myProfile') return buildMyProfileSchema(t);
    if (mode.kind === 'memberProfile') return buildMemberProfileSchema(t);
    return buildExternalContactSchema(t, mode.sharedSupported);
  }, [mode, t]);

  const formData = useMemo(() => {
    if (!mode) return undefined;
    if (mode.kind === 'myProfile') {
      const p = mode.initial;
      if (!p) return {phoneVisibility: 'VISIBLE', emailVisibility: 'VISIBLE'};
      return {
        jobTitle: p.jobTitle ?? undefined,
        employeeNo: p.employeeNo ?? undefined,
        workPhone: p.workPhone ?? undefined,
        workEmail: p.workEmail ?? undefined,
        workLocation: p.workLocation ?? undefined,
        phoneVisibility: p.phoneVisibility ?? 'VISIBLE',
        emailVisibility: p.emailVisibility ?? 'VISIBLE',
      };
    }
    if (mode.kind === 'memberProfile') {
      return {
        jobTitle: mode.member.jobTitle ?? undefined,
        employeeNo: mode.member.employeeNo ?? undefined,
        workPhone: mode.member.phoneVisible ? mode.member.phone ?? undefined : undefined,
        workEmail: mode.member.emailVisible ? mode.member.email ?? undefined : undefined,
        workLocation: mode.member.workLocation ?? undefined,
        phoneVisibility: mode.member.phoneVisibility ?? 'VISIBLE',
        emailVisibility: mode.member.emailVisibility ?? 'VISIBLE',
      };
    }
    if (!mode.editing) {
      return mode.sharedSupported ? {scopeType: 'PERSONAL'} : {};
    }
    return {
      name: mode.editing.name,
      scopeType: mode.editing.scopeType,
      company: mode.editing.company ?? undefined,
      department: mode.editing.department ?? undefined,
      jobTitle: mode.editing.jobTitle ?? undefined,
      phone: mode.editing.phone ?? undefined,
      email: mode.editing.email ?? undefined,
      groupName: mode.editing.groupName ?? undefined,
      address: mode.editing.address ?? undefined,
      remark: mode.editing.remark ?? undefined,
    };
  }, [mode]);

  const uiSchema = useMemo(
    () => ({
      ...contactFormUiSchema,
      'ui:submitButtonOptions': {
        submitText: t('contacts.action.save', '保存'),
      },
    }),
    [t],
  );

  const drawerKey = mode
    ? mode.kind === 'external'
      ? `external:${mode.editing?.id ?? 'new'}`
      : mode.kind === 'memberProfile'
        ? `member:${mode.member.userId}`
        : `myProfile:${mode.initial?.userId ?? 'loading'}`
    : 'closed';

  return (
    <ResourceDrawer
      open={Boolean(mode)}
      title={title}
      placement="right"
      defaultWidth={520}
      minWidth={380}
      locked={submitting}
      onClose={onClose}
    >
      {mode?.kind === 'myProfile' && mode.loading ? (
        <div style={{display: 'flex', justifyContent: 'center', padding: 48}}>
          <Spin />
        </div>
      ) : mode && schema ? (
        <div style={{display: 'flex', flexDirection: 'column', gap: 12}}>
          {mode.kind === 'myProfile' && (
            <Alert
              type="info"
              showIcon
              title={t(
                'contacts.message.privacyHint',
                '个人可随时设置手机号与邮箱的可见范围；设为隐藏或脱敏后，其他成员无法通过搜索反查该字段。',
              )}
            />
          )}
          <SForm
            key={drawerKey}
            schema={schema}
            uiSchema={uiSchema}
            formData={formData}
            submitLoading={submitting}
            submitDisabled={submitting}
            onSubmit={async ({formData: submitted}) => {
              const payload = (submitted ?? {}) as Record<string, any>;
              if (mode.kind === 'myProfile') {
                await onSubmitMyProfile({
                  jobTitle: payload.jobTitle ?? null,
                  employeeNo: payload.employeeNo ?? null,
                  workPhone: payload.workPhone ?? null,
                  workEmail: payload.workEmail ?? null,
                  workLocation: payload.workLocation ?? null,
                  phoneVisibility: payload.phoneVisibility ?? 'VISIBLE',
                  emailVisibility: payload.emailVisibility ?? 'VISIBLE',
                });
              } else if (mode.kind === 'memberProfile') {
                await onSubmitMemberProfile(mode.member.userId, {
                  jobTitle: payload.jobTitle ?? null,
                  employeeNo: payload.employeeNo ?? null,
                  workPhone: payload.workPhone ?? null,
                  workEmail: payload.workEmail ?? null,
                  workLocation: payload.workLocation ?? null,
                  phoneVisibility: payload.phoneVisibility,
                  emailVisibility: payload.emailVisibility,
                });
              } else {
                await onSubmitExternal(mode.editing?.id ?? null, {
                  scopeType: payload.scopeType ?? 'PERSONAL',
                  name: String(payload.name ?? '').trim(),
                  company: payload.company ?? null,
                  department: payload.department ?? null,
                  jobTitle: payload.jobTitle ?? null,
                  phone: payload.phone ?? null,
                  email: payload.email ?? null,
                  groupName: payload.groupName ?? null,
                  address: payload.address ?? null,
                  remark: payload.remark ?? null,
                });
              }
            }}
          />
        </div>
      ) : null}
    </ResourceDrawer>
  );
}
