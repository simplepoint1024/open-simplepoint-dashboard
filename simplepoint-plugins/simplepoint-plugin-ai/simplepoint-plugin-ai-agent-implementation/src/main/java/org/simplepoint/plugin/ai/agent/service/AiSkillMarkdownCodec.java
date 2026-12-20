package org.simplepoint.plugin.ai.agent.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.simplepoint.plugin.ai.agent.api.AiAgentErrorCode;
import org.simplepoint.plugin.ai.agent.api.AiAgentException;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.SkillSaveCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.SkillView;

/**
 * Parses and exports standard {@code SKILL.md} documents with YAML frontmatter ({@code name},
 * {@code code}, {@code description}, {@code category}, {@code version}, {@code triggers},
 * {@code tools}, {@code tags}) and Markdown SOP body.
 */
public final class AiSkillMarkdownCodec {

  private AiSkillMarkdownCodec() {}

  /** Parses a standard {@code SKILL.md} document into a {@link SkillSaveCommand}. */
  public static SkillSaveCommand parse(final String rawMarkdown) {
    if (rawMarkdown == null || rawMarkdown.isBlank()) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "SKILL.md 内容不能为空");
    }
    String normalized = rawMarkdown.replace("\r\n", "\n").replace('\r', '\n').trim();
    Map<String, String> scalars = new LinkedHashMap<>();
    Map<String, List<String>> lists = new LinkedHashMap<>();
    String body = normalized;

    if (normalized.startsWith("---\n") || normalized.equals("---")) {
      int closing = normalized.indexOf("\n---", 3);
      if (closing > 0) {
        String frontmatter = normalized.substring(4, closing);
        body = normalized.substring(closing + 4).trim();
        parseFrontmatter(frontmatter, scalars, lists);
      }
    }

    String name = firstNonBlank(scalars.get("name"), extractFirstHeading(body), "导入技能");
    String code = firstNonBlank(scalars.get("code"), slugify(name));
    String description = scalars.getOrDefault("description", "");
    String category = scalars.getOrDefault("category", "CUSTOM").toUpperCase(Locale.ROOT);
    String version = firstNonBlank(scalars.get("version"), "1.0.0");
    List<String> triggers = mergeList(lists.get("triggers"), scalars.get("triggers"));
    List<String> tools = mergeList(lists.get("tools"), scalars.get("tools"));
    List<String> tags = mergeList(lists.get("tags"), scalars.get("tags"));

    if (body.isBlank()) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "SKILL.md 缺少正文指令内容");
    }

    return new SkillSaveCommand(
        code,
        name,
        description.isBlank() ? null : description,
        category,
        version,
        "PUBLISHED",
        triggers,
        body,
        tools,
        List.of(),
        null,
        null,
        tags,
        true);
  }

  /** Serializes a {@link SkillView} into a portable standard {@code SKILL.md} document. */
  public static String serialize(final SkillView skill) {
    StringBuilder sb = new StringBuilder();
    sb.append("---\n");
    sb.append("name: ").append(escapeYaml(skill.name())).append('\n');
    sb.append("code: ").append(escapeYaml(skill.code())).append('\n');
    if (skill.description() != null && !skill.description().isBlank()) {
      sb.append("description: ").append(escapeYaml(skill.description())).append('\n');
    }
    sb.append("category: ").append(skill.category()).append('\n');
    sb.append("version: ").append(skill.skillVersion()).append('\n');
    appendYamlList(sb, "triggers", skill.triggerHints());
    appendYamlList(sb, "tools", skill.boundToolCodes());
    appendYamlList(sb, "tags", skill.tags());
    sb.append("---\n\n");
    sb.append(skill.instructionsMarkdown() == null ? "" : skill.instructionsMarkdown().trim());
    sb.append('\n');
    return sb.toString();
  }

  private static void parseFrontmatter(
      final String frontmatter,
      final Map<String, String> scalars,
      final Map<String, List<String>> lists) {
    String currentListKey = null;
    for (String rawLine : frontmatter.split("\n")) {
      String trimmed = rawLine.trim();
      if (trimmed.isEmpty() || trimmed.startsWith("#")) {
        continue;
      }
      if (trimmed.startsWith("- ") && currentListKey != null) {
        String item = unquote(trimmed.substring(2).trim());
        if (!item.isEmpty()) {
          lists.computeIfAbsent(currentListKey, ignored -> new ArrayList<>()).add(item);
        }
        continue;
      }
      int colon = rawLine.indexOf(':');
      if (colon > 0) {
        String key = rawLine.substring(0, colon).trim().toLowerCase(Locale.ROOT);
        String val = rawLine.substring(colon + 1).trim();
        if (val.isEmpty()) {
          currentListKey = key;
        } else if (val.startsWith("[") && val.endsWith("]")) {
          currentListKey = null;
          String inner = val.substring(1, val.length() - 1);
          List<String> items = new ArrayList<>();
          for (String part : inner.split(",")) {
            String clean = unquote(part.trim());
            if (!clean.isEmpty()) {
              items.add(clean);
            }
          }
          lists.put(key, items);
        } else {
          currentListKey = null;
          scalars.put(key, unquote(val));
        }
      }
    }
  }

  private static void appendYamlList(
      final StringBuilder sb, final String key, final List<String> values) {
    if (values == null || values.isEmpty()) {
      return;
    }
    sb.append(key).append(":\n");
    for (String v : values) {
      if (v != null && !v.isBlank()) {
        sb.append("  - ").append(escapeYaml(v.trim())).append('\n');
      }
    }
  }

  private static String escapeYaml(final String value) {
    String clean = value.replace("\n", " ").trim();
    if (clean.contains(":") || clean.contains("#") || clean.startsWith("-") || clean.contains("\"")) {
      return "\"" + clean.replace("\"", "\\\"") + "\"";
    }
    return clean;
  }

  private static String unquote(final String value) {
    if (value.length() >= 2
        && ((value.startsWith("\"") && value.endsWith("\""))
            || (value.startsWith("'") && value.endsWith("'")))) {
      return value.substring(1, value.length() - 1).replace("\\\"", "\"");
    }
    return value;
  }

  private static List<String> mergeList(final List<String> list, final String scalar) {
    List<String> out = new ArrayList<>();
    if (list != null) {
      out.addAll(list);
    }
    if (scalar != null && !scalar.isBlank()) {
      for (String part : scalar.split("[,，]")) {
        String clean = part.trim();
        if (!clean.isEmpty() && !out.contains(clean)) {
          out.add(clean);
        }
      }
    }
    return out;
  }

  private static String extractFirstHeading(final String body) {
    for (String line : body.split("\n")) {
      String trimmed = line.trim();
      if (trimmed.startsWith("# ")) {
        return trimmed.substring(2).trim();
      }
    }
    return null;
  }

  private static String slugify(final String text) {
    String clean = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]+", "-").replaceAll("^-+|-+$", "");
    return clean.isBlank() ? "skill-" + Long.toHexString(System.currentTimeMillis()) : clean;
  }

  private static String firstNonBlank(final String... vals) {
    for (String v : vals) {
      if (v != null && !v.isBlank()) {
        return v.trim();
      }
    }
    return "";
  }
}
