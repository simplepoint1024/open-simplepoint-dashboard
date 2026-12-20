package org.simplepoint.plugin.content.api.initialization;

import java.util.List;
import org.simplepoint.platform.dictionary.DictionaryContribution;
import org.simplepoint.platform.dictionary.DictionaryDeclaration;
import org.simplepoint.platform.dictionary.DictionaryDefinitions;
import org.simplepoint.platform.dictionary.DictionaryItemDeclaration;
import org.simplepoint.plugin.content.api.constants.ContentDictionaryCodes;

/** Authoritative domain dictionaries for Announcements, Policies, and Company News. */
public final class ContentDictionaries implements DictionaryDefinitions {

  private static final DictionaryContribution DECLARATION =
      new DictionaryContribution(
          "content",
          "content-domain-dictionaries",
          "1",
          345,
          List.of(
              new DictionaryDeclaration(
                  ContentDictionaryCodes.ANNOUNCEMENT_CATEGORY,
                  "公告分类",
                  "企业通知公告的业务分类",
                  110,
                  List.of(
                      item("GENERAL", "综合通告", "content.announcementCategory.GENERAL", 10),
                      item("URGENT", "紧急通知", "content.announcementCategory.URGENT", 20),
                      item("HR", "人事任免", "content.announcementCategory.HR", 30),
                      item("FINANCE", "财务通知", "content.announcementCategory.FINANCE", 40),
                      item("IT", "IT 与安全", "content.announcementCategory.IT", 50),
                      item("ADMIN", "行政办公", "content.announcementCategory.ADMIN", 60))),
              new DictionaryDeclaration(
                  ContentDictionaryCodes.PRIORITY,
                  "重要程度",
                  "公告与内容的优先级标识",
                  111,
                  List.of(
                      item("LOW", "普通", "content.priority.LOW", 10),
                      item("NORMAL", "标准", "content.priority.NORMAL", 20),
                      item("HIGH", "重要", "content.priority.HIGH", 30),
                      item("URGENT", "紧急", "content.priority.URGENT", 40))),
              new DictionaryDeclaration(
                  ContentDictionaryCodes.PUBLISH_STATUS,
                  "内容发布状态",
                  "通知公告与新闻动态的发布生命周期状态",
                  112,
                  List.of(
                      item("DRAFT", "草稿", "content.publishStatus.DRAFT", 10),
                      item("IN_APPROVAL", "审批中", "content.publishStatus.IN_APPROVAL", 20),
                      item("SCHEDULED", "定时待发", "content.publishStatus.SCHEDULED", 30),
                      item("PUBLISHED", "已发布", "content.publishStatus.PUBLISHED", 40),
                      item("ARCHIVED", "已归档", "content.publishStatus.ARCHIVED", 50))),
              new DictionaryDeclaration(
                  ContentDictionaryCodes.AUDIENCE_TYPE,
                  "受众范围",
                  "内容分发与阅读可见受众类型",
                  113,
                  List.of(
                      item("ALL", "全体成员", "content.audienceType.ALL", 10),
                      item("DEPARTMENT", "指定部门", "content.audienceType.DEPARTMENT", 20),
                      item("ROLE", "指定角色", "content.audienceType.ROLE", 30),
                      item("USER", "指定人员", "content.audienceType.USER", 40))),
              new DictionaryDeclaration(
                  ContentDictionaryCodes.POLICY_CATEGORY,
                  "制度分类",
                  "企业规章制度的归口管理领域",
                  114,
                  List.of(
                      item("HR", "人事薪酬", "content.policyCategory.HR", 10),
                      item("FINANCE", "财务报销", "content.policyCategory.FINANCE", 20),
                      item("IT_SECURITY", "信息安全", "content.policyCategory.IT_SECURITY", 30),
                      item("COMPLIANCE", "法务合规", "content.policyCategory.COMPLIANCE", 40),
                      item("ADMIN", "行政资产", "content.policyCategory.ADMIN", 50),
                      item("OPERATIONS", "运营规范", "content.policyCategory.OPERATIONS", 60))),
              new DictionaryDeclaration(
                  ContentDictionaryCodes.POLICY_STATUS,
                  "制度生效状态",
                  "规章制度的版本生命周期状态",
                  115,
                  List.of(
                      item("DRAFT", "草稿", "content.policyStatus.DRAFT", 10),
                      item("IN_APPROVAL", "审批中", "content.policyStatus.IN_APPROVAL", 20),
                      item("EFFECTIVE", "现行有效", "content.policyStatus.EFFECTIVE", 30),
                      item("SUPERSEDED", "已修订替代", "content.policyStatus.SUPERSEDED", 40),
                      item("REPEALED", "已废止", "content.policyStatus.REPEALED", 50))),
              new DictionaryDeclaration(
                  ContentDictionaryCodes.KNOWLEDGE_SYNC_STATUS,
                  "AI 知识库同步状态",
                  "规章制度向企业 AI 知识库自动同步的索引状态",
                  116,
                  List.of(
                      item("NOT_SYNCED", "未同步", "content.knowledgeSync.NOT_SYNCED", 10),
                      item("SYNCED", "已入库", "content.knowledgeSync.SYNCED", 20),
                      item("FAILED", "同步失败", "content.knowledgeSync.FAILED", 30),
                      item("REMOVED", "已下架", "content.knowledgeSync.REMOVED", 40))),
              new DictionaryDeclaration(
                  ContentDictionaryCodes.NEWS_CHANNEL,
                  "新闻栏目",
                  "企业新闻动态的内容频道分类",
                  117,
                  List.of(
                      item("COMPANY", "公司要闻", "content.newsChannel.COMPANY", 10),
                      item("PRODUCT", "产品进展", "content.newsChannel.PRODUCT", 20),
                      item("CULTURE", "团队文化", "content.newsChannel.CULTURE", 30),
                      item("HONOR", "荣誉喜报", "content.newsChannel.HONOR", 40),
                      item("EVENT", "活动预告", "content.newsChannel.EVENT", 50),
                      item("INDUSTRY", "行业洞察", "content.newsChannel.INDUSTRY", 60)))));

  @Override
  public DictionaryContribution declaration() {
    return DECLARATION;
  }

  private static DictionaryItemDeclaration item(
      final String value, final String name, final String i18nKey, final int sort) {
    return new DictionaryItemDeclaration(value, name, i18nKey, null, sort);
  }
}
