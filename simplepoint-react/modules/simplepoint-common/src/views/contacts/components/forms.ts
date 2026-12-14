import type {RJSFSchema} from '@rjsf/utils';

type Translate = (key: string, fallback?: string, params?: Record<string, string | number>) => string;

const visibilityOneOf = (t: Translate) => [
  {const: 'VISIBLE', title: t('contacts.visibility.visible', '公开显示（默认）')},
  {const: 'MASKED', title: t('contacts.visibility.masked', '脱敏显示')},
  {const: 'HIDDEN', title: t('contacts.visibility.hidden', '完全隐藏')},
];

export function buildMyProfileSchema(t: Translate): RJSFSchema {
  return {
    type: 'object',
    properties: {
      jobTitle: {
        type: 'string',
        title: t('contacts.field.jobTitle', '职位'),
        maxLength: 120,
      },
      employeeNo: {
        type: 'string',
        title: t('contacts.field.employeeNo', '工号'),
        maxLength: 64,
      },
      workPhone: {
        type: 'string',
        title: t('contacts.field.workPhone', '工作电话'),
        maxLength: 40,
      },
      workEmail: {
        type: 'string',
        title: t('contacts.field.workEmail', '工作邮箱'),
        format: 'email',
        maxLength: 128,
      },
      workLocation: {
        type: 'string',
        title: t('contacts.field.workLocation', '办公地点'),
        maxLength: 160,
      },
      phoneVisibility: {
        type: 'string',
        title: t('contacts.field.phoneVisibility', '手机号可见性'),
        default: 'VISIBLE',
        oneOf: visibilityOneOf(t),
      },
      emailVisibility: {
        type: 'string',
        title: t('contacts.field.emailVisibility', '邮箱可见性'),
        default: 'VISIBLE',
        oneOf: visibilityOneOf(t),
      },
    },
  };
}

export function buildMemberProfileSchema(t: Translate): RJSFSchema {
  return {
    type: 'object',
    properties: {
      jobTitle: {
        type: 'string',
        title: t('contacts.field.jobTitle', '职位'),
        maxLength: 120,
      },
      employeeNo: {
        type: 'string',
        title: t('contacts.field.employeeNo', '工号'),
        maxLength: 64,
      },
      workPhone: {
        type: 'string',
        title: t('contacts.field.workPhone', '工作电话'),
        maxLength: 40,
      },
      workEmail: {
        type: 'string',
        title: t('contacts.field.workEmail', '工作邮箱'),
        format: 'email',
        maxLength: 128,
      },
      workLocation: {
        type: 'string',
        title: t('contacts.field.workLocation', '办公地点'),
        maxLength: 160,
      },
      phoneVisibility: {
        type: 'string',
        title: t('contacts.field.phoneVisibility', '手机号可见性'),
        default: 'VISIBLE',
        oneOf: visibilityOneOf(t),
      },
      emailVisibility: {
        type: 'string',
        title: t('contacts.field.emailVisibility', '邮箱可见性'),
        default: 'VISIBLE',
        oneOf: visibilityOneOf(t),
      },
    },
  };
}

export function buildExternalContactSchema(t: Translate, sharedSupported: boolean): RJSFSchema {
  const properties: RJSFSchema['properties'] = {
    name: {
      type: 'string',
      title: t('contacts.field.name', '姓名'),
      minLength: 1,
      maxLength: 120,
      pattern: '\\S',
    },
  };

  if (sharedSupported) {
    properties.scopeType = {
      type: 'string',
      title: t('contacts.field.scopeType', '可见范围'),
      default: 'PERSONAL',
      oneOf: [
        {const: 'PERSONAL', title: t('contacts.scope.personal', '个人私有')},
        {const: 'SHARED', title: t('contacts.scope.shared', '企业共享')},
      ],
    };
  }

  Object.assign(properties, {
    company: {
      type: 'string',
      title: t('contacts.field.company', '公司 / 单位'),
      maxLength: 160,
    },
    department: {
      type: 'string',
      title: t('contacts.field.department', '所属部门'),
      maxLength: 120,
    },
    jobTitle: {
      type: 'string',
      title: t('contacts.field.jobTitle', '职位'),
      maxLength: 120,
    },
    phone: {
      type: 'string',
      title: t('contacts.field.phone', '手机号'),
      maxLength: 40,
    },
    email: {
      type: 'string',
      title: t('contacts.field.email', '邮箱'),
      format: 'email',
      maxLength: 128,
    },
    groupName: {
      type: 'string',
      title: t('contacts.field.groupName', '分组标签'),
      maxLength: 80,
    },
    address: {
      type: 'string',
      title: t('contacts.field.address', '联系地址'),
      maxLength: 300,
    },
    remark: {
      type: 'string',
      title: t('contacts.field.remark', '备注'),
      maxLength: 500,
    },
  });

  return {
    type: 'object',
    required: ['name'],
    properties,
  };
}

export const contactFormUiSchema = {
  workPhone: {'ui:widget': 'Phone'},
  phone: {'ui:widget': 'Phone'},
  remark: {'ui:widget': 'textarea', 'ui:options': {rows: 3}},
  address: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
};
