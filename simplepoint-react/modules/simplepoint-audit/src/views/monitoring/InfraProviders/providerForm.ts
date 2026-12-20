import type {RJSFSchema, UiSchema} from '@rjsf/utils';
import type {TranslateFn} from '@simplepoint/shared/i18n/translator';
import type {
  ProviderAdapterDescriptor,
  ProviderCategory,
  ProviderConfigRow,
  SaveProviderConfigPayload,
} from '@/api/infra';

export const FALLBACK_ADAPTERS: readonly ProviderAdapterDescriptor[] = [
  {
    category: 'MESSAGE_BROKER',
    providerType: 'RABBITMQ',
    displayName: 'RabbitMQ Management HTTP',
    implemented: true,
    supportsWrite: true,
    description: '已内置一级适配器',
  },
  {
    category: 'MESSAGE_BROKER',
    providerType: 'KAFKA',
    displayName: 'Apache Kafka (REST Proxy / Admin API)',
    implemented: true,
    supportsWrite: true,
    description: '已内置一级适配器',
  },
  {
    category: 'MESSAGE_BROKER',
    providerType: 'ROCKETMQ',
    displayName: 'Apache RocketMQ (Dashboard HTTP API)',
    implemented: true,
    supportsWrite: true,
    description: '已内置一级适配器',
  },
  {
    category: 'MESSAGE_BROKER',
    providerType: 'PULSAR',
    displayName: 'PULSAR (SPI 预留拓展)',
    implemented: false,
    supportsWrite: false,
    description: '实现 MessageBrokerProvider SPI 即可无缝接入',
  },
  {
    category: 'SERVICE_REGISTRY',
    providerType: 'CONSUL',
    displayName: 'HashiCorp Consul',
    implemented: true,
    supportsWrite: false,
    description: '已内置一级适配器',
  },
  {
    category: 'SERVICE_REGISTRY',
    providerType: 'LOCAL_STANDALONE',
    displayName: 'Local Standalone Process',
    implemented: true,
    supportsWrite: false,
    description: '已内置一级适配器',
  },
  {
    category: 'SERVICE_REGISTRY',
    providerType: 'NACOS',
    displayName: 'Alibaba Nacos',
    implemented: true,
    supportsWrite: false,
    description: '已内置一级适配器',
  },
  {
    category: 'SERVICE_REGISTRY',
    providerType: 'EUREKA',
    displayName: 'EUREKA (SPI 预留拓展)',
    implemented: false,
    supportsWrite: false,
    description: '实现 ServiceRegistryProvider SPI 即可无缝接入',
  },
  {
    category: 'SERVICE_REGISTRY',
    providerType: 'KUBERNETES',
    displayName: 'KUBERNETES (SPI 预留拓展)',
    implemented: false,
    supportsWrite: false,
    description: '实现 ServiceRegistryProvider SPI 即可无缝接入',
  },
  {
    category: 'CONFIG_CENTER',
    providerType: 'CONSUL_KV',
    displayName: 'HashiCorp Consul KV',
    implemented: true,
    supportsWrite: true,
    description: '已内置一级适配器',
  },
  {
    category: 'CONFIG_CENTER',
    providerType: 'LOCAL_PROFILE',
    displayName: 'Local Database Profile Config',
    implemented: true,
    supportsWrite: true,
    description: '已内置一级适配器',
  },
  {
    category: 'CONFIG_CENTER',
    providerType: 'NACOS',
    displayName: 'Alibaba Nacos Config',
    implemented: true,
    supportsWrite: true,
    description: '已内置一级适配器',
  },
  {
    category: 'CONFIG_CENTER',
    providerType: 'APOLLO',
    displayName: 'Ctrip Apollo OpenAPI',
    implemented: true,
    supportsWrite: true,
    description: '已内置一级适配器',
  },
  {
    category: 'CONFIG_CENTER',
    providerType: 'SPRING_CLOUD_CONFIG',
    displayName: 'SPRING_CLOUD_CONFIG (SPI 预留拓展)',
    implemented: false,
    supportsWrite: false,
    description: '实现 ConfigCenterProvider SPI 即可无缝接入',
  },
];

const LOCAL_PROVIDER_TYPES = new Set(['LOCAL_STANDALONE', 'LOCAL_PROFILE']);

export function resolveCategoryAdapters(
  adapters: ProviderAdapterDescriptor[],
  category: ProviderCategory,
): ProviderAdapterDescriptor[] {
  const fromServer = adapters.filter((item) => item.category === category);
  if (fromServer.length > 0) return fromServer;
  return FALLBACK_ADAPTERS.filter((item) => item.category === category);
}

