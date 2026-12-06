package org.simplepoint.api.numbering;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.HashMap;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.numbering.SerialNumberRule.Mode;
import org.simplepoint.api.numbering.SerialNumberRule.Reset;

class SerialNumberFormatTest {
  @Test
  void formatsPeriodAndTimestampInTheSameZoneAndRestartsAtTheConfiguredNumber() {
    var rule = new SerialNumberRule(1, Mode.CUSTOM, "采购-{date:yyyyMMdd}-{seq:4}", Reset.DAY, "Asia/Shanghai", 7);
    var counters = new HashMap<String, Long>();
    SerialNumberFormat.Counter next = (period, minimum) -> counters.compute(period,
        (key, prior) -> prior == null ? minimum : Math.max(minimum, prior + 1));

    assertThat(SerialNumberFormat.generate(rule, Instant.parse("2026-12-03T15:59:59Z"), next)).isEqualTo("采购-20261203-0007");
    assertThat(SerialNumberFormat.generate(rule, Instant.parse("2026-12-03T15:59:59Z"), next)).isEqualTo("采购-20261203-0008");
    assertThat(SerialNumberFormat.generate(rule, Instant.parse("2026-12-03T16:00:00Z"), next)).isEqualTo("采购-20261204-0007");
  }

  @Test
  void rejectsUnsupportedPlaceholdersAndTemplatesThatWouldRepeatOnReset() {
    for (String pattern : new String[] {"{seq:4}", "{date:yyMMdd}-{seq:4}",
        "{date:yyyyMMdd}-{seq:4}-{seq:5}", "{date:yyyyMMdd}-{script:exec}", "{date:yyyyMMdd}\n{seq:4}"}) {
      assertThatThrownBy(() -> new SerialNumberRule(1, Mode.CUSTOM, pattern, Reset.DAY, "UTC", 1))
          .isInstanceOf(IllegalArgumentException.class);
    }
  }
}
