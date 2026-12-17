import type {FormValidation, RJSFSchema, UiSchema} from '@rjsf/utils';
import {
  EXTENSION_TYPE_META,
  PLUGIN_ID_REGEX,
  PLUGIN_VERSION_REGEX,
  type ExtensionDeclaration,
  type ExtensionType,
  type PluginCatalogView,
  type UninstallPolicyMode,
} from '@/api/plugins';
import type {TranslateFn} from '../../components/pluginShared';

export interface RemotePluginFormValues {
  pluginId: string;
  version: string;
  name: string;
  summary?: string;
  vendor?: string;
  icon?: string;
  remoteEndpoint: string;
  httpNamespace?: string;
  frontendRemoteName?: string;
  frontendRemoteEntry?: string;
  frontendMfVersion?: string;
  frontendRemoteVersion?: string;
  frontendRemoteIntegrity?: string;
  extensionsJson?: string;
  uninstallPolicyMode: UninstallPolicyMode;
  autoEnable: boolean;
}

export interface UpgradeFormValues {
  version: string;
  summary?: string;
  remoteEndpoint?: string;
  frontendRemoteEntry?: string;
  frontendRemoteVersion?: string;
  frontendMfVersion?: string;
  frontendRemoteIntegrity?: string;
  bundleJson?: string;
  reason?: string;
}

const VALID_EXTENSION_TYPES = new Set<string>(Object.keys(EXTENSION_TYPE_META));

export function defaultRemoteFormValues(): RemotePluginFormValues {
  return {
    pluginId: '',
    version: '1.0.0',
    name: '',
    summary: '',
    vendor: '',
    icon: 'ApiOutlined',
    remoteEndpoint: 'https://',
    httpNamespace: '',
    frontendRemoteName: '',
    frontendRemoteEntry: '',
    frontendMfVersion: '2.0',
    frontendRemoteVersion: '1.0.0',
    frontendRemoteIntegrity: '',
    extensionsJson: '[]',
    uninstallPolicyMode: 'ARCHIVE_AND_DEGRADE',
    autoEnable: true,
  };
}

export function createInitialUpgradeFormValues(plugin: PluginCatalogView): UpgradeFormValues {
  const activeVersion = plugin.versions.find((v) => v.active);
  return {
    version: '',
    summary: plugin.summary ?? '',
    remoteEndpoint: plugin.remoteEndpoint ?? '',
    frontendRemoteEntry: plugin.frontendRemoteEntry ?? '',
    frontendRemoteVersion: plugin.frontendRemoteVersion ?? '',
    frontendMfVersion: activeVersion?.manifest?.frontendMfVersion ?? '2.0',
    frontendRemoteIntegrity: activeVersion?.manifest?.frontendRemoteIntegrity ?? '',
    bundleJson: activeVersion?.bundleJson ?? '',
    reason: '',
  };
}

export function parseExtensionsJson(raw?: string): {declarations?: ExtensionDeclaration[]; error?: string} {
  const trimmed = raw?.trim();
  if (!trimmed) return {declarations: []};
  let parsed: unknown;
  try {
    parsed = JSON.parse(trimmed);
  } catch {
    return {error: '扩展点声明必须是合法的 JSON 数组'};
  }
  if (!Array.isArray(parsed)) {
    return {error: '扩展点声明顶层必须是 JSON 数组（如 []）'};
  }
  const result: ExtensionDeclaration[] = [];
  for (let i = 0; i < parsed.length; i++) {
    const item = parsed[i];
    if (!item || typeof item !== 'object' || Array.isArray(item)) {
      return {error: `第 ${i + 1} 项扩展点声明必须是 JSON 对象`};
    }
    const rec = item as Record<string, unknown>;
    const extType = typeof rec.extensionType === 'string' ? rec.extensionType.trim() : '';
    if (!VALID_EXTENSION_TYPES.has(extType)) {
      return {error: `第 ${i + 1} 项扩展点的 extensionType 不合法`};
    }
    const extKey = typeof rec.extensionKey === 'string' ? rec.extensionKey.trim() : '';
    if (!extKey) {
      return {error: `第 ${i + 1} 项扩展点缺少 extensionKey`};
    }
    const descriptor =
      rec.descriptor && typeof rec.descriptor === 'object' && !Array.isArray(rec.descriptor)
        ? (rec.descriptor as Record<string, unknown>)
        : undefined;
    result.push({
      extensionType: extType as ExtensionType,
      extensionKey: extKey,
      version: typeof rec.version === 'string' ? rec.version.trim() : undefined,
      title: typeof rec.title === 'string' ? rec.title.trim() : extKey,
      description: typeof rec.description === 'string' ? rec.description.trim() : undefined,
      requiredAuthority: typeof rec.requiredAuthority === 'string' ? rec.requiredAuthority.trim() : undefined,
      remoteComponent: typeof rec.remoteComponent === 'string' ? rec.remoteComponent.trim() : undefined,
      descriptor,
    });
  }
  return {declarations: result};
}

