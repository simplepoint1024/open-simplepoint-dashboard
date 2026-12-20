package org.simplepoint.plugin.rbac.tenant.service.initialize;

import java.util.List;
import org.simplepoint.platform.bootstrap.BootstrapContribution;
import org.simplepoint.platform.bootstrap.PlatformBootstrapContribution;
import org.simplepoint.plugin.rbac.tenant.api.service.DictionaryItemService;
import org.simplepoint.plugin.rbac.tenant.api.service.DictionaryService;
import org.simplepoint.security.SecurityDictionaryCodes;
import org.simplepoint.security.entity.PlatformRole;
import org.simplepoint.security.entity.ResourceType;
import org.simplepoint.security.entity.SystemRole;
import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Component;

/**
 * Registers reusable security, resource, role, gender, and permission-automation dictionaries
 * owned by the identity domain.
 */
@Component
public class SecurityDomainDictionariesInitializer {

  private static final String INIT_MODULE = "security-domain-dictionaries";

  /** Registers the security domain dictionaries bootstrap contribution. */
  @Bean
  public PlatformBootstrapContribution securityDomainDictionariesBootstrapContribution(
      final DictionaryService dictionaryService,
      final DictionaryItemService dictionaryItemService) {
    return () ->
        BootstrapContribution.versioned(
            "rbac-tenant",
            "dictionary",
            INIT_MODULE,
            "1",
            311,
            () -> initialize(dictionaryService, dictionaryItemService));
  }

  private void initialize(
      final DictionaryService dictionaryService,
      final DictionaryItemService dictionaryItemService) {
    registerResourceTypes(dictionaryService, dictionaryItemService);
    registerResourceRouteKinds(dictionaryService, dictionaryItemService);
    registerPlatformRoles(dictionaryService, dictionaryItemService);
    registerSystemRoles(dictionaryService, dictionaryItemService);
    registerPlatformAuditActions(dictionaryService, dictionaryItemService);
    registerUserGenders(dictionaryService, dictionaryItemService);
    registerPermissionAutomationDictionaries(dictionaryService, dictionaryItemService);
  }

  private void registerResourceTypes(
      final DictionaryService dictionaries, final DictionaryItemService items) {
    var dict =
        BuiltInDictionaryRegistrar.ensureDictionary(
            dictionaries,
            SecurityDictionaryCodes.RESOURCE_TYPE,
            "资源类型",
            "统一描述目录分组、模块、页面、功能、操作与接口资源类型",
            41);
    List<String[]> labels =
        List.of(
            new String[] {ResourceType.GROUP.name(), "分组", "resources.type.GROUP"},
            new String[] {ResourceType.MODULE.name(), "模块", "resources.type.MODULE"},
            new String[] {ResourceType.PAGE.name(), "页面", "resources.type.PAGE"},
            new String[] {ResourceType.FEATURE.name(), "功能", "resources.type.FEATURE"},
            new String[] {ResourceType.ACTION.name(), "操作", "resources.type.ACTION"},
            new String[] {ResourceType.API.name(), "接口", "resources.type.API"});
    int sort = 10;
    for (String[] entry : labels) {
      BuiltInDictionaryRegistrar.ensureItem(
          items, dict.getCode(), entry[0], entry[1], entry[2], "资源类型：" + entry[1], sort);
      sort += 10;
    }
  }

  private void registerResourceRouteKinds(
      final DictionaryService dictionaries, final DictionaryItemService items) {
    var dict =
        BuiltInDictionaryRegistrar.ensureDictionary(
            dictionaries,
            SecurityDictionaryCodes.RESOURCE_ROUTE_KIND,
            "菜单路由形态",
            "定义资源在导航栏中的展示方式",
            42);
    List<String[]> labels =
        List.of(
            new String[] {"group", "分组标题", "resources.routeKind.group"},
            new String[] {"submenu", "子菜单目录", "resources.routeKind.submenu"},
            new String[] {"item", "菜单项", "resources.routeKind.item"},
            new String[] {"hidden", "隐藏运行时宿主", "resources.routeKind.hidden"},
            new String[] {"link", "外部链接", "resources.routeKind.link"});
    int sort = 10;
    for (String[] entry : labels) {
      BuiltInDictionaryRegistrar.ensureItem(
          items, dict.getCode(), entry[0], entry[1], entry[2], "路由形态：" + entry[1], sort);
      sort += 10;
    }
  }

  private void registerPlatformRoles(
      final DictionaryService dictionaries, final DictionaryItemService items) {
    var dict =
        BuiltInDictionaryRegistrar.ensureDictionary(
            dictionaries,
            SecurityDictionaryCodes.PLATFORM_ROLE,
            "平台控制面角色",
            "定义 PLATFORM 工作台的授权角色",
            43);
    List<String[]> labels =
        List.of(
            new String[] {
              PlatformRole.PLATFORM_ADMIN.name(), "平台管理员", "platform-accounts.role.PLATFORM_ADMIN"
            },
            new String[] {
              PlatformRole.ACCOUNT_ADMIN.name(), "账号管理员", "platform-accounts.role.ACCOUNT_ADMIN"
            },
            new String[] {
              PlatformRole.AUDITOR.name(), "安全审计员", "platform-accounts.role.AUDITOR"
            });
    int sort = 10;
    for (String[] entry : labels) {
      BuiltInDictionaryRegistrar.ensureItem(
          items, dict.getCode(), entry[0], entry[1], entry[2], "平台角色：" + entry[1], sort);
      sort += 10;
    }
  }

