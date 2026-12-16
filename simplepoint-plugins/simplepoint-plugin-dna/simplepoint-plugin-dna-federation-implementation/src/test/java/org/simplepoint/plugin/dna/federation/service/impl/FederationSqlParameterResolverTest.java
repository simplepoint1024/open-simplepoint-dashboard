package org.simplepoint.plugin.dna.federation.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FederationSqlParameterResolverTest {

  @Test
  void shouldRewriteNamedColonAndDollarParametersWhileSkippingCastsAndStrings() {
    String sql =
        "SELECT id::text, ':ignored', '${ignored}' /* :comment */ FROM users "
            + "WHERE status = :status AND age >= ${minAge} -- :line_comment\n"
            + "AND region = :status";
    var resolved =
        FederationSqlParameterResolver.resolve(
            sql, null, Map.of("status", "ACTIVE", "minAge", 18));

    assertEquals(
        "SELECT id::text, ':ignored', '${ignored}' /* :comment */ FROM users "
            + "WHERE status = ? AND age >= ? -- :line_comment\n"
            + "AND region = ?",
        resolved.sql());
    assertEquals(List.of("ACTIVE", 18, "ACTIVE"), resolved.parameters());
  }

  @Test
  void shouldRejectMissingNamedParameter() {
    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                FederationSqlParameterResolver.resolve(
                    "SELECT * FROM t WHERE id = :missing", null, Map.of("other", 1)));
    assertEquals("缺少命名参数: missing", ex.getMessage());
  }
}
