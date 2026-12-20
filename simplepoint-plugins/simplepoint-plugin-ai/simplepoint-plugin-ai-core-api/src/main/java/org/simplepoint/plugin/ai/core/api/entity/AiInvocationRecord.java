package org.simplepoint.plugin.ai.core.api.entity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import org.simplepoint.api.schema.DictionaryField;
import org.simplepoint.api.schema.ReferenceLabel;
import org.simplepoint.api.schema.ReferenceLabelField;
import org.simplepoint.core.base.entity.impl.BaseEntityImpl;
import org.simplepoint.plugin.ai.core.api.constants.AiDictionaryCodes;
import org.simplepoint.plugin.ai.core.api.model.AiBillingStatus;
import org.simplepoint.plugin.ai.core.api.model.AiInvocationOperation;
import org.simplepoint.plugin.ai.core.api.model.AiInvocationStatus;
import org.simplepoint.plugin.ai.core.api.model.AiProviderType;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.springframework.core.annotation.Order;

/**
 * Metadata-only AI usage ledger. Prompts and model output are deliberately not persisted.
 */
@Data
@Entity
@Table(
    name = "simpoint_ai_invocations",
    indexes = {
        @Index(name = "idx_simpoint_ai_invocation_scope", columnList = "scope_type, tenant_id"),
        @Index(name = "idx_simpoint_ai_invocation_scope_started",
            columnList = "scope_type, tenant_id, started_at"),
        @Index(name = "idx_simpoint_ai_invocation_model", columnList = "model_definition_id"),
        @Index(name = "idx_simpoint_ai_invocation_started", columnList = "started_at"),
        @Index(name = "idx_simpoint_ai_invocation_billing",
            columnList = "billing_status, billing_currency")
    }
)
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@Schema(title = "i18n:ai.invocations.entity.title")
@org.simplepoint.core.query.TableQuery({
    @org.simplepoint.core.query.QueryField("scopeType"),
    @org.simplepoint.core.query.QueryField("userId"),
    @org.simplepoint.core.query.QueryField("providerDefinitionId"),
    @org.simplepoint.core.query.QueryField("modelDefinitionId"),
    @org.simplepoint.core.query.QueryField("modelId"),
    @org.simplepoint.core.query.QueryField("providerType"),
    @org.simplepoint.core.query.QueryField("operation"),
    @org.simplepoint.core.query.QueryField("stream"),
    @org.simplepoint.core.query.QueryField("status"),
    @org.simplepoint.core.query.QueryField("providerRequestId"),
    @org.simplepoint.core.query.QueryField("startedAt"),
    @org.simplepoint.core.query.QueryField("completedAt"),
    @org.simplepoint.core.query.QueryField("durationMillis"),
    @org.simplepoint.core.query.QueryField("inputTokens"),
    @org.simplepoint.core.query.QueryField("outputTokens"),
    @org.simplepoint.core.query.QueryField("totalTokens"),
    @org.simplepoint.core.query.QueryField("cachedInputTokens"),
    @org.simplepoint.core.query.QueryField("billingStatus"),
    @org.simplepoint.core.query.QueryField("billingCurrency"),
    @org.simplepoint.core.query.QueryField("inputUnitPrice"),
    @org.simplepoint.core.query.QueryField("cachedInputUnitPrice"),
    @org.simplepoint.core.query.QueryField("outputUnitPrice"),
    @org.simplepoint.core.query.QueryField("requestUnitPrice"),
    @org.simplepoint.core.query.QueryField("inputCost"),
    @org.simplepoint.core.query.QueryField("cachedInputCost"),
    @org.simplepoint.core.query.QueryField("outputCost"),
    @org.simplepoint.core.query.QueryField("requestCost"),
    @org.simplepoint.core.query.QueryField("totalCost"),
    @org.simplepoint.core.query.QueryField("errorCode"),
    @org.simplepoint.core.query.QueryField("errorMessage")
})
public class AiInvocationRecord extends BaseEntityImpl<String> {

  @Version
  @Schema(hidden = true)
  private Long version;

