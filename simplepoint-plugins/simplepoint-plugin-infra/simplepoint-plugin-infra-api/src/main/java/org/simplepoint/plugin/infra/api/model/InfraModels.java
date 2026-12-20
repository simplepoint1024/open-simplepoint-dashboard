package org.simplepoint.plugin.infra.api.model;

import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.api.schema.DictionaryField;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.simplepoint.plugin.infra.api.constants.InfraDictionaryCodes;
import org.springframework.core.annotation.Order;

/** Transportable DTO contracts and enumerations for infrastructure operations & middleware SPIs. */
public final class InfraModels {

  private InfraModels() {}

  /** Capability category of an extensible middleware provider adapter. */
  public enum ProviderCategory {
    MESSAGE_BROKER,
    SERVICE_REGISTRY,
    CONFIG_CENTER
  }

  /** Supported and reserved message broker adapter types. */
  public enum MessageBrokerType {
    RABBITMQ,
    KAFKA,
    ROCKETMQ,
    PULSAR
  }

  /** Supported and reserved service registry adapter types. */
  public enum ServiceRegistryType {
    CONSUL,
    LOCAL_STANDALONE,
    NACOS,
    EUREKA,
    KUBERNETES
  }

  /** Supported and reserved config center adapter types. */
  public enum ConfigCenterType {
    CONSUL_KV,
    LOCAL_PROFILE,
    NACOS,
    APOLLO,
    SPRING_CLOUD_CONFIG
  }

  /** Content format of a configuration center entry. */
  public enum ConfigFormat {
    PROPERTIES,
    YAML,
    JSON,
    TEXT
  }

  /** Standardized health status across middleware providers and service instances. */
  public enum HealthStatus {
    UP,
    DEGRADED,
    DOWN,
    UNKNOWN
  }

  /** Three-layer service-held route classification. */
  public enum RouteLayer {
    RPC,
    HTTP,
    GATEWAY
  }

  /** Server-derived SYSTEM operations capabilities for the current actor. */
  public record InfraCapabilitiesView(
      String scopeType,
      boolean canViewCockpit,
      boolean canViewProviders,
      boolean canManageProviders,
      boolean canViewServices,
      boolean canViewRoutes,
      boolean canRefreshRoutes,
      boolean canViewMq,
      boolean canOperateMq,
      boolean canReplayEvents,
      boolean canViewConfig,
      boolean canEditConfig,
      boolean canDeleteConfig,
      boolean canRollbackConfig,
      boolean canRefreshConfig) {}

  /** Descriptor advertising a registered middleware SPI implementation (for UI drop-downs). */
  public record ProviderAdapterDescriptor(
      ProviderCategory category,
      String providerType,
      String displayName,
      boolean implemented,
      boolean supportsWrite,
      String description) {}

