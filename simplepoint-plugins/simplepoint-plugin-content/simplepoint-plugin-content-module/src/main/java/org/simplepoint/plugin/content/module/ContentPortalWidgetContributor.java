package org.simplepoint.plugin.content.module;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.media.Schema;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.plugin.portal.api.PortalException;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;
import org.simplepoint.plugin.portal.api.declarative.AnnotatedPortalWidgetContributor;
import org.simplepoint.plugin.portal.api.declarative.ModulePortalWidgets;
import org.simplepoint.plugin.portal.api.declarative.PortalWidget;
import org.simplepoint.plugin.portal.api.declarative.PortalWidgetSpec;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Declaratively registers the Enterprise Content Center portal widgets:
 * {@code content.announcements}, {@code content.policies}, and {@code content.news-feed}.
 */
@Component
@ModulePortalWidgets({
  ContentPortalWidgetContributor.AnnouncementsWidget.class,
  ContentPortalWidgetContributor.PoliciesWidget.class,
  ContentPortalWidgetContributor.NewsFeedWidget.class
})
public class ContentPortalWidgetContributor extends AnnotatedPortalWidgetContributor {

  public static final String WIDGET_ANNOUNCEMENTS = "content.announcements";
  public static final String WIDGET_POLICIES = "content.policies";
  public static final String WIDGET_NEWS_FEED = "content.news-feed";

  /** Creates the widget contributor with default schema generator and object mapper settings. */
  public ContentPortalWidgetContributor() {
    super();
  }

  /** Creates the widget contributor using Spring-provided schema generator and object mapper beans. */
  @Autowired
  public ContentPortalWidgetContributor(
      final ObjectProvider<JsonSchemaGenerator> schemaGeneratorProvider,
      final ObjectProvider<ObjectMapper> objectMapperProvider) {
    super(
        schemaGeneratorProvider == null ? null : schemaGeneratorProvider.getIfAvailable(),
        objectMapperProvider == null ? null : objectMapperProvider.getIfAvailable());
  }

  /** Config DTO for {@code content.announcements}. */
  public static class AnnouncementsConfig {
    @Order(0)
    @Schema(title = "展示条数(1-15)", minimum = "1", maximum = "15")
    public int limit = 6;

    @Order(1)
    @Schema(
        title = "按分类筛选",
        allowableValues = {"ALL", "GENERAL", "URGENT", "HR", "FINANCE", "IT", "ADMIN"})
    public String category = "ALL";

    @Order(2)
    @Schema(title = "仅展示待我签收")
    public boolean unackedOnly = false;
  }

  /** Portal widget specification for displaying company announcements. */
  @PortalWidget(
      type = WIDGET_ANNOUNCEMENTS,
      version = "1",
      category = WidgetCategory.CONTENT,
      title = "企业通知公告",
      titleEn = "Company Announcements",
      description = "实时展示已发布的置顶与最新通知公告，高亮未签收必读公告并支持一键阅读签收",
      descriptionEn =
          "Displays pinned and latest company announcements with mandatory acknowledgement badges",
      icon = "NotificationOutlined",
      order = 12,
      defaultSpan = 12,
      defaultMinHeight = 300,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.FULL,
      configurable = true,
      allowMultiple = true,
      scopes = {"PLATFORM", "TENANT"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      requiredAuthorities = {"content.announcements.view"},
      dataEndpoint = "/common/content/portal-feed/announcements",
      configClass = AnnouncementsConfig.class)
  public static final class AnnouncementsWidget implements PortalWidgetSpec<AnnouncementsConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final AnnouncementsConfig config) {
      validateBoundedLimit(instance.config().get("limit"), 1, 15, "通知公告展示条数须在 1 到 15 之间");
    }
  }

  /** Config DTO for {@code content.policies}. */
  public static class PoliciesConfig {
    @Order(0)
    @Schema(title = "展示条数(1-15)", minimum = "1", maximum = "15")
    public int limit = 6;

    @Order(1)
    @Schema(
        title = "按制度领域筛选",
        allowableValues = {"ALL", "HR", "FINANCE", "IT_SECURITY", "COMPLIANCE", "ADMIN", "OPERATIONS"})
    public String category = "ALL";

    @Order(2)
    @Schema(title = "仅展示待签收制度")
    public boolean unackedOnly = false;
  }

  /** Portal widget specification for quick lookup of effective company policies. */
  @PortalWidget(
      type = WIDGET_POLICIES,
      version = "1",
      category = WidgetCategory.CONTENT,
      title = "规章制度速查",
      titleEn = "Policies & Regulations",
      description = "聚合现行有效规章制度、版本号与生效日期，支持在线查阅、合规签收与 AI 制度问答联动",
      descriptionEn =
          "Quick lookup of effective company policies with version badges, acknowledgement, and AI Q&A",
      icon = "BookOutlined",
      order = 13,
      defaultSpan = 12,
      defaultMinHeight = 300,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.FULL,
      configurable = true,
      allowMultiple = true,
      scopes = {"PLATFORM", "TENANT"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      requiredAuthorities = {"content.policies.view"},
      dataEndpoint = "/common/content/portal-feed/policies",
      configClass = PoliciesConfig.class)
  public static final class PoliciesWidget implements PortalWidgetSpec<PoliciesConfig> {
    @Override
    public void validateConfig(final PortalWidgetInstance instance, final PoliciesConfig config) {
      validateBoundedLimit(instance.config().get("limit"), 1, 15, "规章制度展示条数须在 1 到 15 之间");
    }
  }

  /** Config DTO for {@code content.news-feed}. */
  public static class NewsFeedConfig {
    @Order(0)
    @Schema(title = "展示条数(1-12)", minimum = "1", maximum = "12")
    public int limit = 5;

    @Order(1)
    @Schema(
        title = "按新闻栏目筛选",
        allowableValues = {"ALL", "COMPANY", "PRODUCT", "CULTURE", "HONOR", "EVENT", "INDUSTRY"})
    public String channel = "ALL";

    @Order(2)
    @Schema(title = "仅展示头条新闻")
    public boolean headlineOnly = false;
  }

  /** Portal widget specification for rendering the enterprise news card feed. */
  @PortalWidget(
      type = WIDGET_NEWS_FEED,
      version = "1",
      category = WidgetCategory.CONTENT,
      title = "企业新闻动态",
      titleEn = "Company News Feed",
      description = "展示公司要闻、产品进展与团队文化图文资讯，支持点赞互动与跳转正文阅读",
      descriptionEn =
          "Enterprise news card feed displaying headlines, covers, summaries, and view/like counters",
      icon = "ReadOutlined",
      order = 14,
      defaultSpan = 12,
      defaultMinHeight = 320,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.FULL,
      configurable = true,
      allowMultiple = true,
      scopes = {"PLATFORM", "TENANT"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      requiredAuthorities = {"content.news.view"},
      dataEndpoint = "/common/content/portal-feed/news",
      configClass = NewsFeedConfig.class)
  public static final class NewsFeedWidget implements PortalWidgetSpec<NewsFeedConfig> {
    @Override
    public void validateConfig(final PortalWidgetInstance instance, final NewsFeedConfig config) {
      validateBoundedLimit(instance.config().get("limit"), 1, 12, "新闻动态展示条数须在 1 到 12 之间");
    }
  }

  private static void validateBoundedLimit(
      final Object raw, final int min, final int max, final String message) {
    if (raw instanceof Number num) {
      int value = num.intValue();
      if (value < min || value > max) {
        throw new PortalException(
            400, "PORTAL_WIDGET_INVALID_LIMIT", "portal.error.widgetInvalidLimit", message);
      }
    }
  }
}
