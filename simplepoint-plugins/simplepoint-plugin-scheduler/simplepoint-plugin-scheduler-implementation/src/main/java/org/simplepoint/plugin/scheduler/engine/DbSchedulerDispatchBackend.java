package org.simplepoint.plugin.scheduler.engine;

import com.github.kagkarlsson.scheduler.Scheduler;
import com.github.kagkarlsson.scheduler.SchedulerName;
import com.github.kagkarlsson.scheduler.exceptions.TaskInstanceException;
import com.github.kagkarlsson.scheduler.serializer.JacksonSerializer;
import com.github.kagkarlsson.scheduler.task.helper.OneTimeTask;
import com.github.kagkarlsson.scheduler.task.helper.Tasks;
import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.BiConsumer;
import javax.sql.DataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;

/**
 * Owns a single {@code db-scheduler} engine bound explicitly to the scheduler module's DataSource.
 *
 * <p>Never creates or alters DDL, uses JSON serialization via {@link JacksonSerializer}, and stops
 * cleanly via Spring {@link SmartLifecycle}.
 */
@Slf4j
public class DbSchedulerDispatchBackend implements SchedulerDispatchBackend, SmartLifecycle {

  public static final String TABLE_NAME = "sp_scheduler_tasks";
  public static final String TASK_NAME = "sp.scheduler.dispatch";

  private final OneTimeTask<SchedulerTaskPayload> dispatchTask;
  private final Scheduler scheduler;
  private final String nodeName;
  private final boolean startPolling;
  private volatile boolean running;

  /** Creates a db-scheduler instance bound to the owning module's JDBC DataSource. */
  public DbSchedulerDispatchBackend(
      final DataSource dataSource,
      final int threads,
      final int pollingIntervalSeconds,
      final boolean startPolling,
      final BiConsumer<SchedulerTaskPayload, Instant> handler) {
    this.nodeName = resolveNodeName();
    this.startPolling = startPolling;
    this.dispatchTask =
        Tasks.oneTime(TASK_NAME, SchedulerTaskPayload.class)
            .execute(
                (taskInstance, executionContext) -> {
                  SchedulerTaskPayload payload = taskInstance.getData();
                  Instant scheduledAt = executionContext.getExecution().executionTime;
                  handler.accept(payload, scheduledAt);
                });
    this.scheduler =
        Scheduler.create(dataSource, dispatchTask)
            .tableName(TABLE_NAME)
            .serializer(new JacksonSerializer())
            .schedulerName(new SchedulerName.Fixed(nodeName))
            .threads(threads)
            .pollingInterval(Duration.ofSeconds(pollingIntervalSeconds))
            .heartbeatInterval(Duration.ofSeconds(30))
            .shutdownMaxWait(Duration.ofSeconds(15))
            .build();
  }

  @Override
  public void schedule(
      final String instanceId, final SchedulerTaskPayload payload, final Instant executionTime) {
    cancel(instanceId);
    scheduler.schedule(dispatchTask.instance(instanceId, payload), executionTime);
  }

  @Override
  public void cancel(final String instanceId) {
    try {
      scheduler.cancel(dispatchTask.instance(instanceId));
    } catch (TaskInstanceException ignored) {
      // Absent or already completed instance is a safe idempotent no-op.
    }
  }

  @Override
  public String nodeName() {
    return nodeName;
  }

  @Override
  public void start() {
    if (!running && startPolling) {
      scheduler.start();
      running = true;
      log.info("SimplePoint db-scheduler started on node {} (table={})", nodeName, TABLE_NAME);
    }
  }

  @Override
  public void stop() {
    if (running) {
      running = false;
      scheduler.stop();
      log.info("SimplePoint db-scheduler stopped cleanly on node {}", nodeName);
    }
  }

  @Override
  public boolean isRunning() {
    return running;
  }

  @Override
  public int getPhase() {
    return Integer.MAX_VALUE - 100;
  }

  private static String resolveNodeName() {
    try {
      String host = InetAddress.getLocalHost().getHostName();
      return (host == null || host.isBlank() ? "scheduler" : host)
          + "-"
          + UUID.randomUUID().toString().substring(0, 8);
    } catch (Exception ignored) {
      return "scheduler-" + UUID.randomUUID().toString().substring(0, 8);
    }
  }
}
