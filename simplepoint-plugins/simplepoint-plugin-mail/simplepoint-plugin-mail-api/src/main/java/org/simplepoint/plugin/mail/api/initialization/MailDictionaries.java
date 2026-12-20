package org.simplepoint.plugin.mail.api.initialization;

import java.util.List;
import org.simplepoint.platform.dictionary.DictionaryContribution;
import org.simplepoint.platform.dictionary.DictionaryDeclaration;
import org.simplepoint.platform.dictionary.DictionaryDefinitions;
import org.simplepoint.platform.dictionary.DictionaryItemDeclaration;
import org.simplepoint.plugin.mail.api.constants.MailDictionaryCodes;

/** Authoritative domain dictionary metadata for the enterprise mail module. */
public final class MailDictionaries implements DictionaryDefinitions {

  private static final DictionaryContribution DECLARATION =
      new DictionaryContribution(
          "mail",
          "mail-domain-dictionaries",
          "1",
          330,
          List.of(
              new DictionaryDeclaration(
                  MailDictionaryCodes.SCOPE_TYPE,
                  "邮件作用域",
                  "邮件模板与发送记录的归属作用域",
                  80,
                  List.of(
                      item("SYSTEM", "系统级", "mail.scope.SYSTEM", 10),
                      item("PLATFORM", "平台级", "mail.scope.PLATFORM", 20),
                      item("TENANT", "租户级", "mail.scope.TENANT", 30))),
              new DictionaryDeclaration(
                  MailDictionaryCodes.ACCOUNT_SECURITY_MODE,
                  "SMTP 加密方式",
                  "SMTP 邮件账号的传输层加密模式",
                  81,
                  List.of(
                      item("STARTTLS", "STARTTLS", "mail.securityMode.STARTTLS", 10),
                      item("SSL", "SSL/TLS", "mail.securityMode.SSL", 20),
                      item("NONE", "不加密", "mail.securityMode.NONE", 30))),
              new DictionaryDeclaration(
                  MailDictionaryCodes.ACCOUNT_TEST_STATUS,
                  "SMTP 连通测试状态",
                  "SMTP 邮件账号最近一次连通性测试结果",
                  82,
                  List.of(
                      item("SUCCESS", "成功", "mail.testStatus.SUCCESS", 10),
                      item("FAILED", "失败", "mail.testStatus.FAILED", 20))),
              new DictionaryDeclaration(
                  MailDictionaryCodes.TEMPLATE_CATEGORY,
                  "邮件模板分类",
                  "可复用邮件模板的业务场景分类",
                  83,
                  List.of(
                      item("AUTH", "认证登录", "mail.category.AUTH", 10),
                      item("SECURITY", "安全告警", "mail.category.SECURITY", 20),
                      item("NOTIFICATION", "消息通知", "mail.category.NOTIFICATION", 30),
                      item("WORKFLOW", "流程审批", "mail.category.WORKFLOW", 40),
                      item("CUSTOM", "自定义", "mail.category.CUSTOM", 50))),
              new DictionaryDeclaration(
                  MailDictionaryCodes.TEMPLATE_CONTENT_TYPE,
                  "邮件内容格式",
                  "邮件正文的 MIME 渲染格式",
                  84,
                  List.of(
                      item("HTML", "HTML 富文本", "mail.contentType.HTML", 10),
                      item("TEXT", "纯文本", "mail.contentType.TEXT", 20),
                      item("MULTIPART", "混合格式", "mail.contentType.MULTIPART", 30))),
              new DictionaryDeclaration(
                  MailDictionaryCodes.MESSAGE_STATUS,
                  "邮件投递状态",
                  "外发邮件记录的投递生命周期状态",
                  85,
                  List.of(
                      item("PENDING", "待发送", "mail.status.PENDING", 10),
                      item("SENDING", "发送中", "mail.status.SENDING", 20),
                      item("SENT", "已发送", "mail.status.SENT", 30),
                      item("FAILED", "发送失败", "mail.status.FAILED", 40),
                      item("CANCELLED", "已取消", "mail.status.CANCELLED", 50))),
              new DictionaryDeclaration(
                  MailDictionaryCodes.MESSAGE_SOURCE,
                  "邮件发送来源",
                  "外发邮件的触发来源类型",
                  86,
                  List.of(
                      item("SYSTEM", "系统触发", "mail.sendSource.SYSTEM", 10),
                      item("MANUAL", "手动发送", "mail.sendSource.MANUAL", 20)))));

  /** Public metadata constructor for module planning. */
  public MailDictionaries() {}

  @Override
  public DictionaryContribution declaration() {
    return DECLARATION;
  }

  private static DictionaryItemDeclaration item(
      final String value, final String name, final String i18nKey, final int sort) {
    return new DictionaryItemDeclaration(value, name, i18nKey, name, sort);
  }
}