export function validateJsonObjectText(raw?: string): string | undefined {
  const trimmed = raw?.trim();
  if (!trimmed) return undefined;
  try {
    const parsed = JSON.parse(trimmed);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return '声明式配置必须是合法的 JSON 对象（以 { 开头）';
    }
    return undefined;
  } catch {
    return 'JSON 格式不正确，请检查引号、逗号与括号';
  }
}

export function buildRemoteSchema(t: TranslateFn): RJSFSchema {
  return {
    type: 'object',
    required: ['pluginId', 'version', 'name', 'remoteEndpoint'],
    properties: {
      pluginId: {
        type: 'string',
        title: '插件标识 (pluginId)',
        description: '全局唯一反向域名标识，例如 com.isv.tax-engine',
        minLength: 2,
        maxLength: 127,
      },
      version: {
        type: 'string',
        title: '语义化版本',
        default: '1.0.0',
        minLength: 1,
        maxLength: 63,
      },
      name: {
        type: 'string',
        title: '插件展示名称',
        minLength: 1,
        maxLength: 160,
      },
      summary: {
        type: 'string',
        title: '业务摘要',
        maxLength: 500,
      },
      vendor: {
        type: 'string',
        title: '发行厂商 / ISV',
        maxLength: 120,
      },
      icon: {
        type: 'string',
        title: '插件图标',
      },
      remoteEndpoint: {
        type: 'string',
        title: '远程服务端点 (HTTPS)',
        description: '遵循 SEP v1 协议并受 SSRF 防护校验，如 https://plugin.example.com',
      },
      httpNamespace: {
        type: 'string',
        title: '逻辑 HTTP 命名空间（可选）',
      },
      frontendRemoteName: {
        type: 'string',
        title: t('plugins.governance.remote.mfName', '远端微前端名称（可选）'),
        description: t(
          'plugins.governance.remote.mfNameHint',
          '远端微前端（Module Federation）配置：唯一容器名称，如 demo_remote',
        ),
      },
      frontendRemoteEntry: {
        type: 'string',
        title: t('plugins.governance.remote.mfEntry', '远端微前端入口地址（可选）'),
        description: t(
          'plugins.governance.remote.mfEntryHint',
          '支持同源路径或 HTTPS 地址，如 /remotes/demo/mf-manifest.json 或 https://cdn.example.com/mf/mf-manifest.json',
        ),
      },
      frontendMfVersion: {
        type: 'string',
        title: t('plugins.governance.remote.mfVersion', '远端 MF 协议版本（默认 2.0）'),
        default: '2.0',
        description: t('plugins.governance.remote.mfVersionHint', 'Module Federation 运行时协议版本，默认 2.0'),
      },
      frontendRemoteVersion: {
        type: 'string',
        title: t('plugins.governance.remote.mfReleaseVersion', '远端微前端发布版本（可选）'),
      },
      frontendRemoteIntegrity: {
        type: 'string',
        title: t('plugins.governance.remote.mfIntegrity', '远端入口 SRI 完整性摘要（可选）'),
        description: t('plugins.governance.remote.mfIntegrityHint', '可选 Subresource Integrity 摘要，例如 sha384-...'),
      },
      extensionsJson: {
        type: 'string',
        title: '扩展点声明 (JSON 数组)',
        description: '例如 [{"extensionType":"PORTAL_WIDGET","extensionKey":"ext.card@1","title":"业务卡片"}]',
      },
      uninstallPolicyMode: {
        type: 'string',
        title: '卸载策略',
        oneOf: [
          {const: 'ARCHIVE_AND_DEGRADE', title: '归档并只读降级 (ARCHIVE_AND_DEGRADE)'},
          {const: 'STRICT_BLOCK', title: '严格阻断有引用卸载 (STRICT_BLOCK)'},
        ],
        default: 'ARCHIVE_AND_DEGRADE',
      },
      autoEnable: {
        type: 'boolean',
        title: '注册后立即在平台启用',
        default: true,
      },
    },
  };
}

