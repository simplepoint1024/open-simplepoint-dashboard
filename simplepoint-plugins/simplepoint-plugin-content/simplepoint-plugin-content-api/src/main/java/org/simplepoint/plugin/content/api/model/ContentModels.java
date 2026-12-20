package org.simplepoint.plugin.content.api.model;

import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.api.schema.DictionaryField;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.constants.PublicButtonKeys;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.simplepoint.plugin.content.api.constants.ContentDictionaryCodes;
import org.springframework.core.annotation.Order;

/** Request commands, views, and table schema DTOs for Announcements, Policies, and News. */
public final class ContentModels {

  private ContentModels() {}

  /** Paged response envelope aligning with DataTable/SimpleTable pagination contracts. */
  public record ContentPageView<T>(
      List<T> content, int number, int size, long totalElements, int totalPages) {}

  /** Capability snapshot for content pages. */
  public record ContentCapabilitiesView(
      String scopeType,
      @Nullable String tenantId,
      boolean canCreate,
      boolean canEdit,
      boolean canPublish,
      boolean canManage,
      boolean canDelete,
      boolean canAcknowledge,
      boolean canComment) {}

  /** Attachment metadata descriptor stored as JSON array. */
  public record ContentAttachmentItem(
      String fileName,
      String url,
      @Nullable String storageObjectId,
      @Nullable String mimeType,
      @Nullable Long fileSize) {}

  // ==================== 1. Announcements ====================

  /** Command to create or update an announcement draft or record. */
  public record AnnouncementSaveCommand(
      @Nullable String code,
      String title,
      @Nullable Map<String, Object> titleLocalization,
      @Nullable String summary,
      String contentMarkdown,
      @Nullable String category,
      @Nullable String priority,
      @Nullable Boolean pinned,
      @Nullable Boolean popupOnLogin,
      @Nullable Boolean requireAck,
      @Nullable String audienceType,
      @Nullable List<String> audienceIds,
      @Nullable List<ContentAttachmentItem> attachments,
      @Nullable String workflowDefinitionKey,
      @Nullable Instant publishAt,
      @Nullable Instant expireAt) {}

  /** Optional acknowledgement note submitted by a reader. */
  public record AcknowledgeCommand(@Nullable String remark) {}

