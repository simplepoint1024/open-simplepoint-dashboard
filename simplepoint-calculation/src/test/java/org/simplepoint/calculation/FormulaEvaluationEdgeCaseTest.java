package org.simplepoint.calculation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FormulaEvaluationEdgeCaseTest {
  private final FormulaEngine engine =
      new FormulaEngine(
          StandardFunctions.all(),
          Clock.fixed(Instant.parse("2026-10-16T08:30:15Z"), ZoneOffset.UTC));

  private Object eval(String expression) {
    return engine.compile(expression).evaluate(Map.of());
  }

  private Object eval(String expression, Map<String, ?> inputs) {
    return engine.compile(expression).evaluate(inputs);
  }

  private void assertError(String code, Runnable action) {
    assertEquals(code, assertThrows(FormulaException.class, action::run).code());
  }

  @Test
  void syntaxRejectsOversizedExpressionsTokenFloodsAndDeepOrMassiveTreesAndReportsPosition() {
    assertError("EXPRESSION_SIZE", () -> FormulaSyntax.parse(null));
    assertError("EXPRESSION_SIZE", () -> FormulaSyntax.parse("   "));
    assertError("EXPRESSION_SIZE", () -> FormulaSyntax.parse("1".repeat(8193)));

    String manyTokens = "=1" + "+1".repeat(1025);
    assertTrue(manyTokens.length() <= 8192);
    assertError("EXPRESSION_SIZE", () -> FormulaSyntax.parse(manyTokens));

    FormulaNode deep = FormulaNode.leaf(FormulaNode.Kind.NUMBER, "1");
    for (int i = 0; i < 64; i++) {
      deep = new FormulaNode(FormulaNode.Kind.UNARY, "-", List.of(deep));
    }
    FormulaNode deepFinal = deep;
    assertError("EXPRESSION_DEPTH", () -> FormulaSyntax.validateSize(deepFinal));

    List<FormulaNode> leafGroup = Collections.nCopies(20, FormulaNode.leaf(FormulaNode.Kind.NUMBER, "1"));
    FormulaNode subCall = new FormulaNode(FormulaNode.Kind.CALL, "SUM", leafGroup);
    FormulaNode wide =
        new FormulaNode(FormulaNode.Kind.CALL, "SUM", Collections.nCopies(52, subCall));
    assertError("EXPRESSION_DEPTH", () -> FormulaSyntax.validateSize(wide));

    var syntaxError = assertThrows(FormulaException.class, () -> FormulaSyntax.parse("=1+\n@"));
    assertEquals("SYNTAX", syntaxError.code());
    assertEquals(2, syntaxError.line());
    assertEquals(0, syntaxError.column());
  }

  @Test
  void formulaNodeAndFunctionDescriptorsValidateStructuralInvariants() {
    assertError(
        "INVALID_AST",
        () -> FormulaNode.leaf(FormulaNode.Kind.STRING, "a".repeat(8193)));
    assertError(
        "INVALID_AST",
        () ->
            new FormulaNode(
                FormulaNode.Kind.CALL,
                "SUM",
                Collections.nCopies(257, FormulaNode.leaf(FormulaNode.Kind.NUMBER, "1"))));
    assertError("INVALID_AST", () -> new FormulaNode(FormulaNode.Kind.UNARY, "-", List.of()));
    assertError(
        "INVALID_AST",
        () ->
            new FormulaNode(
                FormulaNode.Kind.BINARY,
                "+",
                List.of(FormulaNode.leaf(FormulaNode.Kind.NUMBER, "1"))));
    assertError(
        "INVALID_AST",
        () ->
            new FormulaNode(
                FormulaNode.Kind.NUMBER,
                "1",
                List.of(FormulaNode.leaf(FormulaNode.Kind.NUMBER, "2"))));

    FormulaFunction.Body noop = args -> BigDecimal.ZERO;
    assertThrows(
        IllegalArgumentException.class,
        () -> new FormulaFunction(null, "CUSTOM", 0, 1, "NUMBER", List.of(), noop));
    assertThrows(
        IllegalArgumentException.class,
        () -> new FormulaFunction("bad_name", "CUSTOM", 0, 1, "NUMBER", List.of(), noop));
    assertThrows(
        IllegalArgumentException.class,
        () -> new FormulaFunction("NEG_MIN", "CUSTOM", -1, 1, "NUMBER", List.of(), noop));
    assertThrows(
        IllegalArgumentException.class,
        () -> new FormulaFunction("BAD_RANGE", "CUSTOM", 2, 1, "NUMBER", List.of(), noop));
    assertThrows(
        IllegalArgumentException.class,
        () -> new FormulaFunction("TOO_MANY", "CUSTOM", 0, 257, "NUMBER", List.of(), noop));
  }

  @Test
  void formulaValuesCoerceEdgeCasesAndEnforceNumericAndCollectionBounds() {
    assertEquals(BigDecimal.ZERO, FormulaValues.number(null));
    assertEquals(BigDecimal.ZERO, FormulaValues.number(""));
    assertEquals(BigDecimal.ONE, FormulaValues.number(Boolean.TRUE));
    assertEquals(BigDecimal.ZERO, FormulaValues.number(Boolean.FALSE));
    assertError("TYPE", () -> FormulaValues.number("1".repeat(257)));
    assertError("TYPE", () -> FormulaValues.number(LocalDate.of(2026, 10, 16)));
    assertError("NUMBER_RANGE", () -> FormulaValues.number(new BigDecimal("1" + "0".repeat(128))));
    assertError("NUMBER_RANGE", () -> FormulaValues.number(new BigDecimal("1e-129")));

    assertEquals("TRUE", FormulaValues.text(Boolean.TRUE));
    assertEquals("FALSE", FormulaValues.text(Boolean.FALSE));
    assertEquals("2026-10-16", FormulaValues.text(LocalDate.of(2026, 10, 16)));
    assertEquals("08:30:15", FormulaValues.text(LocalTime.of(8, 30, 15)));

    assertFalse(FormulaValues.bool(null));
    assertFalse(FormulaValues.bool(""));
    assertTrue(FormulaValues.bool("true"));
    assertFalse(FormulaValues.bool("FALSE"));

    assertError("NUMBER_RANGE", () -> FormulaValues.integer(new BigDecimal("1.5"), 0, 10));
    assertError("NUMBER_RANGE", () -> FormulaValues.integer(new BigDecimal("1e20"), 0, 10));

    var largeList = Collections.nCopies(5001, BigDecimal.ONE);
    assertError(
        "VALUE_SIZE",
        () -> eval("=SUM([a],[b])", Map.of("a", largeList, "b", largeList)));
  }

  @Test
  void engineSupportsCatalogUnaryPlusAllComparisonsTemporalValuesAndExceptionTranslation() {
    assertTrue(engine.functions().stream().anyMatch(f -> f.name().equals("SUM")));
    var compiled = engine.compile("=+5");
    assertEquals("=+(5)", compiled.expression());
    assertEquals(0, new BigDecimal("5").compareTo((BigDecimal) compiled.evaluate(Map.of())));

    // Null, numeric, boolean, LocalDate, LocalDateTime, LocalTime, and fallback comparisons
    assertEquals(true, eval("=NULL=NULL"));
    assertEquals(false, eval("=NULL<>NULL"));
    assertEquals(true, eval("=NULL=0"));
    assertEquals(true, eval("=0=NULL"));
    assertEquals(true, eval("=1<2"));
    assertEquals(false, eval("=2<1"));
    assertEquals(true, eval("=2<=2"));
    assertEquals(false, eval("=3<=2"));
    assertEquals(true, eval("=3>2"));
    assertEquals(false, eval("=2>3"));
    assertEquals(true, eval("=2>=2"));
    assertEquals(false, eval("=1>=2"));
    assertEquals(true, eval("=1<>2"));
    assertEquals(false, eval("=2<>2"));
    assertEquals(true, eval("=FALSE<TRUE"));
    assertEquals(true, eval("=TRUE<>FALSE"));
    assertEquals(true, eval("=\"FALSE\"<TRUE"));

    Map<String, Object> temporals =
        Map.of(
            "d1", LocalDate.of(2026, 10, 15),
            "d2", LocalDate.of(2026, 10, 16),
            "dt1", LocalDateTime.of(2026, 10, 15, 9, 0),
            "dt2", LocalDateTime.of(2026, 10, 16, 9, 0),
            "t1", LocalTime.of(8, 0),
            "t2", LocalTime.of(9, 30));
    assertEquals(true, eval("=[d1]<[d2]", temporals));
    assertEquals(false, eval("=[d2]<[d1]", temporals));
    assertEquals(true, eval("=[dt1]<[dt2]", temporals));
    assertEquals(true, eval("=[t1]<[t2]", temporals));
    assertEquals(true, eval("=[d1]=\"2026-10-15\"", temporals));
    assertEquals(true, eval("=[dt1]=\"2026-10-15T09:00\"", temporals));
    assertEquals(true, eval("=[t1]=\"08:00\"", temporals));

    // Extension ArithmeticException and DateTimeException are translated into stable FormulaException
    var customFunctions = new ArrayList<>(StandardFunctions.all());
    customFunctions.add(
        new FormulaFunction(
            "BOOM_ARITH",
            "CUSTOM",
            0,
            0,
            "NUMBER",
            List.of(),
            args -> {
              throw new ArithmeticException("overflow");
            }));
    customFunctions.add(
        new FormulaFunction(
            "BOOM_DATE",
            "CUSTOM",
            0,
            0,
            "DATE",
            List.of(),
            args -> {
              throw new DateTimeException("invalid date");
            }));
    var customEngine = new FormulaEngine(customFunctions, Clock.systemUTC());
    assertError("NUMBER_RANGE", () -> customEngine.compile("=BOOM_ARITH()").evaluate(Map.of()));
    assertError("DATE", () -> customEngine.compile("=BOOM_DATE()").evaluate(Map.of()));
  }

  @Test
  void engineEnforcesListSizeTotalItemsAndCharacterBudgets() {
    assertError(
        "VALUE_SIZE",
        () -> eval("=[x]", Map.of("x", Collections.nCopies(10001, BigDecimal.ONE))));

    var manyLists = new LinkedHashMap<String, Object>();
    var sumExpr = new StringBuilder("=");
    var listOf10k = Collections.nCopies(10000, BigDecimal.ONE);
    for (int i = 0; i < 11; i++) {
      manyLists.put("l" + i, listOf10k);
      if (i > 0) {
        sumExpr.append("+");
      }
      sumExpr.append("COUNT([l").append(i).append("])");
    }
    assertError("EVALUATION_LIMIT", () -> eval(sumExpr.toString(), manyLists));

    var manyStrings = new LinkedHashMap<String, Object>();
    var concatExpr = new StringBuilder("=COUNTA(");
    String block = "x".repeat(65536);
    for (int i = 0; i < 17; i++) {
      manyStrings.put("s" + i, block);
      if (i > 0) {
        concatExpr.append(",");
      }
      concatExpr.append("[s").append(i).append("]");
    }
    concatExpr.append(")");
    assertError("EVALUATION_LIMIT", () -> eval(concatExpr.toString(), manyStrings));
  }

  @Test
  void formulaPlanEnforcesSizeLimitsDuplicateFieldsAndMissingRuntimeInputs() {
    var tooManyExprs = new LinkedHashMap<String, String>();
    for (int i = 0; i <= 256; i++) {
      tooManyExprs.put("f" + i, "1");
    }
    assertError("PLAN_SIZE", () -> new FormulaPlan(engine, tooManyExprs, Set.of()));

    var tooManyInputs = new HashSet<String>();
    for (int i = 0; i <= 4096; i++) {
      tooManyInputs.add("i" + i);
    }
    assertError("PLAN_SIZE", () -> new FormulaPlan(engine, Map.of(), tooManyInputs));

    assertError("DUPLICATE_FIELD", () -> new FormulaPlan(engine, Map.of("a", "1"), Set.of("a")));

    var plan = new FormulaPlan(engine, Map.of("total", "[a]+[b]"), Set.of("a", "b"));
    assertError("UNKNOWN_FIELD", () -> plan.evaluate(Map.of("a", 1)));
  }

  @Test
  void standardFunctionsCoverFormattingPowerDateTimeSearchTextJoinSubstituteAndCalendarNulls() {
    var nullCalendarEngine =
        new FormulaEngine(
            StandardFunctions.all(null),
            Clock.fixed(Instant.parse("2026-10-16T08:30:15Z"), ZoneOffset.UTC));
    assertEquals(true, nullCalendarEngine.compile("=ISWORKDAY(\"2026-10-16\")").evaluate(Map.of()));
    assertEquals(
        true, nullCalendarEngine.compile("=ISWORKDAY(\"2026-10-16\",NULL)").evaluate(Map.of()));
    assertEquals(
        0,
        new BigDecimal("1")
            .compareTo(
                (BigDecimal)
                    nullCalendarEngine
                        .compile("=NETWORKDAYS(\"2026-10-16\",\"2026-10-16\",NULL)")
                        .evaluate(Map.of())));
    assertEquals(
        LocalDate.of(2026, 10, 19),
        nullCalendarEngine.compile("=WORKDAY(\"2026-10-16\",1,NULL)").evaluate(Map.of()));
    assertEquals(
        LocalDate.of(2026, 10, 19),
        nullCalendarEngine.compile("=WORKDAY(\"2026-10-16\",1)").evaluate(Map.of()));

    // WEEKDAY default return type and explicit NULL return type on both Sunday and weekday
    assertEquals(0, new BigDecimal("6").compareTo((BigDecimal) eval("=WEEKDAY(\"2026-10-16\")")));
    assertEquals(
        0, new BigDecimal("6").compareTo((BigDecimal) eval("=WEEKDAY(\"2026-10-16\",NULL)")));

    // POWER edge cases: 0^-1 -> DIV_ZERO, fractional exponent -> double pow, negative fractional -> NUMBER_RANGE
    assertError("DIV_ZERO", () -> eval("=POWER(0,-1)"));
    assertError("DIV_ZERO", () -> eval("=0^-2"));
    assertEquals(0, new BigDecimal("2").compareTo((BigDecimal) eval("=POWER(4,0.5)")));
    assertError("NUMBER_RANGE", () -> eval("=POWER(-1,0.5)"));

    // COUNT rethrows non-TYPE FormulaExceptions (e.g. NUMBER_RANGE on out-of-range numeric string)
    assertError("NUMBER_RANGE", () -> eval("=COUNT(\"1e129\")"));

    // SEARCH at end of string with empty needle & non-matching literal
    assertEquals(0, new BigDecimal("4").compareTo((BigDecimal) eval("=SEARCH(\"\",\"abc\",4)")));
    assertError("NOT_FOUND", () -> eval("=SEARCH(\"z\",\"abc\")"));

    // TEXT formatting for numbers, percentages, LocalDateTime -> LocalDate, and all date patterns
    assertEquals("12", eval("=TEXT(12.4,\"0\")"));
    assertEquals("25%", eval("=TEXT(0.25,\"0%\")"));
    assertEquals("25.5%", eval("=TEXT(0.255,\"0.0%\")"));
    assertEquals("2026-10-16", eval("=TEXT(NOW(),\"yyyy-mm-dd\")"));
    assertEquals("2026/10/16", eval("=TEXT(NOW(),\"yyyy/mm/dd\")"));
    assertEquals("2026", eval("=TEXT(\"2026-10-16\",\"yyyy\")"));
    assertEquals("10", eval("=TEXT(\"2026-10-16\",\"MM\")"));
    assertEquals("16", eval("=TEXT(\"2026-10-16\",\"dd\")"));
    assertEquals(0, new BigDecimal("2026").compareTo((BigDecimal) eval("=YEAR(NOW())")));

    // TEXTJOIN / CONCAT / SUBSTITUTE output size limits and selective occurrence replacement
    assertEquals("a-b-a", eval("=SUBSTITUTE(\"a-a-a\",\"a\",\"b\",2)"));
    var bigBlock = "x".repeat(40000);
    assertError(
        "VALUE_SIZE",
        () -> eval("=TEXTJOIN(\",\",TRUE,[a],[b])", Map.of("a", bigBlock, "b", bigBlock)));
    assertError(
        "VALUE_SIZE",
        () ->
            eval(
                "=TEXTJOIN(\",\",TRUE,[a],[b])",
                Map.of(
                    "a", Collections.nCopies(5001, "x"),
                    "b", Collections.nCopies(5000, "x"))));
    assertError(
        "VALUE_SIZE",
        () -> eval("=SUBSTITUTE(REPT(\"a\",2000),\"a\",REPT(\"b\",40))"));
  }
}
