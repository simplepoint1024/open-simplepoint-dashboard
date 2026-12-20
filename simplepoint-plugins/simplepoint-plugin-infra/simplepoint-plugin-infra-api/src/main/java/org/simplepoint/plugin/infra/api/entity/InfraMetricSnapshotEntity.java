package org.simplepoint.plugin.infra.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Periodic time-series snapshot of infrastructure health, routing, message broker backlog, and
 * durable event ledger metrics for cockpit trend visualization and alert evaluation.
 */
@Entity
@Table(
    name = "simpoint_infra_metric_snapshots",
    indexes = {
      @Index(name = "idx_infra_metric_snap_captured", columnList = "captured_at")
    })
public class InfraMetricSnapshotEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "captured_at", nullable = false)
  private Instant capturedAt;

  @Column(name = "services_total", nullable = false)
  private int servicesTotal;

  @Column(name = "services_up", nullable = false)
  private int servicesUp;

  @Column(name = "services_degraded", nullable = false)
  private int servicesDegraded;

  @Column(name = "services_down", nullable = false)
  private int servicesDown;

  @Column(name = "route_count", nullable = false)
  private int routeCount;

  @Column(name = "route_error_rate", nullable = false)
  private double routeErrorRate;

  @Column(name = "mq_queues_total", nullable = false)
  private int mqQueuesTotal;

  @Column(name = "mq_messages_ready", nullable = false)
  private long mqMessagesReady;

  @Column(name = "mq_messages_unacked", nullable = false)
  private long mqMessagesUnacked;

  @Column(name = "mq_dlq_messages", nullable = false)
  private long mqDlqMessages;

  @Column(name = "outbox_pending", nullable = false)
  private long outboxPending;

  @Column(name = "outbox_dead", nullable = false)
  private long outboxDead;

  @Column(name = "payload_json", columnDefinition = "text")
  private String payloadJson;

  public String getId() {
    return id;
  }

  public void setId(final String id) {
    this.id = id;
  }

  public Instant getCapturedAt() {
    return capturedAt;
  }

  public void setCapturedAt(final Instant capturedAt) {
    this.capturedAt = capturedAt;
  }

  public int getServicesTotal() {
    return servicesTotal;
  }

  public void setServicesTotal(final int servicesTotal) {
    this.servicesTotal = servicesTotal;
  }

  public int getServicesUp() {
    return servicesUp;
  }

  public void setServicesUp(final int servicesUp) {
    this.servicesUp = servicesUp;
  }

  public int getServicesDegraded() {
    return servicesDegraded;
  }

  public void setServicesDegraded(final int servicesDegraded) {
    this.servicesDegraded = servicesDegraded;
  }

  public int getServicesDown() {
    return servicesDown;
  }

  public void setServicesDown(final int servicesDown) {
    this.servicesDown = servicesDown;
  }

  public int getRouteCount() {
    return routeCount;
  }

  public void setRouteCount(final int routeCount) {
    this.routeCount = routeCount;
  }

  public double getRouteErrorRate() {
    return routeErrorRate;
  }

  public void setRouteErrorRate(final double routeErrorRate) {
    this.routeErrorRate = routeErrorRate;
  }

  public int getMqQueuesTotal() {
    return mqQueuesTotal;
  }

  public void setMqQueuesTotal(final int mqQueuesTotal) {
    this.mqQueuesTotal = mqQueuesTotal;
  }

  public long getMqMessagesReady() {
    return mqMessagesReady;
  }

  public void setMqMessagesReady(final long mqMessagesReady) {
    this.mqMessagesReady = mqMessagesReady;
  }

  public long getMqMessagesUnacked() {
    return mqMessagesUnacked;
  }

  public void setMqMessagesUnacked(final long mqMessagesUnacked) {
    this.mqMessagesUnacked = mqMessagesUnacked;
  }

  public long getMqDlqMessages() {
    return mqDlqMessages;
  }

  public void setMqDlqMessages(final long mqDlqMessages) {
    this.mqDlqMessages = mqDlqMessages;
  }

  public long getOutboxPending() {
    return outboxPending;
  }

  public void setOutboxPending(final long outboxPending) {
    this.outboxPending = outboxPending;
  }

  public long getOutboxDead() {
    return outboxDead;
  }

  public void setOutboxDead(final long outboxDead) {
    this.outboxDead = outboxDead;
  }

  public String getPayloadJson() {
    return payloadJson;
  }

  public void setPayloadJson(final String payloadJson) {
    this.payloadJson = payloadJson;
  }
}