  /** Public projection of a middleware provider configuration (never exposes raw secrets). */
  @TableQuery(
      value = {
        @QueryField("code"),
        @QueryField("name"),
        @QueryField("category"),
        @QueryField("providerType"),
        @QueryField("endpoint"),
        @QueryField("enabled"),
        @QueryField("defaultProvider"),
        @QueryField("healthStatus"),
        @QueryField("createdAt"),
        @QueryField("updatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record ProviderConfigView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(1)
          @Schema(
              title = "i18n:infra.provider.code",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String code,
      @Order(2)
          @Schema(
              title = "i18n:infra.provider.name",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(3)
          @DictionaryField(InfraDictionaryCodes.PROVIDER_CATEGORY)
          @Schema(
              title = "i18n:infra.provider.category",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          ProviderCategory category,
      @Order(4)
          @Schema(
              title = "i18n:infra.provider.providerType",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String providerType,
      @Order(5)
          @Schema(
              title = "i18n:infra.provider.endpoint",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable String endpoint,
      @Order(6)
          @Schema(
              title = "i18n:infra.provider.username",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          @Nullable String username,
      @Order(7)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean hasSecret,
      @Order(8)
          @Schema(
              title = "i18n:infra.provider.namespaceOrVhost",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable String namespaceOrVhost,
      @Order(9)
          @Schema(
              title = "i18n:infra.provider.enabled",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean enabled,
      @Order(10)
          @Schema(
              title = "i18n:infra.provider.defaultProvider",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean defaultProvider,
      @Order(11)
          @DictionaryField(InfraDictionaryCodes.HEALTH_STATUS)
          @Schema(
              title = "i18n:infra.provider.healthStatus",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          HealthStatus healthStatus,
      @Order(12)
          @Schema(
              title = "i18n:infra.provider.lastCheckedAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable Instant lastCheckedAt,
      @Order(13)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          @Nullable String lastError,
      @Order(14)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          @Nullable String optionsJson,
      @Order(15)
          @Schema(
              title = "i18n:infra.common.createdAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable Instant createdAt,
      @Order(16)
          @Schema(
              title = "i18n:infra.common.updatedAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          @Nullable Instant updatedAt) {}

  /** Create or update command for a middleware provider configuration. */
  public record SaveProviderConfigRequest(
      String code,
      String name,
      ProviderCategory category,
      String providerType,
      @Nullable String endpoint,
      @Nullable String username,
      @Nullable String secret,
      @Nullable String namespaceOrVhost,
      @Nullable String optionsJson,
      @Nullable Boolean enabled,
      @Nullable Boolean defaultProvider) {}

  /** Decrypted runtime provider context passed to SPI adapters (never returned over HTTP). */
  public record ProviderRuntimeConfig(
      String id,
      String code,
      String name,
      ProviderCategory category,
      String providerType,
      @Nullable String endpoint,
      @Nullable String username,
      @Nullable String secret,
      @Nullable String namespaceOrVhost,
      Map<String, Object> options) {

    /** Keeps adapter options immutable. */
    public ProviderRuntimeConfig {
      options = options == null ? Map.of() : Map.copyOf(options);
    }
  }

  /** Connection health test result for any middleware provider. */
  public record ProviderConnectionTestResult(
      String providerCode,
      String providerType,
      HealthStatus status,
      long latencyMs,
      String message,
      Instant checkedAt) {}

  // ---- Message Queue & Platform Durable Events ----

  /** Broker cluster overview summary returned by a {@code MessageBrokerProvider}. */
  public record BrokerOverviewView(
      String providerCode,
      String providerType,
      HealthStatus status,
      String clusterName,
      String version,
      int nodeCount,
      int queueCount,
      int exchangeCount,
      int connectionCount,
      int channelCount,
      int consumerCount,
      long messagesReady,
      long messagesUnacknowledged,
      double publishRatePerSec,
      double deliverRatePerSec,
      String message,
      Instant checkedAt) {}

  /** Queue / Topic metrics row. */
  @TableQuery(
      value = {
        @QueryField("vhost"),
        @QueryField("name"),
        @QueryField("state"),
        @QueryField("messagesReady"),
        @QueryField("messagesUnacknowledged"),
        @QueryField("consumers")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record BrokerQueueView(
      @Order(0)
          @Schema(
              title = "i18n:infra.mq.vhost",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String vhost,
      @Order(1)
          @Schema(
              title = "i18n:infra.mq.queueName",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(2)
          @Schema(
              title = "i18n:infra.mq.queueType",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String queueType,
      @Order(3)
          @Schema(
              title = "i18n:infra.mq.state",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String state,
      @Order(4)
          @Schema(
              title = "i18n:infra.mq.durable",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean durable,
      @Order(5)
          @Schema(
              title = "i18n:infra.mq.messagesReady",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          long messagesReady,
      @Order(6)
          @Schema(
              title = "i18n:infra.mq.messagesUnacked",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          long messagesUnacknowledged,
      @Order(7)
          @Schema(
              title = "i18n:infra.mq.consumers",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int consumers,
      @Order(8)
          @Schema(
              title = "i18n:infra.mq.node",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable String node) {}

  /** Exchange / Router metadata row. */
  public record BrokerExchangeView(
      String vhost,
      String name,
      String type,
      boolean durable,
      boolean autoDelete,
      boolean internal) {}

  /** Binding relationship between an exchange and a destination queue/exchange. */
  public record BrokerBindingView(
      String vhost,
      String source,
      String destination,
      String destinationType,
      String routingKey) {}

  /** Bounded non-destructive peeked message snapshot. */
  public record BrokerMessageView(
      String exchange,
      String routingKey,
      boolean redelivered,
      long payloadBytes,
      String payloadEncoding,
      String payload,
      Map<String, Object> properties) {

    /** Keeps message properties immutable. */
    public BrokerMessageView {
      properties = properties == null ? Map.of() : Map.copyOf(properties);
    }
  }

  /** Audited operator request to publish a test or operational message. */
  public record PublishBrokerMessageRequest(
      @Nullable String providerCode,
      @Nullable String vhost,
      String exchange,
      String routingKey,
      String payload,
      @Nullable String contentType,
      String reason) {}

  /** Audited operator request to purge a queue. */
  public record PurgeBrokerQueueRequest(
      @Nullable String providerCode,
      @Nullable String vhost,
      String queue,
      String reason) {}

  /** Cross-broker durable Outbox/Inbox event job row from {@code sp_event_jobs_v1}. */
  @TableQuery(
      value = {
        @QueryField("owner"),
        @QueryField("direction"),
        @QueryField("subscription"),
        @QueryField("eventId"),
        @QueryField("state"),
        @QueryField("attempts"),
        @QueryField("createdAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record EventJobView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(1)
          @Schema(
              title = "i18n:infra.event.owner",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String owner,
      @Order(2)
          @DictionaryField(InfraDictionaryCodes.EVENT_DIRECTION)
          @Schema(
              title = "i18n:infra.event.direction",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String direction,
      @Order(3)
          @Schema(
              title = "i18n:infra.event.subscription",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String subscription,
      @Order(4)
          @Schema(
              title = "i18n:infra.event.eventId",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String eventId,
      @Order(5)
          @DictionaryField(InfraDictionaryCodes.EVENT_STATE)
          @Schema(
              title = "i18n:infra.event.state",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String state,
      @Order(6)
          @Schema(
              title = "i18n:infra.event.attempts",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int attempts,
      @Order(7)
          @Schema(
              title = "i18n:infra.event.lastError",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable String lastError,
      @Order(8)
          @Schema(
              title = "i18n:infra.event.nextAt",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable Instant nextAt,
      @Order(9)
          @Schema(
              title = "i18n:infra.common.createdAt",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant createdAt) {}

  /** Poison quarantine record from {@code sp_event_quarantine_v1}. */
  public record EventQuarantineView(
      String id,
      String owner,
      String subscription,
      int originalBytes,
      String bodyPreview,
      Instant createdAt) {}

  /** Durable replay audit entry from {@code sp_event_replays_v1}. */
  public record EventReplayAuditView(
      String id, String jobId, String actor, String reason, Instant createdAt) {}

  /** Summary counts of platform durable event tables. */
  public record EventLedgerSummaryView(
      boolean tablesAvailable,
      long outboxPending,
      long outboxProcessing,
      long outboxDead,
      long inboxPending,
      long inboxProcessing,
      long inboxDead,
      long quarantineCount) {}

  /** Audited request to replay one or more DEAD event jobs. */
  public record ReplayEventsRequest(List<String> jobIds, String reason) {
    /** Keeps requested job IDs immutable. */
    public ReplayEventsRequest {
      jobIds = jobIds == null ? List.of() : List.copyOf(jobIds);
    }
  }

  /** Replay execution report. */
  public record ReplayEventsResult(int requested, int replayed, List<String> replayedIds) {
    /** Keeps replayed job IDs immutable. */
    public ReplayEventsResult {
      replayedIds = replayedIds == null ? List.of() : List.copyOf(replayedIds);
    }
  }

  // ---- Service Monitoring & 3-Layer Service-Held Routes ----

  /** Logical service summary aggregated from instances in the active registry provider. */
  @TableQuery(
      value = {
        @QueryField("serviceId"),
        @QueryField("healthStatus"),
        @QueryField("totalInstances"),
        @QueryField("healthyInstances"),
        @QueryField("rpcCapabilityCount")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record ServiceSummaryView(
      @Order(0)
          @Schema(
              title = "i18n:infra.service.serviceId",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String serviceId,
      @Order(1)
          @DictionaryField(InfraDictionaryCodes.HEALTH_STATUS)
          @Schema(
              title = "i18n:infra.service.healthStatus",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          HealthStatus healthStatus,
      @Order(2)
          @Schema(
              title = "i18n:infra.service.healthyInstances",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int healthyInstances,
      @Order(3)
          @Schema(
              title = "i18n:infra.service.totalInstances",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int totalInstances,
      @Order(4)
          @Schema(
              title = "i18n:infra.service.rpcCapabilityCount",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int rpcCapabilityCount,
      @Order(5)
          @Schema(
              title = "i18n:infra.service.providerType",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String providerType,
      @Order(6)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          List<String> tags,
      @Order(7)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          List<ServiceInstanceView> instances) {

    /** Keeps tags and instances immutable. */
    public ServiceSummaryView {
      tags = tags == null ? List.of() : List.copyOf(tags);
      instances = instances == null ? List.of() : List.copyOf(instances);
    }
  }

  /** Concrete service instance metadata and health state. */
  public record ServiceInstanceView(
      String serviceId,
      String instanceId,
      String host,
      int port,
      boolean secure,
      String uri,
      HealthStatus healthStatus,
      List<String> capabilities,
      Map<String, String> metadata) {

    /** Keeps capabilities and metadata immutable. */
    public ServiceInstanceView {
      capabilities = capabilities == null ? List.of() : List.copyOf(capabilities);
      metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }
  }

  /** Live Actuator health and JVM metrics snapshot for one service instance. */
  public record ServiceInstanceMetricsView(
      String serviceId,
      String instanceId,
      HealthStatus healthStatus,
      @Nullable Double jvmMemoryUsedMb,
      @Nullable Double jvmMemoryMaxMb,
      @Nullable Double processCpuUsage,
      @Nullable Long uptimeSeconds,
      @Nullable Integer liveThreads,
      Map<String, Object> healthDetails,
      Instant checkedAt) {

    /** Keeps health details immutable. */
    public ServiceInstanceMetricsView {
      healthDetails = healthDetails == null ? Map.of() : Map.copyOf(healthDetails);
    }
  }

  /** Unified 3-layer service-held route row (RPC capability, HTTP module path, or Gateway route). */
  @TableQuery(
      value = {
        @QueryField("layer"),
        @QueryField("serviceId"),
        @QueryField("routeKey"),
        @QueryField("target"),
        @QueryField("method"),
        @QueryField("overrideActive"),
        @QueryField("totalCalls")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record ServiceRouteEntryView(
      @Order(0)
          @DictionaryField(InfraDictionaryCodes.ROUTE_LAYER)
          @Schema(
              title = "i18n:infra.route.layer",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          RouteLayer layer,
      @Order(1)
          @Schema(
              title = "i18n:infra.route.serviceId",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String serviceId,
      @Order(2)
          @Schema(
              title = "i18n:infra.route.routeKey",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String routeKey,
      @Order(3)
          @Schema(
              title = "i18n:infra.route.target",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String target,
      @Order(4)
          @Schema(
              title = "i18n:infra.route.method",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable String method,
      @Order(5)
          @Schema(
              title = "i18n:infra.route.source",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String source,
      @Order(6)
          @Schema(
              title = "i18n:infra.route.overrideActive",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean overrideActive,
      @Order(7)
          @Schema(
              title = "i18n:infra.route.totalCalls",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          long totalCalls,
      @Order(8)
          @Schema(
              title = "i18n:infra.route.failedCalls",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          long failedCalls,
      @Order(9)
          @Schema(
              title = "i18n:infra.route.avgLatencyMs",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          double avgLatencyMs,
      @Order(10)
          @Schema(
              title = "i18n:infra.route.lastError",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          @Nullable String lastError) {}

  // ---- Config Center (3D: namespace / group / dataId) ----

  /** Configuration center entry summary row. */
  @TableQuery(
      value = {
        @QueryField("providerCode"),
        @QueryField("namespace"),
        @QueryField("groupName"),
        @QueryField("dataId"),
        @QueryField("format"),
        @QueryField("latestVersion"),
        @QueryField("updatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record ConfigItemSummaryView(
      @Order(0)
          @Schema(
              title = "i18n:infra.config.providerCode",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String providerCode,
      @Order(1)
          @Schema(
              title = "i18n:infra.config.namespace",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String namespace,
      @Order(2)
          @Schema(
              title = "i18n:infra.config.groupName",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String groupName,
      @Order(3)
          @Schema(
              title = "i18n:infra.config.dataId",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String dataId,
      @Order(4)
          @DictionaryField(InfraDictionaryCodes.CONFIG_FORMAT)
          @Schema(
              title = "i18n:infra.config.format",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          ConfigFormat format,
      @Order(5)
          @Schema(
              title = "i18n:infra.config.latestVersion",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          long latestVersion,
      @Order(6)
          @Schema(
              title = "i18n:infra.config.masked",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean containsSensitiveKeys,
      @Order(7)
          @Schema(
              title = "i18n:infra.common.updatedAt",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable Instant updatedAt,
      @Order(8)
          @Schema(
              title = "i18n:infra.config.updatedBy",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable String updatedBy) {}

  /** Full configuration entry detail (with sensitive keys automatically masked unless revealed). */
  public record ConfigItemDetailView(
      String providerCode,
      String namespace,
      String groupName,
      String dataId,
      ConfigFormat format,
      String content,
      boolean masked,
      long latestVersion,
      String contentSha256,
      @Nullable Instant updatedAt,
      @Nullable String updatedBy) {}

  /** Historical revision record for a config item. */
  public record ConfigRevisionView(
      String id,
      String providerCode,
      String namespace,
      String groupName,
      String dataId,
      ConfigFormat format,
      long versionNo,
      String content,
      String contentSha256,
      String action,
      @Nullable String changeSummary,
      @Nullable String operatorId,
      @Nullable String operatorName,
      Instant createdAt) {}

  /** Publish / update request for a config center entry. */
  public record SaveConfigItemRequest(
      @Nullable String providerCode,
      String namespace,
      String groupName,
      String dataId,
      ConfigFormat format,
      String content,
      String changeSummary) {}

  /** Rollback request to a specific revision ID or version number. */
  public record RollbackConfigRequest(
      @Nullable String providerCode,
      String namespace,
      String groupName,
      String dataId,
      long targetVersion,
      String reason) {}

  /** Controlled config refresh request targeting a service or all listeners. */
  public record RefreshConfigRequest(
      @Nullable String providerCode, @Nullable String targetService, String reason) {}

  /** Result of a config refresh trigger. */
  public record RefreshConfigResult(
      String providerCode, @Nullable String targetService, boolean accepted, String message) {}

  /** Line-level diff between two config versions. */
  public record ConfigDiffView(
      long fromVersion,
      long toVersion,
      String fromContent,
      String toContent,
      List<ConfigDiffLine> lines) {
    /** Keeps diff lines immutable. */
    public ConfigDiffView {
      lines = lines == null ? List.of() : List.copyOf(lines);
    }
  }

  /** Single line in a unified diff view. */
  public record ConfigDiffLine(String type, int lineNumber, String text) {}

  // ---- Aggregated Snapshot for Portal Widgets & SYSTEM Monitoring Cockpit ----

  /** Unified real-time snapshot powering the 4 SYSTEM portal widgets and Monitoring Cockpit. */
  public record InfraMonitoringSnapshot(
      int totalServices,
      int healthyServices,
      int totalInstances,
      int healthyInstances,
      int rpcRouteCount,
      int httpRouteCount,
      int gatewayRouteCount,
      long rpcTotalCalls,
      long rpcFailedCalls,
      BrokerOverviewView brokerOverview,
      EventLedgerSummaryView eventLedger,
      long recentConfigChangeCount,
      List<ConfigRevisionView> recentConfigChanges,
      List<ServiceSummaryView> services,
      Instant collectedAt) {

    /** Keeps snapshot collections immutable. */
    public InfraMonitoringSnapshot {
      recentConfigChanges =
          recentConfigChanges == null ? List.of() : List.copyOf(recentConfigChanges);
      services = services == null ? List.of() : List.copyOf(services);
    }
  }
}
