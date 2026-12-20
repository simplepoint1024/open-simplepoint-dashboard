/*
 * Copyright (c) 2026 SimplePoint
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.events.rabbit;

import java.util.ArrayList;
import java.util.List;
import org.simplepoint.events.api.EventHandler;
import org.simplepoint.events.jdbc.EventCodec;
import org.simplepoint.events.jdbc.JdbcEventStore;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.ImmediateRequeueAmqpException;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareMessageListener;

/** Builds manual-ACK RabbitMQ listener containers for a module's durable event subscriptions. */
public final class RabbitEventListeners {
  private RabbitEventListeners() {}

  /**
   * Builds receivers for one immutable logical owner; the caller owns lifecycle and connections.
   */
  public static EventListenerGroup listeners(
      ConnectionFactory factory,
      JdbcEventStore store,
      EventCodec codec,
      List<EventHandler> handlers,
      String owner,
      boolean declareTopology) {
    List<SimpleMessageListenerContainer> containers = new ArrayList<>();
    for (EventHandler handler : handlers) {
      SimpleMessageListenerContainer container = new SimpleMessageListenerContainer(factory);
      container.setQueueNames(queueName(owner, handler.subscription().id()));
      container.setAcknowledgeMode(AcknowledgeMode.MANUAL);
      container.setPrefetchCount(8);
      container.setConcurrentConsumers(1);
      container.setMaxConcurrentConsumers(2);
      container.setAutoDeclare(declareTopology && handler.subscription().tenantId() == null);
      container.setMissingQueuesFatal(false);
      container.setDefaultRequeueRejected(true);
      container.setErrorHandler(
          error ->
              LoggerFactory.getLogger(RabbitEventListeners.class)
                  .warn("Event receipt deferred ({})", error.getClass().getSimpleName()));
      RabbitEventReceiver receiver = new RabbitEventReceiver(handler.subscription(), store, codec);
      container.setMessageListener(
          (ChannelAwareMessageListener)
              (message, channel) -> {
                try {
                  receiver.onMessage(message, channel);
                } catch (RuntimeException ex) {
                  // Bound redelivery load during a local database outage; no ACK has been issued.
                  Thread.sleep(1000);
                  throw new ImmediateRequeueAmqpException("Event reception unavailable", ex);
                }
              });
      containers.add(container);
    }
    return new EventListenerGroup(containers);
  }

  /** Stable per-owner subscriber queue shared by replicas. */
  public static String queueName(String owner, String subscription) {
    return "sp.events." + owner + "." + subscription;
  }
}
