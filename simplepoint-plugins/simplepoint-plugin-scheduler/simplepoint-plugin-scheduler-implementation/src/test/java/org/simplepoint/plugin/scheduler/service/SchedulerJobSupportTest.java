package org.simplepoint.plugin.scheduler.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.scheduler.api.error.SchedulerErrorCode;
import org.simplepoint.plugin.scheduler.api.error.SchedulerException;
import org.simplepoint.plugin.scheduler.api.model.HolidayPolicy;
import org.simplepoint.plugin.scheduler.api.model.ScheduleMode;
import org.simplepoint.plugin.scheduler.api.model.ScheduleRuleSpec;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobCommand;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobHandlerType;
import org.simplepoint.plugin.scheduler.api.model.SchedulerScope;

class SchedulerJobSupportTest {

  private static final ScheduleRuleSpec VALID_RULE =
      new ScheduleRuleSpec(
          ScheduleMode.INTERVAL,
          null,
          null,
          3600,
          "Asia/Shanghai",
          null,
          HolidayPolicy.RUN,
          null,
          null);

  @Test
  void rejectsInvoiceRedFlushPatrolForPlatformScopeButAllowsTenantScope() {
    ScheduledJobCommand command =
        new ScheduledJobCommand(
            "invoice-red-flush-patrol",
            "发票红冲定时巡检",
            "定时巡检已核销发票的红冲/作废风险",
            ScheduledJobHandlerType.INVOICE_RED_FLUSH_PATROL,
            Map.of(),
            VALID_RULE,
            2,
            60,
            5,
            Boolean.TRUE);

    assertThatThrownBy(() -> SchedulerJobSupport.validateCommand(SchedulerScope.PLATFORM, command))
        .isInstanceOf(SchedulerException.class)
        .extracting(ex -> ((SchedulerException) ex).errorCode())
        .isEqualTo(SchedulerErrorCode.JOB_INVALID);

    assertThatCode(() -> SchedulerJobSupport.validateCommand(SchedulerScope.TENANT, command))
        .doesNotThrowAnyException();
  }

  @Test
  void rejectsPlatformBuiltinForTenantScope() {
    ScheduledJobCommand command =
        new ScheduledJobCommand(
            "builtin-prune",
            "平台内置维护",
            null,
            ScheduledJobHandlerType.PLATFORM_BUILTIN,
            Map.of(),
            VALID_RULE,
            1,
            60,
            5,
            Boolean.TRUE);

    assertThatThrownBy(() -> SchedulerJobSupport.validateCommand(SchedulerScope.TENANT, command))
        .isInstanceOf(SchedulerException.class)
        .extracting(ex -> ((SchedulerException) ex).errorCode())
        .isEqualTo(SchedulerErrorCode.ACCESS_DENIED);
  }

  @Test
  void allowsContentLifecycleForBothTenantAndPlatformScopes() {
    ScheduledJobCommand command =
        new ScheduledJobCommand(
            "content-lifecycle-publish",
            "定时发布企业公告",
            "企业内容中心定时生命周期任务",
            ScheduledJobHandlerType.CONTENT_LIFECYCLE,
            Map.of("contentType", "ANNOUNCEMENT", "contentId", "ann-1", "action", "PUBLISH"),
            VALID_RULE,
            2,
            60,
            5,
            Boolean.TRUE);

    assertThatCode(() -> SchedulerJobSupport.validateCommand(SchedulerScope.TENANT, command))
        .doesNotThrowAnyException();
    assertThatCode(() -> SchedulerJobSupport.validateCommand(SchedulerScope.PLATFORM, command))
        .doesNotThrowAnyException();
  }
}
