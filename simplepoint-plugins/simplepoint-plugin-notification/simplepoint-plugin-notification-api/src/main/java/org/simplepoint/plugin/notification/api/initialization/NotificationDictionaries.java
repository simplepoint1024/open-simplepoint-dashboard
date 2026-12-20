package org.simplepoint.plugin.notification.api.initialization;

import java.util.List;
import org.simplepoint.platform.dictionary.DictionaryContribution;
import org.simplepoint.platform.dictionary.DictionaryDeclaration;
import org.simplepoint.platform.dictionary.DictionaryDefinitions;
import org.simplepoint.platform.dictionary.DictionaryItemDeclaration;
import org.simplepoint.plugin.notification.api.constants.NotificationDictionaryCodes;

/** Authoritative domain dictionary metadata; independent of identity persistence and hosting. */
public final class NotificationDictionaries implements DictionaryDefinitions {
  private static final DictionaryContribution DECLARATION =
      new DictionaryContribution(
          "notification",
          "system-notification-dictionaries",
          "2",
          310,
          List.of(
              new DictionaryDeclaration(
                  NotificationDictionaryCodes.CATEGORY,
                  "通知分类",
                  "系统通知的业务内容分类",
                  60,
                  List.of(
                      new DictionaryItemDeclaration(
                          "ANNOUNCEMENT",
                          "公告",
                          "notifications.category.ANNOUNCEMENT",
                          "通知分类：公告",
                          10),
                      new DictionaryItemDeclaration(
                          "SYSTEM", "系统", "notifications.category.SYSTEM", "通知分类：系统", 20),
                      new DictionaryItemDeclaration(
                          "MAINTENANCE", "维护", "notifications.category.MAINTENANCE", "通知分类：维护", 30),
                      new DictionaryItemDeclaration(
                          "SECURITY", "安全", "notifications.category.SECURITY", "通知分类：安全", 40))),
              new DictionaryDeclaration(
                  NotificationDictionaryCodes.PRIORITY,
                  "通知优先级",
                  "系统通知的展示与处理优先级",
                  61,
                  List.of(
                      new DictionaryItemDeclaration(
                          "LOW", "低", "notifications.priority.LOW", "通知优先级：低", 10),
                      new DictionaryItemDeclaration(
                          "NORMAL", "普通", "notifications.priority.NORMAL", "通知优先级：普通", 20),
                      new DictionaryItemDeclaration(
                          "HIGH", "高", "notifications.priority.HIGH", "通知优先级：高", 30),
                      new DictionaryItemDeclaration(
                          "URGENT", "紧急", "notifications.priority.URGENT", "通知优先级：紧急", 40))),
              new DictionaryDeclaration(
                  NotificationDictionaryCodes.AUDIENCE_TYPE,
                  "通知目标类型",
                  "系统通知的目标用户选择方式",
                  62,
                  List.of(
                      new DictionaryItemDeclaration(
                          "ALL", "全部用户", "notifications.audience.ALL", "通知目标类型：全部用户", 10),
                      new DictionaryItemDeclaration(
                          "PLATFORM",
                          "平台工作区",
                          "notifications.audience.PLATFORM",
                          "通知目标类型：平台工作区",
                          20),
                      new DictionaryItemDeclaration(
                          "TENANT", "指定租户", "notifications.audience.TENANT", "通知目标类型：指定租户", 30),
                      new DictionaryItemDeclaration(
                          "USER", "指定用户", "notifications.audience.USER", "通知目标类型：指定用户", 40))),
              new DictionaryDeclaration(
                  NotificationDictionaryCodes.STATUS,
                  "通知状态",
                  "系统通知的生命周期状态",
                  63,
                  List.of(
                      new DictionaryItemDeclaration(
                          "DRAFT", "草稿", "notifications.status.DRAFT", "通知状态：草稿", 10),
                      new DictionaryItemDeclaration(
                          "PUBLISHED", "已发布", "notifications.status.PUBLISHED", "通知状态：已发布", 20),
                      new DictionaryItemDeclaration(
                          "REVOKED", "已撤回", "notifications.status.REVOKED", "通知状态：已撤回", 30))),
              new DictionaryDeclaration(
                  NotificationDictionaryCodes.MOBILE_PLATFORM,
                  "移动推送平台",
                  "移动推送设备的终端系统平台",
                  64,
                  List.of(
                      new DictionaryItemDeclaration(
                          "ANDROID", "Android", "notifications.mobile.platform.ANDROID", "Android", 10),
                      new DictionaryItemDeclaration(
                          "IOS", "iOS", "notifications.mobile.platform.IOS", "iOS", 20))),
              new DictionaryDeclaration(
                  NotificationDictionaryCodes.MOBILE_CHANNEL,
                  "移动推送通道",
                  "移动推送设备的消息投递通道",
                  65,
                  List.of(
                      new DictionaryItemDeclaration(
                          "APNS", "Apple APNs", "notifications.mobile.channel.APNS", "Apple APNs", 10),
                      new DictionaryItemDeclaration(
                          "FCM", "Firebase FCM", "notifications.mobile.channel.FCM", "Firebase FCM", 20),
                      new DictionaryItemDeclaration(
                          "HMS", "华为 HMS", "notifications.mobile.channel.HMS", "华为 HMS", 30),
                      new DictionaryItemDeclaration(
                          "XIAOMI", "小米推送", "notifications.mobile.channel.XIAOMI", "小米推送", 40),
                      new DictionaryItemDeclaration(
                          "OPPO", "OPPO 推送", "notifications.mobile.channel.OPPO", "OPPO 推送", 50),
                      new DictionaryItemDeclaration(
                          "VIVO", "vivo 推送", "notifications.mobile.channel.VIVO", "vivo 推送", 60),
                      new DictionaryItemDeclaration(
                          "HONOR", "荣耀推送", "notifications.mobile.channel.HONOR", "荣耀推送", 70),
                      new DictionaryItemDeclaration(
                          "SSE", "站内 SSE", "notifications.mobile.channel.SSE", "站内 SSE", 80))),
              new DictionaryDeclaration(
                  NotificationDictionaryCodes.MOBILE_OUTBOX_STATUS,
                  "推送队列状态",
                  "移动推送出站队列记录的投递状态",
                  66,
                  List.of(
                      new DictionaryItemDeclaration(
                          "PENDING", "待发送", "notifications.mobile.outbox.status.PENDING", "待发送", 10),
                      new DictionaryItemDeclaration(
                          "RETRY", "待重试", "notifications.mobile.outbox.status.RETRY", "待重试", 20),
                      new DictionaryItemDeclaration(
                          "SENT", "已发送", "notifications.mobile.outbox.status.SENT", "已发送", 30),
                      new DictionaryItemDeclaration(
                          "DEAD", "死信失败", "notifications.mobile.outbox.status.DEAD", "死信失败", 40))),
              new DictionaryDeclaration(
                  NotificationDictionaryCodes.MOBILE_OUTBOX_SOURCE,
                  "推送消息来源",
                  "移动推送出站队列的业务触发来源",
                  67,
                  List.of(
                      new DictionaryItemDeclaration(
                          "NOTIFICATION",
                          "系统通知",
                          "notifications.mobile.outbox.source.NOTIFICATION",
                          "系统通知",
                          10),
                      new DictionaryItemDeclaration(
                          "WORKFLOW",
                          "流程审批",
                          "notifications.mobile.outbox.source.WORKFLOW",
                          "流程审批",
                          20),
                      new DictionaryItemDeclaration(
                          "ATTENDANCE",
                          "考勤打卡",
                          "notifications.mobile.outbox.source.ATTENDANCE",
                          "考勤打卡",
                          30),
                      new DictionaryItemDeclaration(
                          "MAIL", "企业邮件", "notifications.mobile.outbox.source.MAIL", "企业邮件", 40),
                      new DictionaryItemDeclaration(
                          "INVOICE",
                          "发票管理",
                          "notifications.mobile.outbox.source.INVOICE",
                          "发票管理",
                          50),
                      new DictionaryItemDeclaration(
                          "SYSTEM",
                          "平台系统",
                          "notifications.mobile.outbox.source.SYSTEM",
                          "平台系统",
                          60)))));

  /** Public metadata constructor for module planning. */
  public NotificationDictionaries() {}

  @Override
  public DictionaryContribution declaration() {
    return DECLARATION;
  }
}
