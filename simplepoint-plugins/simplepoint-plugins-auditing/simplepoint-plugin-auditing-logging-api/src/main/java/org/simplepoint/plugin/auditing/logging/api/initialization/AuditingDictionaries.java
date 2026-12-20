package org.simplepoint.plugin.auditing.logging.api.initialization;

import java.util.List;
import org.simplepoint.platform.dictionary.DictionaryContribution;
import org.simplepoint.platform.dictionary.DictionaryDeclaration;
import org.simplepoint.platform.dictionary.DictionaryDefinitions;
import org.simplepoint.platform.dictionary.DictionaryItemDeclaration;
import org.simplepoint.plugin.auditing.logging.api.constants.AuditingDictionaryCodes;

/** Authoritative dictionary metadata for auditing, rate limiting, and Redis monitoring. */
public final class AuditingDictionaries implements DictionaryDefinitions {

  private static final DictionaryContribution DECLARATION =
      new DictionaryContribution(
          "audit-logging",
          "auditing-domain-dictionaries",
          "1",
          320,
          List.of(
              new DictionaryDeclaration(
                  AuditingDictionaryCodes.ERROR_LEVEL,
                  "错误日志级别",
                  "系统错误日志的严重程度级别",
                  70,
                  List.of(
                      item("ERROR", "错误", "auditing.error.level.ERROR", 10),
                      item("WARN", "告警", "auditing.error.level.WARN", 20),
                      item("FATAL", "致命", "auditing.error.level.FATAL", 30),
                      item("INFO", "信息", "auditing.error.level.INFO", 40))),
              new DictionaryDeclaration(
                  AuditingDictionaryCodes.LOGIN_STATUS,
                  "登录状态",
                  "认证审计日志的登录结果状态",
                  71,
                  List.of(
                      item("SUCCESS", "成功", "auditing.login.status.SUCCESS", 10),
                      item("FAILURE", "失败", "auditing.login.status.FAILURE", 20),
                      item("LOCKED", "已锁定", "auditing.login.status.LOCKED", 30))),
              new DictionaryDeclaration(
                  AuditingDictionaryCodes.LOGIN_TYPE,
                  "登录方式",
                  "认证审计日志的登录认证方式",
                  72,
                  List.of(
                      item("PASSWORD", "账号密码", "auditing.login.type.PASSWORD", 10),
                      item("TWO_FACTOR", "双因素认证", "auditing.login.type.TWO_FACTOR", 20),
                      item("OIDC", "外部身份源", "auditing.login.type.OIDC", 30),
                      item("EMAIL", "邮箱验证码", "auditing.login.type.EMAIL", 40),
                      item("SMS", "短信验证码", "auditing.login.type.SMS", 50),
                      item("OAUTH2", "OAuth2 令牌", "auditing.login.type.OAUTH2", 60))),
              new DictionaryDeclaration(
                  AuditingDictionaryCodes.GRANT_CHANGE_TYPE,
                  "授权变更类型",
                  "资源授权变更记录的业务维度",
                  73,
                  List.of(
                      item("ROLE_RESOURCE", "角色资源授权", "auditing.grant.changeType.ROLE_RESOURCE", 10),
                      item("USER_ROLE", "用户角色分配", "auditing.grant.changeType.USER_ROLE", 20),
                      item(
                          "PERMISSION_AUTOMATION",
                          "权限自动变更",
                          "auditing.grant.changeType.PERMISSION_AUTOMATION",
                          30),
                      item("TENANT_PACKAGE", "租户套餐分配", "auditing.grant.changeType.TENANT_PACKAGE", 40))),
              new DictionaryDeclaration(
                  AuditingDictionaryCodes.GRANT_ACTION,
                  "授权操作类型",
                  "资源授权变更记录的执行动作",
                  74,
                  List.of(
                      item("AUTHORIZE", "授予权限", "auditing.grant.action.AUTHORIZE", 10),
                      item("UNAUTHORIZE", "撤销权限", "auditing.grant.action.UNAUTHORIZE", 20),
                      item("GRANT", "授予", "auditing.grant.action.GRANT", 30),
                      item("REVOKE", "撤销", "auditing.grant.action.REVOKE", 40),
                      item("GRANT_ROLES", "自动授角", "auditing.grant.action.GRANT_ROLES", 50),
                      item("REVOKE_ROLES", "自动撤角", "auditing.grant.action.REVOKE_ROLES", 60),
                      item("REPLACE_ROLES", "替换角色", "auditing.grant.action.REPLACE_ROLES", 70))),
              new DictionaryDeclaration(
                  AuditingDictionaryCodes.GRANT_SUBJECT_TYPE,
                  "授权主体类型",
                  "资源授权变更记录的被授权主体类型",
                  75,
                  List.of(
                      item("ROLE", "角色", "auditing.grant.subjectType.ROLE", 10),
                      item("USER", "用户", "auditing.grant.subjectType.USER", 20),
                      item("TENANT", "租户", "auditing.grant.subjectType.TENANT", 30),
                      item("PACKAGE", "套餐", "auditing.grant.subjectType.PACKAGE", 40))),
              new DictionaryDeclaration(
                  AuditingDictionaryCodes.GRANT_TARGET_TYPE,
                  "授权目标类型",
                  "资源授权变更记录的目标对象类型",
                  76,
                  List.of(
                      item("RESOURCE", "资源", "auditing.grant.targetType.RESOURCE", 10),
                      item("ROLE", "角色", "auditing.grant.targetType.ROLE", 20),
                      item("PACKAGE", "套餐", "auditing.grant.targetType.PACKAGE", 30),
                      item("APPLICATION", "应用", "auditing.grant.targetType.APPLICATION", 40))),
              new DictionaryDeclaration(
                  AuditingDictionaryCodes.RATE_LIMIT_KEY_STRATEGY,
                  "限流键策略",
                  "服务与接口限流规则的令牌桶限流维度",
                  77,
                  List.of(
                      item("GLOBAL", "全局共享", "auditing.ratelimit.keyStrategy.GLOBAL", 10),
                      item("CLIENT_IP", "按客户端 IP", "auditing.ratelimit.keyStrategy.CLIENT_IP", 20),
                      item("USER_ID", "按用户", "auditing.ratelimit.keyStrategy.USER_ID", 30),
                      item("TENANT_ID", "按租户", "auditing.ratelimit.keyStrategy.TENANT_ID", 40))),
              new DictionaryDeclaration(
                  AuditingDictionaryCodes.RATE_LIMIT_HTTP_METHOD,
                  "HTTP 请求方法",
                  "接口限流规则支持的 HTTP 方法",
                  78,
                  List.of(
                      item("GET", "GET", "auditing.ratelimit.httpMethod.GET", 10),
                      item("POST", "POST", "auditing.ratelimit.httpMethod.POST", 20),
                      item("PUT", "PUT", "auditing.ratelimit.httpMethod.PUT", 30),
                      item("DELETE", "DELETE", "auditing.ratelimit.httpMethod.DELETE", 40),
                      item("PATCH", "PATCH", "auditing.ratelimit.httpMethod.PATCH", 50))),
              new DictionaryDeclaration(
                  AuditingDictionaryCodes.REDIS_ENTRY_TYPE,
                  "Redis 数据类型",
                  "Redis 键值监控支持的数据结构类型",
                  79,
                  List.of(
                      item("STRING", "字符串 (String)", "auditing.redis.type.STRING", 10),
                      item("HASH", "哈希表 (Hash)", "auditing.redis.type.HASH", 20),
                      item("LIST", "列表 (List)", "auditing.redis.type.LIST", 30),
                      item("SET", "集合 (Set)", "auditing.redis.type.SET", 40),
                      item("ZSET", "有序集合 (ZSet)", "auditing.redis.type.ZSET", 50),
                      item("STREAM", "消息流 (Stream)", "auditing.redis.type.STREAM", 60),
                      item("UNKNOWN", "未知类型", "auditing.redis.type.UNKNOWN", 70)))));

  /** Public metadata constructor for module planning. */
  public AuditingDictionaries() {}

  @Override
  public DictionaryContribution declaration() {
    return DECLARATION;
  }

  private static DictionaryItemDeclaration item(
      final String value, final String name, final String i18nKey, final int sort) {
    return new DictionaryItemDeclaration(value, name, i18nKey, name, sort);
  }
}