export function defaultProviderTypeForCategory(
  category: ProviderCategory,
  adapters: ProviderAdapterDescriptor[],
): string {
  const candidates = resolveCategoryAdapters(adapters, category);
  const firstImplemented = candidates.find((item) => item.implemented);
  return firstImplemented?.providerType ?? candidates[0]?.providerType ?? 'RABBITMQ';
}

export function formatCategoryLabel(t: TranslateFn, category: string): string {
  switch (category) {
    case 'MESSAGE_BROKER':
      return t('infra.provider.category.MESSAGE_BROKER', '消息队列');
    case 'SERVICE_REGISTRY':
      return t('infra.provider.category.SERVICE_REGISTRY', '注册中心');
    case 'CONFIG_CENTER':
      return t('infra.provider.category.CONFIG_CENTER', '配置中心');
    default:
      return category;
  }
}

export function formatAdapterDisplayLabel(
  adapters: ProviderAdapterDescriptor[],
  category: ProviderCategory,
  providerType: string,
): string {
  const match = resolveCategoryAdapters(adapters, category).find((item) => item.providerType === providerType);
  return match ? `${match.displayName} (${match.providerType})` : providerType;
}

function parseOptionsRecord(raw?: string | null): Record<string, unknown> {
  if (!raw || !raw.trim()) return {};
  try {
    const parsed: unknown = JSON.parse(raw);
    if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
      return {...(parsed as Record<string, unknown>)};
    }
    return {};
  } catch {
    // Non-JSON or malformed legacy optionsJson falls back to empty map when hydrating structured inputs.
    return {};
  }
}

function readStringOption(options: Record<string, unknown>, key: string, fallback = ''): string {
  const value = options[key];
  if (value == null) return fallback;
  const text = String(value).trim();
  return text || fallback;
}

function readBooleanOption(options: Record<string, unknown>, key: string, fallback: boolean): boolean {
  const value = options[key];
  if (typeof value === 'boolean') return value;
  if (typeof value === 'string') return value.trim().toLowerCase() !== 'false';
  return fallback;
}

export function buildCreateProviderFormData(adapters: ProviderAdapterDescriptor[]): Record<string, unknown> {
  const category: ProviderCategory = 'MESSAGE_BROKER';
  return {
    category,
    providerType: defaultProviderTypeForCategory(category, adapters),
    enabled: true,
    defaultProvider: false,
  };
}

export function buildEditProviderFormData(row: ProviderConfigRow): Record<string, unknown> {
  const options = parseOptionsRecord(row.optionsJson);
  const base: Record<string, unknown> = {
    code: row.code,
    name: row.name,
    category: row.category,
    providerType: row.providerType,
    endpoint: row.endpoint ?? '',
    username: row.username ?? '',
    secret: '',
    namespaceOrVhost: row.namespaceOrVhost ?? '',
    enabled: row.enabled,
    defaultProvider: row.defaultProvider,
  };

  if (row.category === 'CONFIG_CENTER' && row.providerType === 'APOLLO') {
    base.apolloEnv = readStringOption(options, 'env', 'DEV');
    base.apolloAppId = readStringOption(options, 'appId', row.namespaceOrVhost ?? '');
    base.apolloCluster = readStringOption(options, 'cluster', 'default');
    base.apolloNamespace = readStringOption(options, 'namespace', 'application');
    base.apolloAutoRelease = readBooleanOption(options, 'autoRelease', true);
    delete options.env;
    delete options.appId;
    delete options.cluster;
    delete options.namespace;
    delete options.autoRelease;
  } else if (row.category === 'SERVICE_REGISTRY' && row.providerType === 'NACOS') {
    base.nacosGroupName = readStringOption(options, 'groupName', readStringOption(options, 'group', ''));
    delete options.groupName;
    delete options.group;
  } else if (row.category === 'MESSAGE_BROKER' && row.providerType === 'KAFKA') {
    base.kafkaClusterId = readStringOption(options, 'clusterId', '');
    delete options.clusterId;
  }

  base.optionsJson = Object.keys(options).length > 0 ? JSON.stringify(options, null, 2) : '';
  return base;
}