  private void registerSystemRoles(
      final DictionaryService dictionaries, final DictionaryItemService items) {
    var dict =
        BuiltInDictionaryRegistrar.ensureDictionary(
            dictionaries,
            SecurityDictionaryCodes.SYSTEM_ROLE,
            "系统运维角色",
            "定义 SYSTEM 工作台的运维与审计角色",
            44);
    List<String[]> labels =
        List.of(
            new String[] {
              SystemRole.SYSTEM_ADMIN.name(), "系统管理员", "system-accounts.role.SYSTEM_ADMIN"
            },
            new String[] {SystemRole.SRE_OPS.name(), "运维工程师", "system-accounts.role.SRE_OPS"},
            new String[] {
              SystemRole.SECURITY_AUDITOR.name(), "安全审计员", "system-accounts.role.SECURITY_AUDITOR"
            });
    int sort = 10;
    for (String[] entry : labels) {
      BuiltInDictionaryRegistrar.ensureItem(
          items, dict.getCode(), entry[0], entry[1], entry[2], "系统角色：" + entry[1], sort);
      sort += 10;
    }
  }

  private void registerPlatformAuditActions(
      final DictionaryService dictionaries, final DictionaryItemService items) {
    var dict =
        BuiltInDictionaryRegistrar.ensureDictionary(
            dictionaries,
            SecurityDictionaryCodes.PLATFORM_AUDIT_ACTION,
            "安全审计动作",
            "平台与系统身份控制面审计事件动作类型",
            45);
    List<String[]> labels =
        List.of(
            new String[] {"ACCOUNT_CREATED", "创建账号", "platform-accounts.auditAction.ACCOUNT_CREATED"},
            new String[] {"ACCOUNT_UPDATED", "更新账号", "platform-accounts.auditAction.ACCOUNT_UPDATED"},
            new String[] {
              "PLATFORM_IDENTITY_CHANGED",
              "变更平台身份",
              "platform-accounts.auditAction.PLATFORM_IDENTITY_CHANGED"
            },
            new String[] {
              "SYSTEM_IDENTITY_CHANGED",
              "变更系统身份",
              "platform-accounts.auditAction.SYSTEM_IDENTITY_CHANGED"
            },
            new String[] {
              "STEP_UP_REJECTED", "强认证拒绝", "platform-accounts.auditAction.STEP_UP_REJECTED"
            });
    int sort = 10;
    for (String[] entry : labels) {
      BuiltInDictionaryRegistrar.ensureItem(
          items, dict.getCode(), entry[0], entry[1], entry[2], "审计动作：" + entry[1], sort);
      sort += 10;
    }
  }

  private void registerUserGenders(
      final DictionaryService dictionaries, final DictionaryItemService items) {
    var dict =
        BuiltInDictionaryRegistrar.ensureDictionary(
            dictionaries, SecurityDictionaryCodes.USER_GENDER, "用户性别", "用户基本资料中的性别选项", 46);
    List<String[]> labels =
        List.of(
            new String[] {"MALE", "男", "users.gender.MALE"},
            new String[] {"FEMALE", "女", "users.gender.FEMALE"},
            new String[] {"OTHER", "其他", "users.gender.OTHER"},
            new String[] {"UNKNOWN", "未知", "users.gender.UNKNOWN"});
    int sort = 10;
    for (String[] entry : labels) {
      BuiltInDictionaryRegistrar.ensureItem(
          items, dict.getCode(), entry[0], entry[1], entry[2], "性别：" + entry[1], sort);
      sort += 10;
    }
  }

  private void registerPermissionAutomationDictionaries(
      final DictionaryService dictionaries, final DictionaryItemService items) {
    var status =
        BuiltInDictionaryRegistrar.ensureDictionary(
            dictionaries,
            SecurityDictionaryCodes.PERMISSION_AUTOMATION_STATUS,
            "权限自动化执行状态",
            "权限自动变更流水执行结果状态",
            47);
    List<String[]> statusItems =
        List.of(
            new String[] {"APPLIED", "已生效", "tenant-members.permissionLedger.status.APPLIED"},
            new String[] {"NOOP", "无变更", "tenant-members.permissionLedger.status.NOOP"},
            new String[] {"REJECTED", "已拒绝", "tenant-members.permissionLedger.status.REJECTED"},
            new String[] {"FAILED", "执行失败", "tenant-members.permissionLedger.status.FAILED"});
    int sort = 10;
    for (String[] entry : statusItems) {
      BuiltInDictionaryRegistrar.ensureItem(
          items, status.getCode(), entry[0], entry[1], entry[2], "自动化状态：" + entry[1], sort);
      sort += 10;
    }

    var source =
        BuiltInDictionaryRegistrar.ensureDictionary(
            dictionaries,
            SecurityDictionaryCodes.PERMISSION_AUTOMATION_SOURCE,
            "权限自动化来源模块",
            "触发权限自动变更的来源业务模块",
            48);
    List<String[]> sourceItems =
        List.of(
            new String[] {"APP_FORM", "应用表单", "tenant-members.permissionLedger.source.APP_FORM"},
            new String[] {"WORKFLOW", "流程引擎", "tenant-members.permissionLedger.source.WORKFLOW"},
            new String[] {"MANUAL", "手工触发", "tenant-members.permissionLedger.source.MANUAL"},
            new String[] {"SYSTEM", "系统同步", "tenant-members.permissionLedger.source.SYSTEM"});
    sort = 10;
    for (String[] entry : sourceItems) {
      BuiltInDictionaryRegistrar.ensureItem(
          items, source.getCode(), entry[0], entry[1], entry[2], "自动化来源：" + entry[1], sort);
      sort += 10;
    }
  }
}
