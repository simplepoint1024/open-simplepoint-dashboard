import {contextPath} from '../services';

export default {
  'platform.accounts': {
    baseUrl: `${contextPath}/platform/accounts`,
    i18nNamespaces: ['platform-accounts', 'table', 'common'],
    name: 'platform.accounts',
  },
  'platform.account-audit': {
    baseUrl: `${contextPath}/platform/accounts/audit`,
    i18nNamespaces: ['platform-accounts', 'table', 'common'],
    name: 'platform.account-audit',
  },
  'system.accounts': {
    baseUrl: `${contextPath}/system/accounts`,
    i18nNamespaces: ['system-accounts', 'platform-accounts', 'table', 'common'],
    name: 'system.accounts',
  },
  'system.account-audit': {
    baseUrl: `${contextPath}/system/accounts/audit`,
    i18nNamespaces: ['system-accounts', 'platform-accounts', 'table', 'common'],
    name: 'system.account-audit',
  },
  'oidc-clients': {
    baseUrl: `${contextPath}/oidc/clients`,
    i18nNamespaces: ['clients'],
    name: 'oidc-clients',
  },
  'external-identity-providers': {
    baseUrl: `${contextPath}/oidc/external-providers`,
    i18nNamespaces: ['external-identity-providers', 'table', 'common'],
    name: 'external-identity-providers',
  },
  'rbac-resources':{
    baseUrl: `${contextPath}/resources`,
    i18nNamespaces: ['resources'],
    name: 'resources',
  },
  'rbac-roles':{
    baseUrl: `${contextPath}/roles`,
    i18nNamespaces: ['roles','resources'],
    name: 'roles'
  },
  'rbac-users':{
    baseUrl: `${contextPath}/users`,
    i18nNamespaces: ['users','roles', 'platform-accounts'],
    name: 'users'
  },
  'rbac-role-resource-configuration': {
    baseUrl: `${contextPath}/role-resource-configuration`,
    i18nNamespaces: ['roles', 'resources', 'table', 'common'],
    name: 'role-resource-configuration'
  },
  'i18n-countries': {
    baseUrl: `${contextPath}/i18n/countries`,
    i18nNamespaces: ['countries'],
    name: 'countries'
  },
  'i18n-languages': {
    baseUrl: `${contextPath}/i18n/languages`,
    i18nNamespaces: ['languages'],
    name: 'languages'
  },
  'i18n-namespaces': {
    baseUrl: `${contextPath}/i18n/namespaces`,
    i18nNamespaces: ['namespaces'],
    name: 'namespaces'
  },
  'i18n-regions': {
    baseUrl: `${contextPath}/i18n/regions`,
    i18nNamespaces: ['regions'],
    name: 'regions'
  },
  'i18n-messages': {
    baseUrl: `${contextPath}/i18n/messages`,
    i18nNamespaces: ['messages'],
    name: 'messages'
  },
  'i18n-timezones': {
    baseUrl: `${contextPath}/i18n/timezones`,
    i18nNamespaces: ['timezones'],
    name: 'timezones'
  },
  'ops-microapps': {
    baseUrl: `${contextPath}/ops/microapps`,
    i18nNamespaces: ['microapps'],
    name: 'microapps'
  },
  'platform.packages': {
    baseUrl: `${contextPath}/platform/packages`,
    i18nNamespaces: ['packages', 'applications'],
    name: 'packages'
  },
  'platform.tenants': {
    baseUrl: `${contextPath}/platform/tenants`,
    i18nNamespaces: ['tenants', 'packages', 'users'],
    name: 'tenants'
  },
  'platform.dictionaries': {
    baseUrl: `${contextPath}/platform/dictionaries`,
    i18nNamespaces: ['dictionaries'],
    name: 'dictionaries'
  },
  'platform.organizations': {
    baseUrl: `${contextPath}/platform/organizations`,
    i18nNamespaces: ['organizations'],
    name: 'organizations'
  },
  'platform.object-storage': {
    baseUrl: `${contextPath}/platform/object-storage`,
    i18nNamespaces: ['storage'],
    name: 'object-storage'
  },
  'object-storage': {
    baseUrl: `${contextPath}/object-storage`,
    i18nNamespaces: ['storage'],
    name: 'global-object-storage'
  },
  'platform.dictionary-items': {
    baseUrl: `${contextPath}/platform/dictionary-items`,
    i18nNamespaces: ['dictionaries'],
    name: 'dictionary-items'
  },
  'platform.applications': {
    baseUrl: `${contextPath}/platform/applications`,
    i18nNamespaces: ['applications', 'resources'],
    name: 'applications'
  },
  'rbac-data-scopes': {
    baseUrl: `${contextPath}/data-scopes`,
    i18nNamespaces: ['data-scopes'],
    name: 'data-scopes',
  },
  'rbac-field-scopes': {
    baseUrl: `${contextPath}/field-scopes`,
    i18nNamespaces: ['field-scopes'],
    name: 'field-scopes',
  },
  'system.notifications': {
    baseUrl: `${contextPath}/system/notifications`,
    i18nNamespaces: ['notifications', 'table', 'common'],
    name: 'notifications',
  },
  'system.work-calendars': {
    baseUrl: `${contextPath}/system/work-calendars`,
    i18nNamespaces: ['work-calendars', 'table', 'common'],
    name: 'work-calendars',
  },
  'system.work-calendar-days': {
    baseUrl: `${contextPath}/system/work-calendar-days`,
    i18nNamespaces: ['work-calendars', 'table', 'common'],
    name: 'work-calendar-days',
  },
  'system.mail-accounts': {
    baseUrl: `${contextPath}/system/mail/accounts`,
    i18nNamespaces: ['mail', 'table', 'common'],
    name: 'mail-accounts',
  },
  'mail.messages': {
    baseUrl: `${contextPath}/mail/messages`,
    i18nNamespaces: ['mail', 'table', 'common'],
    name: 'mail-messages',
  },
  'mail.templates': {
    baseUrl: `${contextPath}/mail/templates`,
    i18nNamespaces: ['mail', 'table', 'common'],
    name: 'mail-templates',
  },
  'system.settings': {
    baseUrl: `${contextPath}/system/settings`,
    i18nNamespaces: ['settings', 'table', 'common'],
    name: 'system-settings',
  },
  'system.mobile-releases': {
    baseUrl: `${contextPath}/system/mobile-releases`,
    i18nNamespaces: ['mobile-releases', 'table', 'common'],
    name: 'mobile-releases',
  },
}
