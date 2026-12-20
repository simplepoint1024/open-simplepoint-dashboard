package org.simplepoint.plugin.infra.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerOverviewView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigRevisionView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventLedgerSummaryView;
import org.simplepoint.plugin.infra.api.model.InfraModels.HealthStatus;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraMonitoringSnapshot;
import org.simplepoint.plugin.infra.api.model.InfraModels.RouteLayer;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceRouteEntryView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceSummaryView;
import org.simplepoint.plugin.infra.api.service.InfraMonitoringSnapshotPort;
import org.simplepoint.plugin.infra.api.service.InfraMonitoringSnapshotService;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Aggregates real-time infrastructure state across service discovery, 3-layer service routes, MQ
 * broker overview, durable event ledger, and config center revisions for SYSTEM portal widgets and
 * the System Operations Monitoring Cockpit.
 */
@Service
@RemoteProvider
public class InfraMonitoringSnapshotPortImpl
    implements InfraMonitoringSnapshotPort, InfraMonitoringSnapshotService {

  private final InfraServiceMonitorServiceImpl serviceMonitor;
  private final InfraMessageBrokerServiceImpl messageBroker;
  private final InfraConfigCenterServiceImpl configCenter;
  private final InfraActorAccess actorAccess;
  private final @Nullable ObjectProvider<InfraObservabilityServiceImpl> observabilityProvider;
  private final Clock clock;

  /** Creates the aggregated infrastructure monitoring snapshot port. */
  @Autowired
  public InfraMonitoringSnapshotPortImpl(
      final InfraServiceMonitorServiceImpl serviceMonitor,
      final InfraMessageBrokerServiceImpl messageBroker,
      final InfraConfigCenterServiceImpl configCenter,
      final InfraActorAccess actorAccess,
      final ObjectProvider<InfraObservabilityServiceImpl> observabilityProvider) {
    this(
        serviceMonitor,
        messageBroker,
        configCenter,
        actorAccess,
        observabilityProvider,
        Clock.systemUTC());
  }

  InfraMonitoringSnapshotPortImpl(
      final InfraServiceMonitorServiceImpl serviceMonitor,
      final InfraMessageBrokerServiceImpl messageBroker,
      final InfraConfigCenterServiceImpl configCenter,
      final InfraActorAccess actorAccess,
      final Clock clock) {
    this(serviceMonitor, messageBroker, configCenter, actorAccess, null, clock);
  }

  InfraMonitoringSnapshotPortImpl(
      final InfraServiceMonitorServiceImpl serviceMonitor,
      final InfraMessageBrokerServiceImpl messageBroker,
      final InfraConfigCenterServiceImpl configCenter,
      final InfraActorAccess actorAccess,
      final @Nullable ObjectProvider<InfraObservabilityServiceImpl> observabilityProvider,
      final Clock clock) {
    this.serviceMonitor = serviceMonitor;
    this.messageBroker = messageBroker;
    this.configCenter = configCenter;
    this.actorAccess = actorAccess;
    this.observabilityProvider = observabilityProvider;
    this.clock = clock == null ? Clock.systemUTC() : clock;
  }

  @Override
  public InfraMonitoringSnapshot collectSnapshot() {
    actorAccess.requireAnySystemView();
    InfraMonitoringSnapshot snapshot = collectSnapshotInternal();
    if (observabilityProvider != null) {
      InfraObservabilityServiceImpl obs = observabilityProvider.getIfAvailable();
      if (obs != null) {
        obs.captureIfStale(snapshot);
      }
    }
    return snapshot;
  }

  /** Internal snapshot collector reused by authorized SYSTEM analytics contributors. */
  InfraMonitoringSnapshot collectSnapshotInternal() {
    Instant now = clock.instant();
    List<ServiceSummaryView> services = safeListServices();
    int totalServices = services.size();
    int healthyServices =
        (int) services.stream().filter(s -> s.healthStatus() == HealthStatus.UP).count();
    int totalInstances = services.stream().mapToInt(ServiceSummaryView::totalInstances).sum();
    int healthyInstances = services.stream().mapToInt(ServiceSummaryView::healthyInstances).sum();

    List<ServiceRouteEntryView> routes = safeInspectRoutes();
    int rpcCount = (int) routes.stream().filter(r -> r.layer() == RouteLayer.RPC).count();
    int httpCount = (int) routes.stream().filter(r -> r.layer() == RouteLayer.HTTP).count();
    int gatewayCount = (int) routes.stream().filter(r -> r.layer() == RouteLayer.GATEWAY).count();
    long rpcCalls =
        routes.stream()
            .filter(r -> r.layer() == RouteLayer.RPC)
            .mapToLong(ServiceRouteEntryView::totalCalls)
            .sum();
    long rpcFailed =
        routes.stream()
            .filter(r -> r.layer() == RouteLayer.RPC)
            .mapToLong(ServiceRouteEntryView::failedCalls)
            .sum();

    BrokerOverviewView broker = safeBrokerOverview(now);
    EventLedgerSummaryView ledger = safeEventSummary();
    List<ConfigRevisionView> recentConfigs = configCenter.listRecentChangesInternal(10);
    long totalRevisions = configCenter.totalRevisionCountInternal();

    return new InfraMonitoringSnapshot(
        totalServices,
        healthyServices,
        totalInstances,
        healthyInstances,
        rpcCount,
        httpCount,
        gatewayCount,
        rpcCalls,
        rpcFailed,
        broker,
        ledger,
        totalRevisions,
        recentConfigs,
        services,
        now);
  }

  private List<ServiceSummaryView> safeListServices() {
    try {
      return serviceMonitor.listServicesInternal(null, null);
    } catch (RuntimeException ignored) {
      return List.of();
    }
  }

  private List<ServiceRouteEntryView> safeInspectRoutes() {
    try {
      return serviceMonitor.inspectRoutesInternal(null, null, null, null);
    } catch (RuntimeException ignored) {
      return List.of();
    }
  }

  private BrokerOverviewView safeBrokerOverview(final Instant now) {
    try {
      return messageBroker.overviewInternal(null);
    } catch (RuntimeException ignored) {
      return new BrokerOverviewView(
          "unconfigured",
          "RABBITMQ",
          HealthStatus.UNKNOWN,
          "-",
          "-",
          0,
          0,
          0,
          0,
          0,
          0,
          0L,
          0L,
          0.0,
          0.0,
          "未检测到可用消息队列连接",
          now);
    }
  }

  private EventLedgerSummaryView safeEventSummary() {
    try {
      return messageBroker.eventSummaryInternal();
    } catch (RuntimeException ignored) {
      return new EventLedgerSummaryView(false, 0L, 0L, 0L, 0L, 0L, 0L, 0L);
    }
  }
}
