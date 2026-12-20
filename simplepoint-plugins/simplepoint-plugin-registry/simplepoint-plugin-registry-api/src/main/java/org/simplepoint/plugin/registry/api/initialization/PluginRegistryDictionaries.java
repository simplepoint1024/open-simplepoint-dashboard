package org.simplepoint.plugin.registry.api.initialization;

import java.util.List;
import org.simplepoint.platform.dictionary.DictionaryContribution;
import org.simplepoint.platform.dictionary.DictionaryDeclaration;
import org.simplepoint.platform.dictionary.DictionaryDefinitions;
import org.simplepoint.platform.dictionary.DictionaryItemDeclaration;
import org.simplepoint.plugin.registry.api.constants.PluginDictionaryCodes;

/** Authoritative domain dictionary metadata for the plugin registry module. */
public final class PluginRegistryDictionaries implements DictionaryDefinitions {

  private static final DictionaryContribution DECLARATION =
      new DictionaryContribution(
          "plugin-registry",
          "plugin-registry-domain-dictionaries",
          "1",
          350,
          List.of(
              new DictionaryDeclaration(
                  PluginDictionaryCodes.TIER,
                  "插件运行层级",
                  "SEPP 插件架构的三级运行时分类",
                  110,
                  List.of(
                      item("NATIVE_COMPOSABLE", "原生可组合插件", "plugins.tier.NATIVE_COMPOSABLE", 10),
                      item("REMOTE_SERVICE", "远程扩展服务", "plugins.tier.REMOTE_SERVICE", 20),
                      item("LOWCODE_PACK", "低代码扩展包", "plugins.tier.LOWCODE_PACK", 30))),
              new DictionaryDeclaration(
                  PluginDictionaryCodes.PLATFORM_STATUS,
                  "平台插件状态",
                  "插件在平台供给与治理侧的生命周期状态",
                  111,
                  List.of(
                      item("UPLOADED", "已上传", "plugins.platformStatus.UPLOADED", 10),
                      item("VERIFIED", "已校验", "plugins.platformStatus.VERIFIED", 20),
                      item("INSTALLED", "已安装", "plugins.platformStatus.INSTALLED", 30),
                      item("ENABLED", "已启用", "plugins.platformStatus.ENABLED", 40),
                      item("DISABLED", "已停用", "plugins.platformStatus.DISABLED", 50),
                      item("UNINSTALLED", "已卸载", "plugins.platformStatus.UNINSTALLED", 60),
                      item("PURGED", "已清理", "plugins.platformStatus.PURGED", 70))),
              new DictionaryDeclaration(
                  PluginDictionaryCodes.TENANT_STATUS,
                  "租户插件状态",
                  "插件在租户工作空间内的激活状态",
                  112,
                  List.of(
                      item("ACTIVE", "已启用", "plugins.tenantStatus.ACTIVE", 10),
                      item("SUSPENDED", "已暂停", "plugins.tenantStatus.SUSPENDED", 20),
                      item("UNINSTALLED", "已卸载", "plugins.tenantStatus.UNINSTALLED", 30))),
              new DictionaryDeclaration(
                  PluginDictionaryCodes.AUDIT_SCOPE_TYPE,
                  "插件审计作用域",
                  "插件生命周期审计记录的作用域层级",
                  113,
                  List.of(
                      item("PLATFORM", "平台级", "plugins.auditScope.PLATFORM", 10),
                      item("TENANT", "租户级", "plugins.auditScope.TENANT", 20))),
              new DictionaryDeclaration(
                  PluginDictionaryCodes.AUDIT_ACTION,
                  "插件生命周期操作",
                  "平台与租户插件生命周期审计动作分类",
                  114,
                  List.of(
                      item("SYNC_BUILTIN", "同步内置插件", "plugins.auditAction.SYNC_BUILTIN", 10),
                      item("UPLOAD_PACKAGE", "上传插件包", "plugins.auditAction.UPLOAD_PACKAGE", 20),
                      item("REGISTER_REMOTE", "注册远程插件", "plugins.auditAction.REGISTER_REMOTE", 30),
                      item("REGISTER_LOWCODE", "注册低代码包", "plugins.auditAction.REGISTER_LOWCODE", 40),
                      item("UPGRADE_VERSION", "升级插件版本", "plugins.auditAction.UPGRADE_VERSION", 50),
                      item("ENABLE_PLATFORM", "平台启用", "plugins.auditAction.ENABLE_PLATFORM", 60),
                      item("DISABLE_PLATFORM", "平台停用", "plugins.auditAction.DISABLE_PLATFORM", 70),
                      item("UNINSTALL_PLATFORM", "平台卸载", "plugins.auditAction.UNINSTALL_PLATFORM", 80),
                      item("INSTALL_TENANT", "租户安装", "plugins.auditAction.INSTALL_TENANT", 90),
                      item("SUSPEND_TENANT", "租户暂停", "plugins.auditAction.SUSPEND_TENANT", 100),
                      item("RESUME_TENANT", "租户恢复", "plugins.auditAction.RESUME_TENANT", 110),
                      item("UNINSTALL_TENANT", "租户卸载", "plugins.auditAction.UNINSTALL_TENANT", 120),
                      item(
                          "REGISTER_TENANT_LOWCODE",
                          "租户发布低代码包",
                          "plugins.auditAction.REGISTER_TENANT_LOWCODE",
                          130)))));

  /** Public metadata constructor for module planning. */
  public PluginRegistryDictionaries() {}

  @Override
  public DictionaryContribution declaration() {
    return DECLARATION;
  }

  private static DictionaryItemDeclaration item(
      final String value, final String name, final String i18nKey, final int sort) {
    return new DictionaryItemDeclaration(value, name, i18nKey, name, sort);
  }
}
