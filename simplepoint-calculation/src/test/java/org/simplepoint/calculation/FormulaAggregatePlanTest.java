package org.simplepoint.calculation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FormulaAggregatePlanTest {
  @Test
  void evaluationDiagnosticsIdentifyTheFailingFieldAndRowWithoutInputValues() {
    var plan =
        new FormulaAggregatePlan(
            new FormulaEngine(),
            new FormulaAggregatePlan.Scope(Set.of(), Map.of("total", "SUM([lines.amount])")),
            Map.of(
                "lines",
                new FormulaAggregatePlan.Scope(
                    Set.of("quantity"), Map.of("amount", "1/[quantity]"))));
    var failure =
        assertThrows(
            FormulaException.class,
            () ->
                plan.evaluate(
                    Map.of(),
                    Map.of("lines", List.of(Map.of("quantity", 2), Map.of("quantity", 0)))));
    assertEquals("DIV_ZERO", failure.code());
    assertEquals("lines", failure.scope());
    assertEquals("amount", failure.field());
    assertEquals(1, failure.row());
    assertEquals("DIV_ZERO", failure.getMessage());
    assertEquals("amount", failure.atField("parent", "total", null).field());
  }

  @Test
  void appliesHostResultSemanticsBeforeDependentExpressionsAndFreezesOutputs() {
    var plan =
        new FormulaAggregatePlan(
            new FormulaEngine(),
            new FormulaAggregatePlan.Scope(Set.of(), Map.of("total", "SUM([lines.amount])")),
            Map.of(
                "lines",
                new FormulaAggregatePlan.Scope(Set.of("price"), Map.of("amount", "[price]/3"))),
            (scope, field, value) ->
                ((BigDecimal) value).setScale(2, java.math.RoundingMode.HALF_UP));
    var result =
        plan.evaluate(Map.of(), Map.of("lines", List.of(Map.of("price", 1), Map.of("price", 1))));
    assertEquals(new BigDecimal("0.66"), result.parent().get("total"));
    assertThrows(UnsupportedOperationException.class, () -> result.parent().put("total", 9));
    var items = new java.util.ArrayList<>(List.of("kept"));
    var list =
        new FormulaAggregatePlan(
                new FormulaEngine(),
                new FormulaAggregatePlan.Scope(Set.of(), Map.of("value", "1")),
                Map.of(),
                (scope, field, value) -> items)
            .evaluate(Map.of(), Map.of());
    items.clear();
    assertEquals(List.of("kept"), list.parent().get("value"));
  }

  @Test
  void hostAdaptersCannotBypassValueEnvelope() {
    var plan =
        new FormulaAggregatePlan(
            new FormulaEngine(),
            new FormulaAggregatePlan.Scope(Set.of(), Map.of("value", "1")),
            Map.of(),
            (scope, field, value) -> new Object());
    assertEquals(
        "TYPE",
        assertThrows(FormulaException.class, () -> plan.evaluate(Map.of(), Map.of())).code());
  }

  @Test
  void computesDetailAmountsThenParentTotalsWithoutChangingInputs() {
    var plan =
        new FormulaAggregatePlan(
            new FormulaEngine(),
            new FormulaAggregatePlan.Scope(Set.of("rate"), Map.of("total", "SUM([items.amount])")),
            Map.of(
                "items",
                new FormulaAggregatePlan.Scope(
                    Set.of("price", "quantity"),
                    Map.of("amount", "[price]*[quantity]*[parent.rate]"))));
    var rows = List.of(Map.of("price", 10, "quantity", 2), Map.of("price", 15, "quantity", 3));
    var result = plan.evaluate(Map.of("rate", new BigDecimal("0.8")), Map.of("items", rows));
    assertEquals(new BigDecimal("52.0"), result.parent().get("total"));
    assertEquals(new BigDecimal("16.0"), result.details().get("items").getFirst().get("amount"));
    assertEquals(Set.of("price", "quantity"), rows.getFirst().keySet());
    assertEquals(
        Set.of("items.amount", "items.price", "items.quantity", "parent.rate"),
        plan.dependencies().get("parent.total"));
    assertEquals(
        BigDecimal.ZERO,
        plan.evaluate(Map.of("rate", 1), Map.of("items", List.of())).parent().get("total"));
  }

  @Test
  void catchesCyclesAcrossParentAndDetailEvenBeforeRowsExist() {
    var failure =
        assertThrows(
            FormulaException.class,
            () ->
                new FormulaAggregatePlan(
                    new FormulaEngine(),
                    new FormulaAggregatePlan.Scope(
                        Set.of(), Map.of("total", "SUM([items.amount])")),
                    Map.of(
                        "items",
                        new FormulaAggregatePlan.Scope(
                            Set.of(), Map.of("amount", "[parent.total]*2")))));
    assertEquals("CIRCULAR_REFERENCE", failure.code());
  }

  @Test
  void rejectsForeignDetailReferencesAndForgedComputedValues() {
    assertEquals(
        "UNKNOWN_FIELD",
        assertThrows(
                FormulaException.class,
                () ->
                    new FormulaAggregatePlan(
                        new FormulaEngine(),
                        new FormulaAggregatePlan.Scope(Set.of(), Map.of()),
                        Map.of(
                            "items",
                            new FormulaAggregatePlan.Scope(
                                Set.of(), Map.of("amount", "[other.amount]")))))
            .code());
    var plan =
        new FormulaAggregatePlan(
            new FormulaEngine(),
            new FormulaAggregatePlan.Scope(Set.of(), Map.of("total", "1")),
            Map.of());
    assertEquals(
        "COMPUTED_WRITE",
        assertThrows(FormulaException.class, () -> plan.evaluate(Map.of("total", 999), Map.of()))
            .code());
  }

  @Test
  void sharesOneClockSnapshotAndBoundsAggregateOutput() {
    var ticks = new java.util.concurrent.atomic.AtomicInteger();
    var clock =
        new java.time.Clock() {
          @Override
          public java.time.ZoneId getZone() {
            return java.time.ZoneOffset.UTC;
          }

          @Override
          public java.time.Clock withZone(java.time.ZoneId zone) {
            return this;
          }

          @Override
          public java.time.Instant instant() {
            return java.time.Instant.EPOCH.plusSeconds(ticks.getAndIncrement());
          }
        };
    var engine = new FormulaEngine(StandardFunctions.all(), clock);
    var plan =
        new FormulaAggregatePlan(
            engine,
            new FormulaAggregatePlan.Scope(Set.of(), Map.of("at", "NOW()")),
            Map.of("rows", new FormulaAggregatePlan.Scope(Set.of(), Map.of("at", "NOW()"))));
    var result = plan.evaluate(Map.of(), Map.of("rows", List.of(Map.of(), Map.of())));
    assertEquals(result.parent().get("at"), result.details().get("rows").getFirst().get("at"));
    assertEquals(1, ticks.get());
    var bounded =
        new FormulaAggregatePlan(
            engine,
            new FormulaAggregatePlan.Scope(Set.of(), Map.of()),
            Map.of(
                "rows",
                new FormulaAggregatePlan.Scope(Set.of(), Map.of("large", "REPT(\"x\",65536)"))));
    assertEquals(
        "EVALUATION_LIMIT",
        assertThrows(
                FormulaException.class,
                () ->
                    bounded.evaluate(
                        Map.of(), Map.of("rows", java.util.Collections.nCopies(17, Map.of()))))
            .code());
  }

  @Test
  void rejectsScopeSizeDuplicateInvalidIdentifiersAndCompileErrorsWithFieldDiagnostics() {
    var tooManyInputs = new HashSet<String>();
    for (int i = 0; i <= 4096; i++) {
      tooManyInputs.add("f" + i);
    }
    assertEquals(
        "PLAN_SIZE",
        assertThrows(
                FormulaException.class, () -> new FormulaAggregatePlan.Scope(tooManyInputs, Map.of()))
            .code());

    var tooManyFormulas = new LinkedHashMap<String, String>();
    for (int i = 0; i <= 256; i++) {
      tooManyFormulas.put("c" + i, "1");
    }
    assertEquals(
        "PLAN_SIZE",
        assertThrows(
                FormulaException.class,
                () -> new FormulaAggregatePlan.Scope(Set.of(), tooManyFormulas))
            .code());

    assertEquals(
        "DUPLICATE_FIELD",
        assertThrows(
                FormulaException.class,
                () -> new FormulaAggregatePlan.Scope(Set.of("a"), Map.of("a", "1")))
            .code());

    for (String invalid : List.of("", "  ", "a".repeat(129), "a.b", "a\nb", "a\rb")) {
      assertEquals(
          "FIELD_ID",
          assertThrows(
                  FormulaException.class,
                  () -> new FormulaAggregatePlan.Scope(Set.of(invalid), Map.of()))
              .code(),
          "Expected FIELD_ID for: " + invalid);
    }

    var tooManyDetails = new LinkedHashMap<String, FormulaAggregatePlan.Scope>();
    for (int i = 0; i <= 32; i++) {
      tooManyDetails.put("d" + i, new FormulaAggregatePlan.Scope(Set.of(), Map.of()));
    }
    assertEquals(
        "PLAN_SIZE",
        assertThrows(
                FormulaException.class,
                () ->
                    new FormulaAggregatePlan(
                        new FormulaEngine(),
                        new FormulaAggregatePlan.Scope(Set.of(), Map.of()),
                        tooManyDetails))
            .code());

    assertEquals(
        "DUPLICATE_FIELD",
        assertThrows(
                FormulaException.class,
                () ->
                    new FormulaAggregatePlan(
                        new FormulaEngine(),
                        new FormulaAggregatePlan.Scope(Set.of(), Map.of()),
                        Map.of("parent", new FormulaAggregatePlan.Scope(Set.of(), Map.of()))))
            .code());

    var compileFailure =
        assertThrows(
            FormulaException.class,
            () ->
                new FormulaAggregatePlan(
                    new FormulaEngine(),
                    new FormulaAggregatePlan.Scope(Set.of(), Map.of("broken", "UNKNOWN_FN(1)")),
                    Map.of()));
    assertEquals("UNKNOWN_FUNCTION", compileFailure.code());
    assertEquals("parent", compileFailure.scope());
    assertEquals("broken", compileFailure.field());
    assertNull(compileFailure.row());

    assertEquals(
        "UNKNOWN_FIELD",
        assertThrows(
                FormulaException.class,
                () ->
                    new FormulaAggregatePlan(
                        new FormulaEngine(),
                        new FormulaAggregatePlan.Scope(Set.of(), Map.of("bad", "[a.b.c]")),
                        Map.of()))
            .code());
  }

  @Test
  void evaluatesParentSelfReferencesAndEnforcesInputAndBudgetLimits() {
    var plan =
        new FormulaAggregatePlan(
            new FormulaEngine(),
            new FormulaAggregatePlan.Scope(
                Set.of("base", "tax"),
                Map.of("subtotal", "[base]+[tax]", "grandTotal", "[parent.subtotal]*2")),
            Map.of("items", new FormulaAggregatePlan.Scope(Set.of("v"), Map.of("d", "[v]+1"))));
    var result = plan.evaluate(Map.of("base", 10, "tax", 5), Map.of("items", List.of()));
    assertEquals(new BigDecimal("15"), result.parent().get("subtotal"));
    assertEquals(new BigDecimal("30"), result.parent().get("grandTotal"));

    assertEquals(
        "UNKNOWN_COLLECTION",
        assertThrows(
                FormulaException.class,
                () -> plan.evaluate(Map.of("base", 10, "tax", 5), Map.of()))
            .code());

    assertEquals(
        "UNKNOWN_FIELD",
        assertThrows(
                FormulaException.class,
                () ->
                    plan.evaluate(
                        Map.of("base", 10, "tax", 5, "undeclared", 1), Map.of("items", List.of())))
            .code());

    var missingInput =
        assertThrows(
            FormulaException.class,
            () -> plan.evaluate(Map.of("base", 10), Map.of("items", List.of())));
    assertEquals("UNKNOWN_FIELD", missingInput.code());
    assertEquals("parent", missingInput.scope());
    assertEquals("subtotal", missingInput.field());

    assertEquals(
        "VALUE_SIZE",
        assertThrows(
                FormulaException.class,
                () ->
                    plan.evaluate(
                        Map.of("base", 10, "tax", 5),
                        Map.of("items", Collections.nCopies(10001, Map.of("v", 1)))))
            .code());

    var heavyWorkPlan =
        new FormulaAggregatePlan(
            new FormulaEngine(),
            new FormulaAggregatePlan.Scope(Set.of(), Map.of()),
            Map.of(
                "items",
                new FormulaAggregatePlan.Scope(
                    Set.of("v"),
                    Map.of("d", "[v]+1+2+3+4+5+6+7+8+9+10"))));
    assertEquals(
        "EVALUATION_LIMIT",
        assertThrows(
                FormulaException.class,
                () ->
                    heavyWorkPlan.evaluate(
                        Map.of(),
                        Map.of("items", Collections.nCopies(5000, Map.of("v", 1)))))
            .code());

    var hugeList = Collections.nCopies(10000, BigDecimal.ONE);
    var itemBudgetPlan =
        new FormulaAggregatePlan(
            new FormulaEngine(),
            new FormulaAggregatePlan.Scope(Set.of(), Map.of()),
            Map.of("rows", new FormulaAggregatePlan.Scope(Set.of(), Map.of("vals", "1"))),
            (scope, field, value) -> hugeList);
    assertEquals(
        "EVALUATION_LIMIT",
        assertThrows(
                FormulaException.class,
                () ->
                    itemBudgetPlan.evaluate(
                        Map.of(), Map.of("rows", Collections.nCopies(11, Map.of()))))
            .code());
  }
}
