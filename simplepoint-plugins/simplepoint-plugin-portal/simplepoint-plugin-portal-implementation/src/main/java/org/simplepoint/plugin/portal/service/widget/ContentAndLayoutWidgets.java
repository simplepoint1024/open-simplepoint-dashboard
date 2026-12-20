package org.simplepoint.plugin.portal.service.widget;

import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.MAX_BANNER_SLIDES;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.MAX_FEATURED_DOCS;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.MAX_QUICK_LINKS;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.badConfig;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.isSafeUrl;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.stringValue;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.validateMarkdownMap;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.portal.api.PortalModels.AuthorityMatch;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;
import org.simplepoint.plugin.portal.api.declarative.PortalWidget;
import org.simplepoint.plugin.portal.api.declarative.PortalWidgetSpec;
import org.springframework.core.annotation.Order;

/**
 * Declarative {@link PortalWidget} specifications for content & layout blocks (tab aggregation
 * container, banner carousel, curated policy documents, Markdown announcements, quick link tiles,
 * and section headers).
 */
public final class ContentAndLayoutWidgets {

  private ContentAndLayoutWidgets() {}

  /** Config DTO for {@code layout.tabs}. */
  public static class TabContainerConfig {
    @Order(0)
    @Schema(title = "页签子组件列表(最多8个)")
    public List<Map<String, Object>> tabs = List.of();
  }

  /** Declarative spec for {@code layout.tabs}. Container child validation runs in contributor. */
  @PortalWidget(
      type = "layout.tabs",
      category = WidgetCategory.CONTENT,
      title = "多页签聚合容器",
      titleEn = "Tabbed Aggregation Container",
      description = "在单个卡片内通过多页签折叠聚合多个表单微列表、驾驶舱切片、审批或日程组件，显著提升首屏信息密度",
      descriptionEn =
          "Aggregates multiple widgets (form lists, analytics slices, approvals, agenda) inside one tabbed card",
      icon = "FolderOpenOutlined",
      order = 15,
      defaultSpan = 16,
      defaultMinHeight = 360,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.FULL,
      configurable = true,
      allowMultiple = true,
      scopes = {"SYSTEM", "PLATFORM", "TENANT", "PERSONAL"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      configClass = TabContainerConfig.class)
  public static final class TabContainerWidget implements PortalWidgetSpec<TabContainerConfig> {}

  /** Config DTO for {@code content.banner-carousel}. */
  public static class BannerCarouselConfig {
    @Order(0)
    @Schema(
        title = "轮播数据来源",
        allowableValues = {"CONTENT_NEWS", "CONTENT_MIXED", "STATIC"})
    public String sourceMode = "CONTENT_NEWS";

    @Order(1)
    @Schema(title = "动态资讯最大条数(1-10)", minimum = "1", maximum = "10")
    public int maxDynamicItems = 5;

    @Order(2)
    @Schema(title = "自动轮播秒数(0为关闭)", minimum = "0", maximum = "60")
    public int autoplaySeconds = 6;

    @Order(3)
    @Schema(title = "横幅高度(px)", minimum = "120", maximum = "480")
    public int height = 200;

    @Order(4)
    @Schema(title = "静态补充轮播列表(仅 STATIC / CONTENT_MIXED 模式生效)")
    public List<Map<String, Object>> slides = List.of();
  }

  /** Declarative spec for {@code content.banner-carousel}. */
  @PortalWidget(
      type = "content.banner-carousel",
      category = WidgetCategory.CONTENT,
      title = "企业图文轮播横幅",
      titleEn = "Enterprise Banner Carousel",
      description = "默认自动引用「新闻动态」轮播推荐与「通知公告」置顶横幅，也支持按需补充静态宣导图",
      descriptionEn =
          "Dynamically pulls featured items from Company News & Announcements with optional static slides",
      icon = "PictureOutlined",
      order = 16,
      defaultSpan = 24,
      defaultMinHeight = 210,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = true,
      scopes = {"SYSTEM", "PLATFORM", "TENANT", "PERSONAL"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      configClass = BannerCarouselConfig.class)
  public static final class BannerCarouselWidget
      implements PortalWidgetSpec<BannerCarouselConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final BannerCarouselConfig config) {
      validateSlides(instance.config());
    }

    @Override
    public void validateDraftSecurity(
        final PortalWidgetInstance instance, final BannerCarouselConfig config) {
      validateSlides(instance.config());
    }

    private static void validateSlides(final Map<String, Object> raw) {
      Object rawSlides = raw.get("slides");
      if (rawSlides == null) {
        return;
      }
      if (!(rawSlides instanceof List<?> list)) {
        throw badConfig(
            "PORTAL_BANNER_INVALID", "portal.error.bannerInvalid", "轮播横幅条目配置格式无效");
      }
      if (list.size() > MAX_BANNER_SLIDES) {
        throw badConfig(
            "PORTAL_BANNER_LIMIT", "portal.error.bannerLimit", "轮播横幅最多配置 10 张幻灯片");
      }
      for (Object entry : list) {
        if (!(entry instanceof Map<?, ?> slide)) {
          throw badConfig(
              "PORTAL_BANNER_INVALID", "portal.error.bannerInvalid", "轮播横幅条目格式无效");
        }
        String imageUrl = stringValue(slide.get("imageUrl"));
        if (imageUrl != null && !isSafeUrl(imageUrl)) {
          throw badConfig(
              "PORTAL_BANNER_UNSAFE_IMAGE",
              "portal.error.bannerUnsafeImage",
              "轮播图片地址仅支持对象存储站内路径或安全 http/https 链接");
        }
        String linkUrl = stringValue(slide.get("linkUrl"));
        if (linkUrl != null && !isSafeUrl(linkUrl)) {
          throw badConfig(
              "PORTAL_QUICK_LINKS_UNSAFE_URL",
              "portal.error.unsafeUrl",
              "跳转链接仅允许站内路由（/ 开头）或安全的 http/https 链接");
        }
      }
    }
  }