export const REMOTE_UI_SCHEMA: UiSchema = {
  summary: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
  frontendRemoteName: {'ui:placeholder': 'demo_remote'},
  frontendRemoteEntry: {
    'ui:placeholder': '/remotes/demo/mf-manifest.json 或 https://cdn.example.com/mf/mf-manifest.json',
  },
  frontendMfVersion: {'ui:placeholder': '2.0'},
  frontendRemoteVersion: {'ui:placeholder': '1.0.0'},
  frontendRemoteIntegrity: {'ui:placeholder': 'sha384-...'},
  extensionsJson: {
    'ui:widget': 'textarea',
    'ui:options': {rows: 5},
    'ui:placeholder':
      '[{"extensionType":"FORM_COMPONENT","extensionKey":"field.sample@1","title":"示例控件","remoteComponent":"./SampleField"}]',
  },
  uninstallPolicyMode: {'ui:widget': 'SelectWidget'},
  autoEnable: {'ui:widget': 'Switch'},
};

export function validateRemoteForm(data: unknown, errors: FormValidation): FormValidation {
  const form = (data ?? {}) as Partial<RemotePluginFormValues>;
  if (form.pluginId && !PLUGIN_ID_REGEX.test(form.pluginId.trim())) {
    errors.pluginId?.addError('仅允许字母、数字、点、下划线和连字符（2~127 字符）');
  }
  if (form.version && !PLUGIN_VERSION_REGEX.test(form.version.trim())) {
    errors.version?.addError('版本号格式不合法，示例：1.0.0');
  }
  if (form.remoteEndpoint && !/^https?:\/\/.+/i.test(form.remoteEndpoint.trim())) {
    errors.remoteEndpoint?.addError('请填写完整的 HTTPS 远程端点 URL');
  }
  const hasRemoteName = Boolean(form.frontendRemoteName?.trim());
  const hasRemoteEntry = Boolean(form.frontendRemoteEntry?.trim());
  const hasIntegrity = Boolean(form.frontendRemoteIntegrity?.trim());
  if (hasRemoteName !== hasRemoteEntry) {
    if (!hasRemoteName) {
      errors.frontendRemoteName?.addError('配置远端微前端时必须同时提供远端名称与入口地址');
    }
    if (!hasRemoteEntry) {
      errors.frontendRemoteEntry?.addError('配置远端微前端时必须同时提供远端名称与入口地址');
    }
  }
  if (hasIntegrity && (!hasRemoteName || !hasRemoteEntry)) {
    errors.frontendRemoteIntegrity?.addError('配置 SRI 完整性摘要时必须同时填写远端微前端名称与入口地址');
  }
  const parsedExt = parseExtensionsJson(form.extensionsJson);
  if (parsedExt.error) {
    errors.extensionsJson?.addError(parsedExt.error);
  }
  return errors;
}

export function buildUpgradeSchema(upgradeTarget: PluginCatalogView | null): RJSFSchema {
  const isRemote = upgradeTarget?.tier === 'REMOTE_SERVICE';
  const isLowCode = upgradeTarget?.tier === 'LOWCODE_PACK';
  return {
    type: 'object',
    required: ['version'],
    properties: {
      version: {
        type: 'string',
        title: '目标语义化版本',
        description: upgradeTarget ? `当前版本为 v${upgradeTarget.currentVersion}，目标版本号不可重复` : undefined,
        minLength: 1,
        maxLength: 63,
      },
      summary: {
        type: 'string',
        title: '更新业务摘要（可选）',
        maxLength: 500,
      },
      ...(isRemote
        ? {
            remoteEndpoint: {
              type: 'string',
              title: '更新远程端点 HTTPS（可选）',
            },
            frontendRemoteEntry: {
              type: 'string',
              title: '更新前端 MF Entry（可选）',
            },
            frontendMfVersion: {
              type: 'string',
              title: '更新前端 MF 协议版本（可选，默认 2.0）',
            },
            frontendRemoteVersion: {
              type: 'string',
              title: '更新前端 MF 发布版本（可选）',
            },
            frontendRemoteIntegrity: {
              type: 'string',
              title: '更新远端入口 SRI 摘要（可选）',
            },
          }
        : {}),
      ...(isLowCode
        ? {
            bundleJson: {
              type: 'string',
              title: '更新声明式配置 JSON（可选）',
            },
          }
        : {}),
      reason: {
        type: 'string',
        title: '升级变更说明',
        maxLength: 300,
      },
    },
  };
}

export const UPGRADE_UI_SCHEMA: UiSchema = {
  summary: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
  bundleJson: {'ui:widget': 'textarea', 'ui:options': {rows: 7}},
  reason: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
};

export function validateUpgradeForm(data: unknown, errors: FormValidation): FormValidation {
  const form = (data ?? {}) as Partial<UpgradeFormValues>;
  if (form.version && !PLUGIN_VERSION_REGEX.test(form.version.trim())) {
    errors.version?.addError('版本号格式不合法，示例：1.1.0');
  }
  if (form.bundleJson?.trim()) {
    const err = validateJsonObjectText(form.bundleJson);
    if (err) errors.bundleJson?.addError(err);
  }
  return errors;
}
