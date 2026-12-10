package org.simplepoint.api.numbering;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** Bounded template language and generation facade shared by business modules and previews. */
public final class SerialNumberFormat {
  public static final int MAX_LENGTH = 120;
  private static final Instant SNOWFLAKE_EPOCH = Instant.parse("2015-01-01T00:00:00Z");
  private static final long SNOWFLAKE_MAX_TIME = (1L << 41) - 1;
  private static final Pattern PART = Pattern.compile("\\{([^{}]{1,32})}");
  private static final Pattern LITERAL = Pattern.compile("[\\p{L}\\p{N} _./-]*");
  private static final Map<String, Integer> DATES =
      Map.of(
          "yyyy",
          1,
          "yyyyMM",
          2,
          "yyyyMMdd",
          3,
          "yyyy-MM",
          2,
          "yyyy-MM-dd",
          3,
          "yyyyMMddHHmmss",
          3,
          "yyMM",
          0,
          "yyMMdd",
          0,
          "yyyyMMddHHmm",
          3);

  private SerialNumberFormat() {}

  /** Counter names are owned by the caller. The operation must be atomic within that scope. */
  @FunctionalInterface
  public interface Counter {
    /** Atomically returns the next counter value for the period, at least {@code minimum}. */
    long next(String period, long minimum);
  }

  /** Generates a serial number according to the rule at the given instant using the counter. */
  public static String generate(SerialNumberRule rule, Instant at, Counter counter) {
    return switch (rule.mode()) {
      case UUID -> UUID.randomUUID().toString();
      case SNOWFLAKE -> snowflake(at, counter);
      case CUSTOM -> {
        var value = at.atZone(ZoneId.of(rule.zone()));
        var compiled = compile(rule.expression(), rule.reset());
        String period =
            switch (rule.reset()) {
              case NEVER -> "all";
              case YEAR -> formatter("yyyy").format(value);
              case MONTH -> formatter("yyyyMM").format(value);
              case DAY -> formatter("yyyyMMdd").format(value);
            };
        long next = counter.next(period, rule.start());
        var result = new StringBuilder();
        for (var part : compiled) {
          if (part.width() > 0) {
            String digits = Long.toString(next);
            result.append("0".repeat(Math.max(0, part.width() - digits.length()))).append(digits);
          } else if (part.date()) {
            result.append(formatter(part.text()).format(value));
          } else {
            result.append(part.text());
          }
        }
        yield result.toString();
      }
    };
  }

  /** Largest possible output, including the full precision of the persisted counter. */
  public static int maximumLength(SerialNumberRule rule) {
    return switch (rule.mode()) {
      case UUID -> 36;
      case SNOWFLAKE -> 19;
      case CUSTOM -> length(compile(rule.expression(), rule.reset()));
    };
  }

  static List<Part> compile(String expression, SerialNumberRule.Reset reset) {
    if (expression == null || expression.isBlank() || expression.length() > 240) {
      throw invalid();
    }
    var matches = PART.matcher(expression);
    var parts = new ArrayList<Part>();
    int position = 0;
    int serial = 0;
    int datePrecision = 0;
    while (matches.find()) {
      addLiteral(parts, expression.substring(position, matches.start()));
      String token = matches.group(1);
      if (token.matches("seq:(?:[1-9]|1[0-8])")) {
        serial++;
        parts.add(new Part(null, false, Integer.parseInt(token.substring(4))));
      } else if (token.startsWith("date:") && DATES.containsKey(token.substring(5))) {
        String date = token.substring(5);
        datePrecision = Math.max(datePrecision, DATES.get(date));
        parts.add(new Part(date, true, 0));
      } else {
        throw invalid();
      }
      position = matches.end();
    }
    addLiteral(parts, expression.substring(position));
    if (serial != 1
        || datePrecision < reset.ordinal()
        || parts.size() > 16
        || length(parts) > MAX_LENGTH) {
      throw invalid();
    }
    return List.copyOf(parts);
  }

  private static void addLiteral(List<Part> parts, String literal) {
    if (!LITERAL.matcher(literal).matches()) {
      throw invalid();
    }
    if (!literal.isEmpty()) {
      parts.add(new Part(literal, false, 0));
    }
  }

  private static int length(List<Part> parts) {
    return parts.stream()
        .mapToInt(
            part -> part.width() > 0 ? 19 : part.text().codePointCount(0, part.text().length()))
        .sum();
  }

  private static String snowflake(Instant at, Counter counter) {
    long milliseconds = at.toEpochMilli() - SNOWFLAKE_EPOCH.toEpochMilli();
    if (milliseconds < 0 || milliseconds > SNOWFLAKE_MAX_TIME) {
      throw new IllegalStateException("Snowflake timestamp is outside its supported epoch");
    }
    // The transactional counter is one logical worker. It retains the last clock and sequence.
    long tick = counter.next("snowflake", milliseconds << 12);
    if ((tick >>> 12) > SNOWFLAKE_MAX_TIME) {
      throw new IllegalStateException("Snowflake epoch exhausted");
    }
    return Long.toString(((tick >>> 12) << 22) | (tick & 4095));
  }

  private static DateTimeFormatter formatter(String pattern) {
    return DateTimeFormatter.ofPattern(pattern, Locale.ROOT);
  }

  private static IllegalArgumentException invalid() {
    return new IllegalArgumentException("Invalid serial number expression or period");
  }

  record Part(String text, boolean date, int width) {}
}