  /** Config DTO for {@code storage.featured-docs}. */
  public static class FeaturedDocsConfig {
    @Order(0)
    @Schema(title = "文档文件列表(最多20份)")
    public List<Map<String, Object>> items = List.of();
  }

  /** Declarative spec for {@code storage.featured-docs}. */
  @PortalWidget(
      type = "storage.featured-docs",
      category = WidgetCategory.CONTENT,
      title = "对象存储共享文件",
      titleEn = "Shared Storage Files",
      description = "引用统一对象存储中已上传的常用表单模板与共享文件并支持快捷下载（规章制度请直接使用「规章制度速查」组件）",
      descriptionEn =
          "References shared files and templates from platform object storage (use Policies widget for regulations)",
      icon = "FileProtectOutlined",
      order = 17,
      defaultSpan = 12,
      defaultMinHeight = 260,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = true,
      scopes = {"SYSTEM", "PLATFORM", "TENANT", "PERSONAL"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      requiredAuthorities = {
        "storage.objects.view",
        "storage.system.view",
        "storage.quotas.manage"
      },
      authorityMatch = AuthorityMatch.ANY,
      dataEndpoint = "/common/object-storage/objects",
      configClass = FeaturedDocsConfig.class)
  public static final class FeaturedDocsWidget implements PortalWidgetSpec<FeaturedDocsConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final FeaturedDocsConfig config) {
      validateDocs(instance.config(), true);
    }

    @Override
    public void validateDraftSecurity(
        final PortalWidgetInstance instance, final FeaturedDocsConfig config) {
      validateDocs(instance.config(), false);
    }