  @Order(0)
  @DictionaryField(AiDictionaryCodes.SCOPE_TYPE)
  @Enumerated(EnumType.STRING)
  @Column(name = "scope_type", length = 16, nullable = false)
  @Schema(title = "i18n:ai.invocations.title.scopeType",
      extensions = @Extension(name = "x-ui", properties =
          @ExtensionProperty(name = "x-list-visible", value = "true")))
  private AiResourceScope scopeType;

  @Order(1)
  @ReferenceLabelField
  @Column(name = "tenant_id", length = 64)
  @Schema(title = "i18n:ai.invocations.title.tenantId")
  private String tenantId;

  @Order(2)
  @ReferenceLabelField
  @Column(name = "user_id", length = 64)
  @Schema(title = "i18n:ai.invocations.title.userId",
      extensions = @Extension(name = "x-ui", properties =
          @ExtensionProperty(name = "x-list-visible", value = "true")))
  private String userId;

  @Column(name = "context_id", length = 64)
  @Schema(title = "i18n:ai.invocations.title.contextId")
  private String contextId;

  @Order(3)
  @Column(name = "provider_definition_id", length = 64, nullable = false)
  @Schema(title = "i18n:ai.invocations.title.providerDefinitionId")
  private String providerDefinitionId;

  @Order(4)
  @Column(name = "model_definition_id", length = 64, nullable = false)
  @Schema(title = "i18n:ai.invocations.title.modelDefinitionId")
  private String modelDefinitionId;

  @Order(5)
  @Column(name = "model_id", length = 256, nullable = false)
  @Schema(title = "i18n:ai.invocations.title.modelId",
      extensions = @Extension(name = "x-ui", properties =
          @ExtensionProperty(name = "x-list-visible", value = "true")))
  private String modelId;

  @Order(6)
  @DictionaryField(AiDictionaryCodes.PROVIDER_TYPE)
  @Enumerated(EnumType.STRING)
  @Column(name = "provider_type", length = 32, nullable = false)
  @Schema(title = "i18n:ai.invocations.title.providerType")
  private AiProviderType providerType;

  @Order(7)
  @DictionaryField(AiDictionaryCodes.INVOCATION_OPERATION)
  @Enumerated(EnumType.STRING)
  @Column(length = 32, nullable = false)
  @Schema(title = "i18n:ai.invocations.title.operation",
      extensions = @Extension(name = "x-ui", properties =
          @ExtensionProperty(name = "x-list-visible", value = "true")))
  private AiInvocationOperation operation;

  @Schema(title = "i18n:ai.invocations.title.stream")
  private Boolean stream;

  @Order(8)
  @DictionaryField(AiDictionaryCodes.INVOCATION_STATUS)
  @Enumerated(EnumType.STRING)
  @Column(length = 32, nullable = false)
  @Schema(title = "i18n:ai.invocations.title.status",
      extensions = @Extension(name = "x-ui", properties =
          @ExtensionProperty(name = "x-list-visible", value = "true")))
  private AiInvocationStatus status;

  @Column(name = "provider_request_id", length = 256)
  @Schema(title = "i18n:ai.invocations.title.providerRequestId")
  private String providerRequestId;

  @Order(9)
  @Column(name = "started_at", nullable = false)
  @Schema(title = "i18n:ai.invocations.title.startedAt",
      extensions = @Extension(name = "x-ui", properties =
          @ExtensionProperty(name = "x-list-visible", value = "true")))
  private Instant startedAt;

  @Column(name = "completed_at")
  @Schema(title = "i18n:ai.invocations.title.completedAt")
  private Instant completedAt;

  @Order(10)
  @Column(name = "duration_millis")
  @Schema(title = "i18n:ai.invocations.title.durationMillis",
      extensions = @Extension(name = "x-ui", properties =
          @ExtensionProperty(name = "x-list-visible", value = "true")))
  private Long durationMillis;

  @Order(11)
  @Column(name = "input_tokens")
  @Schema(title = "i18n:ai.invocations.title.inputTokens",
      extensions = @Extension(name = "x-ui", properties =
          @ExtensionProperty(name = "x-list-visible", value = "true")))
  private Integer inputTokens;

