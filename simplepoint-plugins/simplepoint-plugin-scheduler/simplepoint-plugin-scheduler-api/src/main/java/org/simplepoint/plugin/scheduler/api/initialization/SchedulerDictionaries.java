package org.simplepoint.plugin.scheduler.api.initialization;

import java.util.List;
import org.simplepoint.platform.dictionary.DictionaryContribution;
import org.simplepoint.platform.dictionary.DictionaryDeclaration;
import org.simplepoint.platform.dictionary.DictionaryDefinitions;
import org.simplepoint.platform.dictionary.DictionaryItemDeclaration;
import org.simplepoint.plugin.scheduler.api.constants.SchedulerDictionaryCodes;

/** Authoritative domain dictionary metadata for the unified scheduler module. */
public final class SchedulerDictionaries implements DictionaryDefinitions {

  private static final DictionaryContribution DECLARATION =
      new DictionaryContribution(
          "scheduler",
          "scheduler-domain-dictionaries",
          "1",
          380,
          List.of(
              new DictionaryDeclaration(
                  SchedulerDictionaryCodes.SCOPE,
                  "调度作用域",
                  "定时任务的归属作用域层级",
                  140,
                  List.of(
                      item("PLATFORM", "平台级", "scheduler.scope.PLATFORM", 10),
                      item("TENANT", "租户级", "scheduler.scope.TENANT", 20))),
              new DictionaryDeclaration(
                  SchedulerDictionaryCodes.HANDLER_TYPE,
                  "任务处理器类型",
                  "定时任务绑定的执行器类别",
                  141,
                  List.of(
                      item(
                          "APP_FORM_CALLBACK",
                          "低代码表单回调",
                          "scheduler.handler.APP_FORM_CALLBACK",
                          10),
                      item(
                          "NOTIFICATION_DISPATCH",
                          "通知定时派发",
                          "scheduler.handler.NOTIFICATION_DISPATCH",
                          20),
                      item(
                          "PLATFORM_BUILTIN",
                          "平台内置维护",
                          "scheduler.handler.PLATFORM_BUILTIN",
                          30),
                      item(
                          "INVOICE_RED_FLUSH_PATROL",
                          "发票红冲作废巡检",
                          "scheduler.handler.INVOICE_RED_FLUSH_PATROL",
                          40),
                      item(
                          "CONTENT_LIFECYCLE",
                          "企业内容生命周期",
                          "scheduler.handler.CONTENT_LIFECYCLE",
                          50))),
              new DictionaryDeclaration(
                  SchedulerDictionaryCodes.JOB_STATUS,
                  "定时任务状态",
                  "定时任务定义的生命周期状态",
                  142,
                  List.of(
                      item("ACTIVE", "运行中", "scheduler.jobStatus.ACTIVE", 10),
                      item("PAUSED", "已暂停", "scheduler.jobStatus.PAUSED", 20),
                      item("COMPLETED", "已完成", "scheduler.jobStatus.COMPLETED", 30),
                      item("CANCELLED", "已取消", "scheduler.jobStatus.CANCELLED", 40),
                      item("CIRCUIT_OPEN", "已熔断", "scheduler.jobStatus.CIRCUIT_OPEN", 50))),
              new DictionaryDeclaration(
                  SchedulerDictionaryCodes.EXECUTION_STATUS,
                  "任务执行状态",
                  "定时任务单次执行记录的状态",
                  143,
                  List.of(
                      item("RUNNING", "执行中", "scheduler.execStatus.RUNNING", 10),
                      item("SUCCEEDED", "成功", "scheduler.execStatus.SUCCEEDED", 20),
                      item("FAILED", "失败", "scheduler.execStatus.FAILED", 30),
                      item("SKIPPED", "已跳过", "scheduler.execStatus.SKIPPED", 40),
                      item("RETRYING", "重试中", "scheduler.execStatus.RETRYING", 50))),
              new DictionaryDeclaration(
                  SchedulerDictionaryCodes.TRIGGER_TYPE,
                  "任务触发方式",
                  "定时任务执行的触发来源",
                  144,
                  List.of(
                      item("SCHEDULED", "定时调度", "scheduler.triggerType.SCHEDULED", 10),
                      item("MANUAL", "手动触发", "scheduler.triggerType.MANUAL", 20))),
              new DictionaryDeclaration(
                  SchedulerDictionaryCodes.SOURCE_MODULE,
                  "任务来源模块",
                  "定时任务所属的业务模块标识",
                  145,
                  List.of(
                      item("scheduler", "统一调度", "scheduler.sourceModule.scheduler", 10),
                      item("notification", "系统通知", "scheduler.sourceModule.notification", 20),
                      item("app-form", "应用表单", "scheduler.sourceModule.app-form", 30),
                      item("invoice", "企业发票", "scheduler.sourceModule.invoice", 40),
                      item("attendance", "考勤管理", "scheduler.sourceModule.attendance", 50),
                      item("mail", "企业邮件", "scheduler.sourceModule.mail", 60),
                      item("dna", "数据底座", "scheduler.sourceModule.dna", 70),
                      item("system", "系统维护", "scheduler.sourceModule.system", 80),
                      item("content", "企业内容中心", "scheduler.sourceModule.content", 90)))));

  /** Public metadata constructor for module planning. */
  public SchedulerDictionaries() {}

  @Override
  public DictionaryContribution declaration() {
    return DECLARATION;
  }

  private static DictionaryItemDeclaration item(
      final String value, final String name, final String i18nKey, final int sort) {
    return new DictionaryItemDeclaration(value, name, i18nKey, name, sort);
  }
}
