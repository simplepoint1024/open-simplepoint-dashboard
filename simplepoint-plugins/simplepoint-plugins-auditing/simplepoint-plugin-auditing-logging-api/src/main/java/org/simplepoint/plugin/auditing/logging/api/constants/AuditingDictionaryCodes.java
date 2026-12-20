package org.simplepoint.plugin.auditing.logging.api.constants;

/** Dictionary codes owned by the auditing and monitoring domain. */
public final class AuditingDictionaryCodes {

  public static final String ERROR_LEVEL = "auditing.error.level";
  public static final String LOGIN_TYPE = "auditing.login.type";
  public static final String LOGIN_STATUS = "auditing.login.status";
  public static final String GRANT_CHANGE_TYPE = "auditing.grant.changeType";
  public static final String GRANT_ACTION = "auditing.grant.action";
  public static final String GRANT_SUBJECT_TYPE = "auditing.grant.subjectType";
  public static final String GRANT_TARGET_TYPE = "auditing.grant.targetType";
  public static final String RATE_LIMIT_KEY_STRATEGY = "auditing.ratelimit.keyStrategy";
  public static final String RATE_LIMIT_HTTP_METHOD = "auditing.ratelimit.httpMethod";
  public static final String REDIS_ENTRY_TYPE = "auditing.redis.type";

  private AuditingDictionaryCodes() {}
}