export function normalizeProviderFormChange(
  previous: Record<string, unknown>,
  next: Record<string, unknown>,
  adapters: ProviderAdapterDescriptor[],
): Record<string, unknown> {
  const prevCategory = String(previous.category ?? 'MESSAGE_BROKER') as ProviderCategory;
  const nextCategory = String(next.category ?? 'MESSAGE_BROKER') as ProviderCategory;
  const updated: Record<string, unknown> = {...next};

  if (nextCategory !== prevCategory) {
    updated.providerType = defaultProviderTypeForCategory(nextCategory, adapters);
  }

  const nextType = String(updated.providerType ?? '');
  if (nextCategory === 'CONFIG_CENTER' && nextType === 'APOLLO') {
    if (!updated.apolloEnv) updated.apolloEnv = 'DEV';
    if (!updated.apolloCluster) updated.apolloCluster = 'default';
    if (!updated.apolloNamespace) updated.apolloNamespace = 'application';
    if (updated.apolloAutoRelease === undefined) updated.apolloAutoRelease = true;
  }

  return updated;
}

export function buildSaveProviderPayload(values: Record<string, unknown>): SaveProviderConfigPayload {
  const category = String(values.category ?? 'MESSAGE_BROKER') as ProviderCategory;
  const providerType = String(values.providerType ?? '').trim();
  const mergedOptions = parseOptionsRecord(values.optionsJson ? String(values.optionsJson) : '');
  let namespaceOrVhost = values.namespaceOrVhost ? String(values.namespaceOrVhost).trim() : '';

  if (category === 'CONFIG_CENTER' && providerType === 'APOLLO') {
    const env = String(values.apolloEnv ?? '').trim() || 'DEV';
    const appId = String(values.apolloAppId ?? '').trim() || namespaceOrVhost || 'default';
    const cluster = String(values.apolloCluster ?? '').trim() || 'default';
    const namespace = String(values.apolloNamespace ?? '').trim() || 'application';
    const autoRelease = values.apolloAutoRelease !== false;
    mergedOptions.env = env;
    mergedOptions.appId = appId;
    mergedOptions.cluster = cluster;
    mergedOptions.namespace = namespace;
    mergedOptions.autoRelease = autoRelease;
    if (!namespaceOrVhost) {
      namespaceOrVhost = appId;
    }
  } else if (category === 'SERVICE_REGISTRY' && providerType === 'NACOS') {
    const groupName = String(values.nacosGroupName ?? '').trim();
    if (groupName) {
      mergedOptions.groupName = groupName;
    } else {
      delete mergedOptions.groupName;
    }
  } else if (category === 'MESSAGE_BROKER' && providerType === 'KAFKA') {
    const clusterId = String(values.kafkaClusterId ?? '').trim();
    if (clusterId) {
      mergedOptions.clusterId = clusterId;
    } else {
      delete mergedOptions.clusterId;
    }
  }

  const optionsJson = Object.keys(mergedOptions).length > 0 ? JSON.stringify(mergedOptions) : undefined;

  return {
    code: String(values.code ?? '').trim(),
    name: String(values.name ?? '').trim(),
    category,
    providerType,
    endpoint: values.endpoint ? String(values.endpoint).trim() : undefined,
    username: values.username ? String(values.username).trim() : undefined,
    secret: values.secret ? String(values.secret) : undefined,
    namespaceOrVhost: namespaceOrVhost || undefined,
    optionsJson,
    enabled: values.enabled !== false,
    defaultProvider: Boolean(values.defaultProvider),
  };
}

interface AdapterFieldCopy {
  endpointTitle: string;
  endpointPlaceholder: string;
  endpointDescription?: string;
  usernameTitle: string;
  secretTitle: string;
  namespaceTitle: string;
  namespacePlaceholder: string;
}

