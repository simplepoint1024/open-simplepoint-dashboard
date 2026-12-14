package org.simplepoint.plugin.attendance.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs nightly daily-ledger settlement across active attendance workspaces. */
@Component
public class AttendanceAutoSettlementScheduler {

  private static final Logger log = LoggerFactory.getLogger(AttendanceAutoSettlementScheduler.class);

  private final AttendanceServiceImpl attendanceService;
  private final boolean enabled;

  /** Creates the nightly attendance settlement scheduler. */
  public AttendanceAutoSettlementScheduler(
      final AttendanceServiceImpl attendanceService,
      @Value("${simplepoint.attendance.auto-settle.enabled:true}") final boolean enabled) {
    this.attendanceService = attendanceService;
    this.enabled = enabled;
  }

  /** Settles yesterday's attendance ledgers daily at 01:15 (configurable via cron property). */
  @Scheduled(cron = "${simplepoint.attendance.auto-settle.cron:0 15 1 * * *}")
  public void settleYesterday() {
    if (!enabled) {
      return;
    }
    try {
      int settled = attendanceService.settleYesterdayAcrossWorkspaces();
      if (settled > 0) {
        log.info("Settled {} attendance daily ledger records during nightly auto-settlement", settled);
      }
    } catch (RuntimeException ex) {
      log.warn("Nightly attendance daily-ledger auto-settlement failed: {}", ex.getMessage());
    }
  }
}
