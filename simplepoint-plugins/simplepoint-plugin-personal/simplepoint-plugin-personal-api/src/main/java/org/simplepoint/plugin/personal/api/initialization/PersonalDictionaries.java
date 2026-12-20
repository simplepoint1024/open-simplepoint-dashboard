package org.simplepoint.plugin.personal.api.initialization;

import java.util.List;
import org.simplepoint.platform.dictionary.DictionaryContribution;
import org.simplepoint.platform.dictionary.DictionaryDeclaration;
import org.simplepoint.platform.dictionary.DictionaryDefinitions;
import org.simplepoint.platform.dictionary.DictionaryItemDeclaration;
import org.simplepoint.plugin.personal.api.constants.PersonalDictionaryCodes;

/** Authoritative domain dictionary metadata for the personal workspace module. */
public final class PersonalDictionaries implements DictionaryDefinitions {

  private static final DictionaryContribution DECLARATION =
      new DictionaryContribution(
          "personal",
          "personal-domain-dictionaries",
          "1",
          400,
          List.of(
              new DictionaryDeclaration(
                  PersonalDictionaryCodes.INBOX_SOURCE,
                  "个人消息来源",
                  "个人收件箱站内消息的业务触发来源",
                  170,
                  List.of(
                      item("NOTIFICATION", "系统通知", "personal.inbox.source.NOTIFICATION", 10),
                      item("WORKFLOW", "流程审批", "personal.inbox.source.WORKFLOW", 20),
                      item("ATTENDANCE", "考勤提醒", "personal.inbox.source.ATTENDANCE", 30),
                      item("MAIL", "企业邮件", "personal.inbox.source.MAIL", 40),
                      item("INVOICE", "发票提醒", "personal.inbox.source.INVOICE", 50),
                      item("SYSTEM", "平台系统", "personal.inbox.source.SYSTEM", 60)))));

  /** Public metadata constructor for module planning. */
  public PersonalDictionaries() {}

  @Override
  public DictionaryContribution declaration() {
    return DECLARATION;
  }

  private static DictionaryItemDeclaration item(
      final String value, final String name, final String i18nKey, final int sort) {
    return new DictionaryItemDeclaration(value, name, i18nKey, name, sort);
  }
}