  /** Announcement view & table schema projection (no raw user/dept IDs exposed). */
  @ButtonDeclarations({
    @ButtonDeclaration(
        title = PublicButtonKeys.ADD_TITLE,
        key = PublicButtonKeys.ADD_KEY,
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = 0,
        authority = "content.announcements.create"),
    @ButtonDeclaration(
        title = "i18n:content.button.read",
        key = "read",
        icon = "EyeOutlined",
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "content.announcements.view"),
    @ButtonDeclaration(
        title = PublicButtonKeys.EDIT_TITLE,
        key = PublicButtonKeys.EDIT_KEY,
        color = "orange",
        icon = Icons.EDIT,
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "content.announcements.edit"),
    @ButtonDeclaration(
        title = "i18n:content.button.publish",
        key = "publish",
        color = "green",
        icon = "SendOutlined",
        sort = 3,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "content.announcements.publish"),
    @ButtonDeclaration(
        title = "i18n:content.button.receipts",
        key = "receipts",
        icon = "AuditOutlined",
        sort = 4,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "content.announcements.manage"),
    @ButtonDeclaration(
        title = "i18n:content.button.archive",
        key = "archive",
        icon = "InboxOutlined",
        sort = 5,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "content.announcements.manage"),
    @ButtonDeclaration(
        title = PublicButtonKeys.DELETE_TITLE,
        key = PublicButtonKeys.DELETE_KEY,
        color = "danger",
        icon = Icons.MINUS_CIRCLE,
        sort = 6,
        argumentMinSize = 1,
        argumentMaxSize = 10,
        danger = true,
        authority = "content.announcements.delete")
  })
  @TableQuery(
      value = {
        @QueryField("code"),
        @QueryField("title"),
        @QueryField("category"),
        @QueryField("priority"),
        @QueryField("status"),
        @QueryField("audienceType"),
        @QueryField("pinned"),
        @QueryField("requireAck"),
        @QueryField("publishAt"),
        @QueryField("createdAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  @Schema(title = "i18n:content.announcements.entity.title")
  public record AnnouncementView(
      @Schema(hidden = true) String id,
      @Schema(hidden = true) String scopeType,
      @Schema(hidden = true) @Nullable String tenantId,
      @Order(0)
          @Schema(
              title = "i18n:content.field.code",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String code,
      @Order(1)
          @Schema(
              title = "i18n:content.field.title",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String title,
      @Schema(hidden = true) @Nullable Map<String, Object> titleLocalization,
      @Schema(hidden = true) @Nullable String summary,
      @Schema(hidden = true) String contentMarkdown,
      @Order(2)
          @DictionaryField(ContentDictionaryCodes.ANNOUNCEMENT_CATEGORY)
          @Schema(
              title = "i18n:content.field.category",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String category,
      @Order(3)
          @DictionaryField(ContentDictionaryCodes.PRIORITY)
          @Schema(
              title = "i18n:content.field.priority",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String priority,
      @Order(4)
          @DictionaryField(ContentDictionaryCodes.PUBLISH_STATUS)
          @Schema(
              title = "i18n:content.field.status",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String status,
      @Order(5)
          @DictionaryField(ContentDictionaryCodes.AUDIENCE_TYPE)
          @Schema(
              title = "i18n:content.field.audienceType",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String audienceType,
      @Schema(hidden = true) List<String> audienceIds,
      @Order(6)
          @Schema(
              title = "i18n:content.field.pinned",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean pinned,
      @Schema(hidden = true) boolean popupOnLogin,
      @Order(7)
          @Schema(
              title = "i18n:content.field.requireAck",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean requireAck,
      @Order(8)
          @Schema(
              title = "i18n:content.field.ackProgress",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String ackProgressLabel,
      @Schema(hidden = true) List<ContentAttachmentItem> attachments,
      @Schema(hidden = true) @Nullable String workflowDefinitionKey,
      @Schema(hidden = true) @Nullable String workflowInstanceId,
      @Order(9)
          @Schema(
              title = "i18n:content.field.publishedByName",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable String publishedByName,
      @Order(10)
          @Schema(
              title = "i18n:content.field.publishAt",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable Instant publishAt,
      @Schema(hidden = true) @Nullable Instant expireAt,
      @Schema(hidden = true) long viewCount,
      @Schema(hidden = true) long readCount,
      @Schema(hidden = true) long ackCount,
      @Schema(hidden = true) long targetUserCount,
      @Schema(hidden = true) boolean currentUserRead,
      @Schema(hidden = true) boolean currentUserAcknowledged,
      @Schema(hidden = true) @Nullable Instant currentUserAcknowledgedAt,
      @Schema(hidden = true) @Nullable String createdByName,
      @Order(11)
          @Schema(
              title = "i18n:content.field.createdAt",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant createdAt,
      @Schema(hidden = true) Instant updatedAt) {}

  // ==================== 2. Policies / Regulations ====================

  /** Command to create or edit a policy draft. */
  public record PolicySaveCommand(
      @Nullable String documentNumber,
      String title,
      @Nullable Map<String, Object> titleLocalization,
      @Nullable String category,
      @Nullable String issuingDepartmentId,
      @Nullable String issuingDepartmentName,
      @Nullable String summary,
      String contentMarkdown,
      @Nullable String changeNotes,
      @Nullable String versionLabel,
      @Nullable LocalDate effectiveDate,
      @Nullable LocalDate reviewDate,
      @Nullable Boolean requireAck,
      @Nullable String audienceType,
      @Nullable List<String> audienceIds,
      @Nullable List<ContentAttachmentItem> attachments,
      @Nullable String workflowDefinitionKey,
      @Nullable Boolean aiKnowledgeSyncEnabled) {}

  /** Command to create a new revision (e.g. v1.0 -> v2.0) from an existing effective policy. */
  public record PolicyReviseCommand(
      @Nullable String versionLabel,
      @Nullable String title,
      @Nullable String summary,
      @Nullable String contentMarkdown,
      @Nullable String changeNotes,
      @Nullable LocalDate effectiveDate,
      @Nullable LocalDate reviewDate) {}

  /** Command to repeal an effective policy. */
  public record PolicyRepealCommand(@Nullable String reason) {}

  /** Immutable snapshot of a historical or active policy version. */
  public record PolicyRevisionView(
      String id,
      String policySeriesId,
      String policyId,
      String documentNumber,
      int versionNumber,
      String versionLabel,
      String title,
      @Nullable String summary,
      String contentMarkdown,
      @Nullable String changeNotes,
      @Nullable LocalDate effectiveDate,
      String status,
      @Nullable String publishedByName,
      Instant createdAt) {}

  /** Policy table & detail view projection. */
  @ButtonDeclarations({
    @ButtonDeclaration(
        title = PublicButtonKeys.ADD_TITLE,
        key = PublicButtonKeys.ADD_KEY,
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = 0,
        authority = "content.policies.create"),
    @ButtonDeclaration(
        title = "i18n:content.button.read",
        key = "read",
        icon = "EyeOutlined",
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "content.policies.view"),
    @ButtonDeclaration(
        title = PublicButtonKeys.EDIT_TITLE,
        key = PublicButtonKeys.EDIT_KEY,
        color = "orange",
        icon = Icons.EDIT,
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "content.policies.edit"),
    @ButtonDeclaration(
        title = "i18n:content.button.publish",
        key = "publish",
        color = "green",
        icon = "CheckCircleOutlined",
        sort = 3,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "content.policies.publish"),
    @ButtonDeclaration(
        title = "i18n:content.button.revise",
        key = "revise",
        color = "blue",
        icon = "BranchesOutlined",
        sort = 4,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "content.policies.edit"),
    @ButtonDeclaration(
        title = "i18n:content.button.revisions",
        key = "revisions",
        icon = "HistoryOutlined",
        sort = 5,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "content.policies.view"),
    @ButtonDeclaration(
        title = "i18n:content.button.syncKnowledge",
        key = "syncKnowledge",
        icon = "RobotOutlined",
        sort = 6,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "content.policies.manage"),
    @ButtonDeclaration(
        title = "i18n:content.button.repeal",
        key = "repeal",
        color = "orange",
        icon = "StopOutlined",
        sort = 7,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "content.policies.manage"),
    @ButtonDeclaration(
        title = PublicButtonKeys.DELETE_TITLE,
        key = PublicButtonKeys.DELETE_KEY,
        color = "danger",
        icon = Icons.MINUS_CIRCLE,
        sort = 8,
        argumentMinSize = 1,
        argumentMaxSize = 10,
        danger = true,
        authority = "content.policies.delete")
  })
  @TableQuery(
      value = {
        @QueryField("documentNumber"),
        @QueryField("title"),
        @QueryField("category"),
        @QueryField("versionLabel"),
        @QueryField("status"),
        @QueryField("issuingDepartmentName"),
        @QueryField("aiKnowledgeSyncStatus"),
        @QueryField("effectiveDate"),
        @QueryField("createdAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  @Schema(title = "i18n:content.policies.entity.title")
  public record PolicyView(
      @Schema(hidden = true) String id,
      @Schema(hidden = true) String scopeType,
      @Schema(hidden = true) @Nullable String tenantId,
      @Schema(hidden = true) String policySeriesId,
      @Order(0)
          @Schema(
              title = "i18n:content.field.documentNumber",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String documentNumber,
      @Order(1)
          @Schema(
              title = "i18n:content.field.title",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String title,
      @Schema(hidden = true) @Nullable Map<String, Object> titleLocalization,
      @Order(2)
          @DictionaryField(ContentDictionaryCodes.POLICY_CATEGORY)
          @Schema(
              title = "i18n:content.field.category",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String category,
      @Order(3)
          @Schema(
              title = "i18n:content.field.versionLabel",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String versionLabel,
      @Schema(hidden = true) int versionNumber,
      @Schema(hidden = true) @Nullable String supersedesPolicyId,
      @Order(4)
          @DictionaryField(ContentDictionaryCodes.POLICY_STATUS)
          @Schema(
              title = "i18n:content.field.status",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String status,
      @Order(5)
          @Schema(
              title = "i18n:content.field.issuingDepartmentName",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable String issuingDepartmentName,
      @Schema(hidden = true) @Nullable String issuingDepartmentId,
      @Schema(hidden = true) @Nullable String summary,
      @Schema(hidden = true) String contentMarkdown,
      @Schema(hidden = true) @Nullable String changeNotes,
      @Order(6)
          @Schema(
              title = "i18n:content.field.effectiveDate",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable LocalDate effectiveDate,
      @Schema(hidden = true) @Nullable LocalDate reviewDate,
      @Schema(hidden = true) @Nullable Instant repealedAt,
      @Schema(hidden = true) @Nullable String repealReason,
      @Schema(hidden = true) boolean requireAck,
      @Order(7)
          @DictionaryField(ContentDictionaryCodes.KNOWLEDGE_SYNC_STATUS)
          @Schema(
              title = "i18n:content.field.aiKnowledgeSyncStatus",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String aiKnowledgeSyncStatus,
      @Schema(hidden = true) boolean aiKnowledgeSyncEnabled,
      @Schema(hidden = true) @Nullable String aiKnowledgeBaseId,
      @Schema(hidden = true) @Nullable String aiKnowledgeDocumentId,
      @Schema(hidden = true) @Nullable Instant aiKnowledgeSyncedAt,
      @Schema(hidden = true) String audienceType,
      @Schema(hidden = true) List<String> audienceIds,
      @Schema(hidden = true) List<ContentAttachmentItem> attachments,
      @Schema(hidden = true) @Nullable String workflowDefinitionKey,
      @Schema(hidden = true) @Nullable String workflowInstanceId,
      @Order(8)
          @Schema(
              title = "i18n:content.field.publishedByName",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable String publishedByName,
      @Schema(hidden = true) @Nullable Instant publishedAt,
      @Schema(hidden = true) long viewCount,
      @Schema(hidden = true) long ackCount,
      @Schema(hidden = true) long targetUserCount,
      @Schema(hidden = true) boolean currentUserAcknowledged,
      @Schema(hidden = true) @Nullable Instant currentUserAcknowledgedAt,
      @Schema(hidden = true) @Nullable String createdByName,
      @Order(9)
          @Schema(
              title = "i18n:content.field.createdAt",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant createdAt,
      @Schema(hidden = true) Instant updatedAt) {}

  // ==================== 3. News / Updates ====================

  /** Command to create or edit a news article. */
  public record NewsSaveCommand(
      String title,
      @Nullable Map<String, Object> titleLocalization,
      @Nullable String channel,
      @Nullable List<String> tags,
      @Nullable String summary,
      String contentMarkdown,
      @Nullable String coverImageUrl,
      @Nullable List<ContentAttachmentItem> attachments,
      @Nullable Boolean headline,
      @Nullable Boolean carouselFeatured,
      @Nullable Integer carouselOrder,
      @Nullable Boolean allowComments,
      @Nullable String authorName,
      @Nullable String sourceDepartmentName,
      @Nullable Instant publishAt) {}

  /** Command to post a comment on a news article. */
  public record NewsCommentCommand(String body) {}

  /** News comment projection. */
  public record NewsCommentView(
      String id,
      String newsId,
      String userName,
      String body,
      String status,
      boolean canDelete,
      Instant createdAt) {}

  /** News table & detail view projection. */
  @ButtonDeclarations({
    @ButtonDeclaration(
        title = PublicButtonKeys.ADD_TITLE,
        key = PublicButtonKeys.ADD_KEY,
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = 0,
        authority = "content.news.create"),
    @ButtonDeclaration(
        title = "i18n:content.button.read",
        key = "read",
        icon = "EyeOutlined",
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "content.news.view"),
    @ButtonDeclaration(
        title = PublicButtonKeys.EDIT_TITLE,
        key = PublicButtonKeys.EDIT_KEY,
        color = "orange",
        icon = Icons.EDIT,
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "content.news.edit"),
    @ButtonDeclaration(
        title = "i18n:content.button.publish",
        key = "publish",
        color = "green",
        icon = "SendOutlined",
        sort = 3,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "content.news.publish"),
    @ButtonDeclaration(
        title = "i18n:content.button.archive",
        key = "archive",
        icon = "InboxOutlined",
        sort = 4,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "content.news.manage"),
    @ButtonDeclaration(
        title = PublicButtonKeys.DELETE_TITLE,
        key = PublicButtonKeys.DELETE_KEY,
        color = "danger",
        icon = Icons.MINUS_CIRCLE,
        sort = 5,
        argumentMinSize = 1,
        argumentMaxSize = 10,
        danger = true,
        authority = "content.news.delete")
  })
  @TableQuery(
      value = {
        @QueryField("title"),
        @QueryField("channel"),
        @QueryField("status"),
        @QueryField("headline"),
        @QueryField("carouselFeatured"),
        @QueryField("authorName"),
        @QueryField("publishAt"),
        @QueryField("viewCount"),
        @QueryField("createdAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  @Schema(title = "i18n:content.news.entity.title")
  public record NewsView(
      @Schema(hidden = true) String id,
      @Schema(hidden = true) String scopeType,
      @Schema(hidden = true) @Nullable String tenantId,
      @Order(0)
          @Schema(
              title = "i18n:content.field.title",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String title,
      @Schema(hidden = true) @Nullable Map<String, Object> titleLocalization,
      @Order(1)
          @DictionaryField(ContentDictionaryCodes.NEWS_CHANNEL)
          @Schema(
              title = "i18n:content.field.channel",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String channel,
      @Schema(hidden = true) List<String> tags,
      @Schema(hidden = true) @Nullable String summary,
      @Schema(hidden = true) String contentMarkdown,
      @Schema(hidden = true) @Nullable String coverImageUrl,
      @Schema(hidden = true) List<ContentAttachmentItem> attachments,
      @Order(2)
          @DictionaryField(ContentDictionaryCodes.PUBLISH_STATUS)
          @Schema(
              title = "i18n:content.field.status",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String status,
      @Order(3)
          @Schema(
              title = "i18n:content.field.headline",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean headline,
      @Order(4)
          @Schema(
              title = "i18n:content.field.carouselFeatured",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean carouselFeatured,
      @Schema(hidden = true) int carouselOrder,
      @Schema(hidden = true) boolean allowComments,
      @Order(5)
          @Schema(
              title = "i18n:content.field.authorName",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable String authorName,
      @Order(6)
          @Schema(
              title = "i18n:content.field.sourceDepartmentName",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable String sourceDepartmentName,
      @Order(7)
          @Schema(
              title = "i18n:content.field.viewCount",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          long viewCount,
      @Order(8)
          @Schema(
              title = "i18n:content.field.likeCount",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          long likeCount,
      @Schema(hidden = true) long commentCount,
      @Schema(hidden = true) boolean currentUserLiked,
      @Order(9)
          @Schema(
              title = "i18n:content.field.publishAt",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable Instant publishAt,
      @Schema(hidden = true) @Nullable String publishedByName,
      @Order(10)
          @Schema(
              title = "i18n:content.field.createdAt",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant createdAt,
      @Schema(hidden = true) Instant updatedAt) {}

  // ==================== 4. Receipts & Portal Feeds ====================

  /** Read / acknowledgement receipt record (user display name + department, no raw ID leakage). */
  public record ContentReceiptView(
      String id,
      String userName,
      @Nullable String departmentName,
      Instant readAt,
      boolean acknowledged,
      @Nullable Instant acknowledgedAt,
      @Nullable String ackRemark) {}

  /** Summary stats returned alongside announcement/policy receipt audit. */
  public record ContentReceiptSummaryView(
      long targetUserCount,
      long readCount,
      long ackCount,
      long unackedCount,
      List<ContentReceiptView> items) {}

  /** Dynamic banner slide item served to Portal {@code content.banner-carousel}. */
  public record PortalBannerFeedItem(
      String id,
      String sourceType,
      String title,
      @Nullable String subtitle,
      @Nullable String imageUrl,
      String linkUrl,
      String tone,
      @Nullable Instant publishAt) {}
}