    private static void validateDocs(final Map<String, Object> raw, final boolean requireSource) {
      Object rawItems = raw.get("items");
      if (rawItems == null) {
        return;
      }
      if (!(rawItems instanceof List<?> list)) {
        throw badConfig(
            "PORTAL_DOCS_INVALID", "portal.error.docsInvalid", "制度文档列表配置格式无效");
      }
      if (list.size() > MAX_FEATURED_DOCS) {
        throw badConfig("PORTAL_DOCS_LIMIT", "portal.error.docsLimit", "制度文档组件最多配置 20 份文件");
      }
      for (Object entry : list) {
        if (!(entry instanceof Map<?, ?> doc)) {
          throw badConfig(
              "PORTAL_DOCS_INVALID", "portal.error.docsInvalid", "制度文档条目格式无效");
        }
        String objectId = stringValue(doc.get("objectId"));
        String url = stringValue(doc.get("url"));
        if (requireSource && objectId == null && url == null) {
          throw badConfig(
              "PORTAL_DOCS_SOURCE_REQUIRED",
              "portal.error.docsSourceRequired",
              "每份文档必须上传对象存储文件或配置安全链接");
        }
        if (url != null && !isSafeUrl(url)) {
          throw badConfig(
              "PORTAL_QUICK_LINKS_UNSAFE_URL",
              "portal.error.unsafeUrl",
              "文档链接仅允许站内路由（/ 开头）或安全的 http/https 链接");
        }
      }
    }
  }

  /** Config DTO for {@code content.markdown}. */
  public static class MarkdownConfig {
    @Order(0)
    @Schema(title = "Markdown 正文", maxLength = 8000)
    public String content = "";

    @Order(1)
    @Schema(
        title = "语义色板",
        allowableValues = {"PRIMARY", "INFO", "SUCCESS", "WARNING", "DANGER", "DEFAULT"})
    public String tone = "PRIMARY";
  }

  /** Declarative spec for {@code content.markdown}. */
  @PortalWidget(
      type = "content.markdown",
      category = WidgetCategory.CONTENT,
      title = "自定义 Markdown 卡片",
      titleEn = "Custom Markdown Card",
      description = "使用安全 GFM Markdown 编排运营指引、值班表或看板说明（正式企业公告请使用「企业通知公告」组件）",
      descriptionEn = "Renders sanitized GFM Markdown guides, runbooks, or schedules",
      icon = "FileTextOutlined",
      order = 18,
      defaultSpan = 12,
      defaultMinHeight = 200,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.FULL,
      configurable = true,
      allowMultiple = true,
      scopes = {"SYSTEM", "PLATFORM", "TENANT", "PERSONAL"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      configClass = MarkdownConfig.class)
  public static final class MarkdownWidget implements PortalWidgetSpec<MarkdownConfig> {
    @Override
    public void validateConfig(final PortalWidgetInstance instance, final MarkdownConfig config) {
      validateMarkdownMap(instance.config());
    }

    @Override
    public void validateDraftSecurity(
        final PortalWidgetInstance instance, final MarkdownConfig config) {
      validateMarkdownMap(instance.config());
    }
  }

  /** Config DTO for {@code platform.quick-links}. */
  public static class QuickLinksConfig {
    @Order(0)
    @Schema(title = "链接列表")
    public List<Map<String, Object>> items = List.of();
  }

  /** Declarative spec for {@code platform.quick-links}. */
  @PortalWidget(
      type = "platform.quick-links",
      category = WidgetCategory.CONTENT,
      title = "快捷链接卡片",
      titleEn = "Quick Link Tiles",
      description = "声明式配置站内功能入口或安全外部 HTTPS 制度/文档链接磁贴",
      descriptionEn = "Declarative shortcut tiles to internal routes or safe HTTPS destinations",
      icon = "LinkOutlined",
      order = 19,
      defaultSpan = 8,
      defaultMinHeight = 180,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = true,
      scopes = {"SYSTEM", "PLATFORM", "TENANT", "PERSONAL"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      configClass = QuickLinksConfig.class)
  public static final class QuickLinksWidget implements PortalWidgetSpec<QuickLinksConfig> {
    @Override
    public void validateConfig(final PortalWidgetInstance instance, final QuickLinksConfig config) {
      validateQuickLinks(instance.config());
    }

    @Override
    public void validateDraftSecurity(
        final PortalWidgetInstance instance, final QuickLinksConfig config) {
      validateQuickLinks(instance.config());
    }

    private static void validateQuickLinks(final Map<String, Object> raw) {
      Object rawItems = raw.get("items");
      if (rawItems == null) {
        return;
      }
      if (!(rawItems instanceof List<?> list)) {
        throw badConfig(
            "PORTAL_QUICK_LINKS_INVALID", "portal.error.quickLinksInvalid", "快捷链接配置格式无效");
      }
      if (list.size() > MAX_QUICK_LINKS) {
        throw badConfig(
            "PORTAL_QUICK_LINKS_LIMIT",
            "portal.error.quickLinksLimit",
            "快捷链接组件最多配置 16 个入口");
      }
      for (Object item : list) {
        if (!(item instanceof Map<?, ?> map)) {
          throw badConfig(
              "PORTAL_QUICK_LINKS_INVALID",
              "portal.error.quickLinksInvalid",
              "快捷链接条目格式无效");
        }
        String url = stringValue(map.get("url"));
        if (url == null || !isSafeUrl(url)) {
          throw badConfig(
              "PORTAL_QUICK_LINKS_UNSAFE_URL",
              "portal.error.unsafeUrl",
              "快捷链接仅允许站内路由（/ 开头）或安全的 http/https 链接");
        }
      }
    }
  }

  /** Config DTO for {@code platform.section}. */
  public static class SectionConfig {
    @Order(0)
    @Schema(
        title = "强调色板",
        allowableValues = {"PRIMARY", "INFO", "SUCCESS", "WARNING", "DANGER", "DEFAULT"})
    public String tone = "PRIMARY";
  }

  /** Declarative spec for {@code platform.section}. */
  @PortalWidget(
      type = "platform.section",
      category = WidgetCategory.CONTENT,
      title = "门户区块分组标题",
      titleEn = "Section Header Divider",
      description = "用于划分门户视觉区域，例如“经营指标”“日常协作”“业务台账”等",
      descriptionEn = "Visual section header dividing portal regions cleanly",
      icon = "BorderHorizontalOutlined",
      order = 20,
      defaultSpan = 24,
      defaultMinHeight = 56,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = true,
      scopes = {"SYSTEM", "PLATFORM", "TENANT", "PERSONAL"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      configClass = SectionConfig.class)
  public static final class SectionWidget implements PortalWidgetSpec<SectionConfig> {}
}