function resolveAdapterFieldCopy(t: TranslateFn, category: ProviderCategory, providerType: string): AdapterFieldCopy {
  if (category === 'CONFIG_CENTER' && providerType === 'APOLLO') {
    return {
      endpointTitle: t('infra.provider.apollo.endpoint', 'Apollo Portal OpenAPI 地址'),
      endpointPlaceholder: 'http://127.0.0.1:8070',
      endpointDescription: t(
        'infra.provider.apollo.endpointHint',
        '填写 Apollo Portal 地址（适配器将调用 /openapi/v1/envs/{env}/apps/{appId}/clusters/{cluster}/namespaces/{namespace}）',
      ),
      usernameTitle: t('infra.provider.apollo.operator', 'Apollo 操作人账号'),
      secretTitle: t('infra.provider.apollo.token', 'Apollo OpenAPI Token'),
      namespaceTitle: t('infra.provider.namespaceOrVhost', '默认命名空间 / 应用标识'),
      namespacePlaceholder: 'simplepoint-app',
    };
  }
  if (providerType === 'NACOS') {
    return {
      endpointTitle: t('infra.provider.nacos.endpoint', 'Nacos 服务端地址'),
      endpointPlaceholder: 'http://127.0.0.1:8848/nacos',
      endpointDescription: t(
        'infra.provider.nacos.endpointHint',
        '支持自动补全 /nacos 上下文路径；留空账号时密钥将直接作为 accessToken 使用',
      ),
      usernameTitle: t('infra.provider.nacos.username', 'Nacos 登录账号'),
      secretTitle: t('infra.provider.nacos.secret', 'Nacos 密码 / accessToken'),
      namespaceTitle: t('infra.provider.nacos.namespace', 'Nacos 命名空间 ID'),
      namespacePlaceholder: 'public',
    };
  }
  if (category === 'MESSAGE_BROKER' && providerType === 'KAFKA') {
    return {
      endpointTitle: t('infra.provider.kafka.endpoint', 'Kafka REST Proxy / Admin API 地址'),
      endpointPlaceholder: 'http://127.0.0.1:8082',
      endpointDescription: t(
        'infra.provider.kafka.endpointHint',
        '支持 Kafka REST Proxy v3 (/v3/clusters) 与 Topic 生产预览接口；留空账号时密钥将作为 Bearer Token',
      ),
      usernameTitle: t('infra.provider.username', '认证账号（可选）'),
      secretTitle: t('infra.provider.kafka.secret', '密码 / Bearer Token'),
      namespaceTitle: t('infra.provider.kafka.defaultCluster', '默认 Cluster ID（可选）'),
      namespacePlaceholder: 'lkc-default',
    };
  }
  if (category === 'MESSAGE_BROKER' && providerType === 'ROCKETMQ') {
    return {
      endpointTitle: t('infra.provider.rocketmq.endpoint', 'RocketMQ Dashboard HTTP 地址'),
      endpointPlaceholder: 'http://127.0.0.1:8080',
      endpointDescription: t(
        'infra.provider.rocketmq.endpointHint',
        '对接 RocketMQ Dashboard /cluster/list.query、/topic/list.query 与死信队列统计接口',
      ),
      usernameTitle: t('infra.provider.username', '认证账号（可选）'),
      secretTitle: t('infra.provider.rocketmq.secret', '密码 / Bearer Token'),
      namespaceTitle: t('infra.provider.rocketmq.cluster', '默认集群名称'),
      namespacePlaceholder: 'DefaultCluster',
    };
  }
  return {
    endpointTitle: t('infra.provider.endpoint', '接入地址'),
    endpointPlaceholder:
      providerType === 'RABBITMQ'
        ? 'http://127.0.0.1:15672'
        : providerType === 'CONSUL' || providerType === 'CONSUL_KV'
          ? 'http://127.0.0.1:8500'
          : 'http://127.0.0.1:8080',
    usernameTitle: t('infra.provider.username', '认证账号'),
    secretTitle: t('infra.provider.secret', '认证密钥 / 令牌'),
    namespaceTitle: t('infra.provider.namespaceOrVhost', '命名空间 / VHost'),
    namespacePlaceholder: providerType === 'RABBITMQ' ? '/' : 'default',
  };
}

