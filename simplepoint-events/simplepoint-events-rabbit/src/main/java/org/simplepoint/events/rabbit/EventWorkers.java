/*
 * Copyright (c) 2026 SimplePoint
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.events.rabbit;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.simplepoint.events.jdbc.EventDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/** Separate bounded workers prevent broker unavailability from starving local event processing. */
public final class EventWorkers implements SmartLifecycle {
  private static final Logger LOG = LoggerFactory.getLogger(EventWorkers.class);
  private final EventDispatcher dispatcher;
  private final EventInfrastructureProperties properties;
  private List<Loop> loops = List.of();

  /** Creates independent bounded dispatch loops. */
  public EventWorkers(EventDispatcher dispatcher, EventInfrastructureProperties properties) {
    this.dispatcher = dispatcher;
    this.properties = properties;
  }

  @Override
  public synchronized void start() {
    if (!loops.isEmpty()) {
      return;
    }
    var inbox = new Loop("INBOX");
    var outbox = new Loop("OUTBOX");
    loops = List.of(inbox, outbox);
    dispatcher.readySignals(
        direction -> {
          if ("INBOX".equals(direction)) {
            inbox.wake();
          } else {
            outbox.wake();
          }
        });
    loops.forEach(Loop::poll);
  }

  @Override
  public synchronized void stop() {
    if (loops.isEmpty()) {
      return;
    }
    dispatcher.readySignals(null);
    var stopped = loops;
    loops = List.of();
    stopped.forEach(loop -> loop.executor.shutdown());
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    try {
      for (var loop : stopped) {
        long remaining = Math.max(0, deadline - System.nanoTime());
        if (!loop.executor.awaitTermination(remaining, TimeUnit.NANOSECONDS)) {
          loop.executor.shutdownNow();
        }
      }
    } catch (InterruptedException interrupted) {
      stopped.forEach(loop -> loop.executor.shutdownNow());
      Thread.currentThread().interrupt();
    }
  }

  @Override
  public synchronized boolean isRunning() {
    return !loops.isEmpty();
  }

  private final class Loop {
    private final String direction;
    private final ScheduledExecutorService executor;
    private final AtomicBoolean wakeQueued = new AtomicBoolean();

    private Loop(String direction) {
      this.direction = direction;
      executor =
          Executors.newSingleThreadScheduledExecutor(
              Thread.ofPlatform()
                  .name("platform-events-" + direction.toLowerCase(Locale.ROOT))
                  .daemon()
                  .factory());
    }

    private void poll() {
      executor.scheduleWithFixedDelay(
          this::drain, 0, properties.getDispatchDelay().toMillis(), TimeUnit.MILLISECONDS);
    }

    private void wake() {
      if (!wakeQueued.compareAndSet(false, true)) {
        return;
      }
      try {
        executor.execute(
            () -> {
              wakeQueued.set(false);
              drain();
            });
      } catch (RejectedExecutionException stopped) {
        wakeQueued.set(false);
      }
    }

    private void drain() {
      try {
        int batch = properties.getBatchSize();
        if (dispatcher.dispatch(direction, batch) == batch) {
          wake();
        }
      } catch (RuntimeException ex) {
        LOG.warn("Event worker {} deferred ({})", direction, ex.getClass().getSimpleName());
      }
    }
  }
}
