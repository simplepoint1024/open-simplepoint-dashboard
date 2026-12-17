package org.simplepoint.plugin.ai.core.api.vo;

import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.constants.PublicButtonKeys;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.springframework.core.annotation.Order;

/** Scope-isolated model billing report contracts. */
public final class AiBillingModels {

  private AiBillingModels() {
  }

  /** Billing totals for one currency. Different currencies are never combined. */
  public record CurrencySummary(
      String currency,
      long invocationCount,
      long inputTokens,
      long cachedInputTokens,
      long outputTokens,
      BigDecimal inputCost,
      BigDecimal cachedInputCost,
      BigDecimal outputCost,
      BigDecimal requestCost,
      BigDecimal totalCost
  ) {
  }

  /** Per-model billing totals within one currency. */
  public record ModelSummary(
      String modelDefinitionId,
      String modelId,
      String currency,
      long invocationCount,
      long inputTokens,
      long outputTokens,
      BigDecimal totalCost
  ) {
  }

  /** Complete billing overview for a validated time range. */
  public record BillingSummary(
      Instant from,
      Instant to,
      long invocationCount,
      long pricedInvocationCount,
      long unpricedInvocationCount,
      List<CurrencySummary> currencies,
      List<ModelSummary> models
  ) {
  }

  /** Enforcement target granularity of an AI budget quota. */
  public enum QuotaTargetType {
    WORKSPACE,
    API_KEY,
    MODEL
  }

  /** Rolling UTC calendar period of an AI budget quota. */
  public enum QuotaPeriod {
    DAILY,
    MONTHLY
  }

  /** Action taken once an AI budget quota is exceeded. */
  public enum QuotaActionMode {
    WARN,
    BLOCK
  }

  /** Live quota policy view enriched with current-period token and cost consumption. */
  @Schema(title = "i18n:ai.billing.tab.quotas")
  @ButtonDeclarations({
    @ButtonDeclaration(
        title = PublicButtonKeys.ADD_TITLE,
        key = PublicButtonKeys.ADD_KEY,
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = 1,
        authority = "ai.workbench.billing.view"),
    @ButtonDeclaration(
        title = PublicButtonKeys.EDIT_TITLE,
        key = PublicButtonKeys.EDIT_KEY,
        color = "orange",
        icon = Icons.EDIT,
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "ai.workbench.billing.view"),
    @ButtonDeclaration(
        title = PublicButtonKeys.DELETE_TITLE,
        key = PublicButtonKeys.DELETE_KEY,
        color = "danger",
        icon = Icons.MINUS_CIRCLE,
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        danger = true,
        authority = "ai.workbench.billing.view")
  })
  @TableQuery(
      value = {
        @QueryField("name"),
        @QueryField("targetType"),
        @QueryField("targetRef"),
        @QueryField("period"),
        @QueryField("tokenLimit"),
        @QueryField("costLimit"),
        @QueryField("currency"),
        @QueryField("actionMode"),
        @QueryField("enabled"),
        @QueryField("description"),
        @QueryField("currentTokens"),
        @QueryField("currentCost"),
        @QueryField("breached"),
        @QueryField("updatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record BillingQuotaView(
      @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY) String id,
      @Order(0)
          @Schema(
              title = "i18n:ai.billing.quota.name",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(1)
          @Schema(
              title = "i18n:ai.billing.quota.targetType",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          QuotaTargetType targetType,
      @Order(2)
          @Schema(
              title = "i18n:ai.billing.quota.targetRef",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String targetRef,
      @Order(3)
          @Schema(
              title = "i18n:ai.billing.quota.period",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          QuotaPeriod period,
      @Order(5)
          @Schema(
              title = "i18n:ai.billing.quota.tokenLimit",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Long tokenLimit,
      @Order(7)
          @Schema(
              title = "i18n:ai.billing.quota.costLimit",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          BigDecimal costLimit,
      @Order(8)
          @Schema(
              title = "i18n:ai.billing.quota.currency",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String currency,
      @Order(9)
          @Schema(
              title = "i18n:ai.billing.quota.actionMode",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          QuotaActionMode actionMode,
      @Order(11)
          @Schema(
              title = "i18n:ai.billing.quota.enabled",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean enabled,
      @Order(12)
          @Schema(
              title = "i18n:ai.billing.quota.description",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String description,
      @Order(4)
          @Schema(
              title = "i18n:ai.billing.quota.tokenUsage",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          long currentTokens,
      @Order(6)
          @Schema(
              title = "i18n:ai.billing.quota.costUsage",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          BigDecimal currentCost,
      @Order(10)
          @Schema(
              title = "i18n:ai.billing.quota.state",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean breached,
      @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY) Instant periodStart,
      @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY) Instant periodEnd,
      @Order(13)
          @Schema(
              title = "i18n:tenant.resources.updatedAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant updatedAt
  ) {
  }

  /** Request payload for creating or updating an AI budget quota. */
  public record SaveBillingQuotaRequest(
      String name,
      QuotaTargetType targetType,
      String targetRef,
      QuotaPeriod period,
      Long tokenLimit,
      BigDecimal costLimit,
      String currency,
      QuotaActionMode actionMode,
      Boolean enabled,
      String description
  ) {
  }
}
