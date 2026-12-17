import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useData} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {Alert, Spin} from 'antd';
import {useEffect} from 'react';
import {contactsApi} from '@/api/contacts';
import ExternalContactsPage from '../ExternalContacts';
import OrganizationDirectoryPage from '../OrganizationDirectory';

function ContactsCompatibilityView() {
  const {t, ensure, locale} = useI18n();

  useEffect(() => {
    void ensure(['contacts', 'table', 'common']);
  }, [ensure, locale]);

  const capQuery = useData(
    ['contacts', 'capabilities'],
    ({signal}) => contactsApi.capabilities(signal),
    {retry: false},
  );

  if (capQuery.isLoading) {
    return (
      <div style={{display: 'flex', justifyContent: 'center', alignItems: 'center', height: '100%'}}>
        <Spin />
      </div>
    );
  }

  if (capQuery.isError) {
    return (
      <Alert
        type="error"
        showIcon
        title={resolveApiErrorMessage(
          capQuery.error,
          t('contacts.error.invalidRequest', '通讯录请求参数无效'),
        )}
      />
    );
  }

  const capabilities = capQuery.data;
  if (!capabilities || !capabilities.externalContactsEnabled) {
    return (
      <Alert
        type="info"
        showIcon
        title={t(
          'contacts.error.scopeUnsupported',
          '当前平台管理视图不支持通讯录，请切换到企业或个人工作空间',
        )}
      />
    );
  }

  return capabilities.organizationDirectoryEnabled ? (
    <OrganizationDirectoryPage />
  ) : (
    <ExternalContactsPage />
  );
}

export default function ContactsPage() {
  return <ContactsCompatibilityView key={JSON.stringify(useQueryScope())} />;
}