  @Order(12)
  @Column(name = "output_tokens")
  @Schema(title = "i18n:ai.invocations.title.outputTokens",
      extensions = @Extension(name = "x-ui", properties =
          @ExtensionProperty(name = "x-list-visible", value = "true")))
  private Integer outputTokens;

  @Order(13)
  @Column(name = "total_tokens")
  @Schema(title = "i18n:ai.invocations.title.totalTokens",
      extensions = @Extension(name = "x-ui", properties =
          @ExtensionProperty(name = "x-list-visible", value = "true")))
  private Integer totalTokens;

  @Column(name = "cached_input_tokens")
  @Schema(title = "i18n:ai.invocations.title.cachedInputTokens")
  private Integer cachedInputTokens;

  @Order(14)
  @DictionaryField(AiDictionaryCodes.BILLING_STATUS)
  @Enumerated(EnumType.STRING)
  @Column(name = "billing_status", length = 32)
  @Schema(title = "i18n:ai.invocations.title.billingStatus",
      extensions = @Extension(name = "x-ui", properties =
          @ExtensionProperty(name = "x-list-visible", value = "true")))
  private AiBillingStatus billingStatus;

  @Order(15)
  @Column(name = "billing_currency", length = 3)
  @Schema(title = "i18n:ai.invocations.title.billingCurrency",
      extensions = @Extension(name = "x-ui", properties =
          @ExtensionProperty(name = "x-list-visible", value = "true")))
  private String billingCurrency;

  @Column(name = "input_unit_price", precision = 19, scale = 8)
  @Schema(title = "i18n:ai.invocations.title.inputUnitPrice")
  private BigDecimal inputUnitPrice;

  @Column(name = "cached_input_unit_price", precision = 19, scale = 8)
  @Schema(title = "i18n:ai.invocations.title.cachedInputUnitPrice")
  private BigDecimal cachedInputUnitPrice;

  @Column(name = "output_unit_price", precision = 19, scale = 8)
  @Schema(title = "i18n:ai.invocations.title.outputUnitPrice")
  private BigDecimal outputUnitPrice;

  @Column(name = "request_unit_price", precision = 19, scale = 8)
  @Schema(title = "i18n:ai.invocations.title.requestUnitPrice")
  private BigDecimal requestUnitPrice;

  @Column(name = "input_cost", precision = 24, scale = 12)
  @Schema(title = "i18n:ai.invocations.title.inputCost")
  private BigDecimal inputCost;

  @Column(name = "cached_input_cost", precision = 24, scale = 12)
  @Schema(title = "i18n:ai.invocations.title.cachedInputCost")
  private BigDecimal cachedInputCost;

  @Column(name = "output_cost", precision = 24, scale = 12)
  @Schema(title = "i18n:ai.invocations.title.outputCost")
  private BigDecimal outputCost;

  @Column(name = "request_cost", precision = 24, scale = 12)
  @Schema(title = "i18n:ai.invocations.title.requestCost")
  private BigDecimal requestCost;

  @Order(16)
  @Column(name = "total_cost", precision = 24, scale = 12)
  @Schema(title = "i18n:ai.invocations.title.totalCost",
      extensions = @Extension(name = "x-ui", properties =
          @ExtensionProperty(name = "x-list-visible", value = "true")))
  private BigDecimal totalCost;

  @Column(name = "error_code", length = 128)
  @Schema(title = "i18n:ai.invocations.title.errorCode")
  private String errorCode;

  @Column(name = "error_message", length = 1024)
  @Schema(title = "i18n:ai.invocations.title.errorMessage")
  private String errorMessage;

  @Schema(hidden = true)
  @Column(name = "fallback_used")
  private Boolean fallbackUsed;

  @Schema(hidden = true)
  @Column(name = "requested_model_definition_id", length = 64)
  private String requestedModelDefinitionId;

  @Transient
  @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY)
  @JsonProperty("$displayLabels")
  @JsonInclude(JsonInclude.Include.NON_EMPTY)
  private Map<String, ReferenceLabel> displayLabels;
}