export function buildProviderFormSchema(params: {
  t: TranslateFn;
  editingRow: ProviderConfigRow | null;
  category: ProviderCategory;
  providerType: string;
  categoryAdapters: ProviderAdapterDescriptor[];
}): {schema: RJSFSchema; uiSchema: UiSchema} {
  const {t, editingRow, category, providerType, categoryAdapters} = params;
  const copy = resolveAdapterFieldCopy(t, category, providerType);
  const endpointRequired = !LOCAL_PROVIDER_TYPES.has(providerType);
  const isApollo = category === 'CONFIG_CENTER' && providerType === 'APOLLO';
  const isNacosRegistry = category === 'SERVICE_REGISTRY' && providerType === 'NACOS';
  const isKafka = category === 'MESSAGE_BROKER' && providerType === 'KAFKA';

  const properties: Record<string, RJSFSchema> = {
    code: {
      type: 'string',
      minLength: 2,
      title: t('infra.provider.code', '连接编码'),
      readOnly: Boolean(editingRow),
    },
    name: {
      type: 'string',
      minLength: 1,
      title: t('infra.provider.name', '连接名称'),
    },
    category: {
      type: 'string',
      title: t('infra.provider.category', '中间件分类'),
      oneOf: [
        {const: 'MESSAGE_BROKER', title: `${formatCategoryLabel(t, 'MESSAGE_BROKER')} (MESSAGE_BROKER)`},
        {const: 'SERVICE_REGISTRY', title: `${formatCategoryLabel(t, 'SERVICE_REGISTRY')} (SERVICE_REGISTRY)`},
        {const: 'CONFIG_CENTER', title: `${formatCategoryLabel(t, 'CONFIG_CENTER')} (CONFIG_CENTER)`},
      ],
    },
    providerType: {
      type: 'string',
      title: t('infra.provider.providerType', '适配器类型'),
      oneOf: categoryAdapters.map((adapter) => ({
        const: adapter.providerType,
        title: adapter.implemented ? `${adapter.displayName} (${adapter.providerType})` : adapter.displayName,
      })),
    },
    endpoint: {
      type: 'string',
      title: copy.endpointTitle,
      description: copy.endpointDescription,
    },
    username: {
      type: 'string',
      title: copy.usernameTitle,
    },
    secret: {
      type: 'string',
      title: copy.secretTitle,
      description: editingRow ? t('infra.provider.secretPlaceholder', '留空则保留已有密钥不变') : undefined,
    },
  };

  if (isApollo) {
    properties.apolloEnv = {
      type: 'string',
      minLength: 1,
      default: 'DEV',
      title: t('infra.provider.apollo.env', 'Apollo 环境 (env)'),
      description: t('infra.provider.apollo.envHint', '如 DEV / FAT / UAT / PRO'),
    };
    properties.apolloAppId = {
      type: 'string',
      minLength: 1,
      title: t('infra.provider.apollo.appId', 'Apollo 应用 ID (appId)'),
    };
    properties.apolloCluster = {
      type: 'string',
      minLength: 1,
      default: 'default',
      title: t('infra.provider.apollo.cluster', 'Apollo 集群 (cluster)'),
    };
    properties.apolloNamespace = {
      type: 'string',
      minLength: 1,
      default: 'application',
      title: t('infra.provider.apollo.namespace', 'Apollo 命名空间 (namespace)'),
    };
    properties.apolloAutoRelease = {
      type: 'boolean',
      default: true,
      title: t('infra.provider.apollo.autoRelease', '写入后自动发布命名空间 (autoRelease)'),
    };
  } else {
    properties.namespaceOrVhost = {
      type: 'string',
      title: copy.namespaceTitle,
    };
  }

  if (isNacosRegistry) {
    properties.nacosGroupName = {
      type: 'string',
      title: t('infra.provider.nacos.groupName', 'Nacos 服务分组 (groupName)'),
      description: t('infra.provider.nacos.groupNameHint', '留空使用 Nacos 默认分组 DEFAULT_GROUP'),
    };
  }

  if (isKafka) {
    properties.kafkaClusterId = {
      type: 'string',
      title: t('infra.provider.kafka.clusterId', '指定 Kafka Cluster ID（options.clusterId）'),
      description: t('infra.provider.kafka.clusterIdHint', '可选，留空自动选择 /v3/clusters 返回的首个集群'),
    };
  }

  properties.optionsJson = {
    type: 'string',
    title: t('infra.provider.optionsJson', '其他扩展参数（JSON）'),
    description: t('infra.provider.optionsJsonHint', '可选 JSON 对象，保存时会自动与上方适配器专有参数合并'),
    'x-ui': {format: 'json'},
  };
  properties.enabled = {
    type: 'boolean',
    title: t('infra.provider.enabled', '启用状态'),
  };
  properties.defaultProvider = {
    type: 'boolean',
    title: t('infra.provider.defaultProvider', '默认连接器'),
  };

  const required = ['code', 'name', 'category', 'providerType'];
  if (endpointRequired) required.push('endpoint');
  if (isApollo) required.push('apolloEnv', 'apolloAppId', 'apolloCluster', 'apolloNamespace');

  const uiSchema: UiSchema = {
    endpoint: {'ui:placeholder': copy.endpointPlaceholder},
    namespaceOrVhost: {'ui:placeholder': copy.namespacePlaceholder},
    secret: {'ui:widget': 'password'},
    optionsJson: {'ui:widget': 'textarea', 'ui:options': {rows: 3}},
    apolloEnv: {'ui:placeholder': 'DEV'},
    apolloAppId: {'ui:placeholder': 'simplepoint-dashboard'},
    apolloCluster: {'ui:placeholder': 'default'},
    apolloNamespace: {'ui:placeholder': 'application'},
    nacosGroupName: {'ui:placeholder': 'DEFAULT_GROUP'},
    kafkaClusterId: {'ui:placeholder': 'lkc-cluster-1'},
  };

  return {
    schema: {
      type: 'object',
      required,
      properties,
    },
    uiSchema,
  };
}
