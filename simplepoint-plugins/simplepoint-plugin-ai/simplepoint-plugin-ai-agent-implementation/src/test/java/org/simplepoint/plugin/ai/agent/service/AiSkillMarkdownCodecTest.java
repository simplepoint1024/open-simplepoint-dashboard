package org.simplepoint.plugin.ai.agent.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.ai.agent.api.AiAgentException;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.SkillSaveCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.SkillView;

class AiSkillMarkdownCodecTest {

  @Test
  void roundTripsStandardSkillMarkdownWithYamlFrontmatter() {
    SkillView skill =
        new SkillView(
            "skill-1",
            "TENANT",
            "tenant-1",
            "expense-policy-audit",
            "差旅费用合规审查",
            "按公司最新差旅制度核对报销明细并标出超标项",
            "FINANCE",
            "1.2.0",
            "PUBLISHED",
            List.of("报销审核", "差旅超标"),
            "# 差旅费用审查步骤\n\n1. 调用 `content_search_policies` 查最新制度。\n2. 对比单据金额给出结论。",
            List.of("content_search_policies", "app_query_records"),
            List.of(),
            null,
            null,
            List.of("finance", "compliance"),
            true,
            false,
            "Admin",
            Instant.now(),
            Instant.now());

    String exported = AiSkillMarkdownCodec.serialize(skill);
    assertTrue(exported.startsWith("---\n"));
    assertTrue(exported.contains("code: expense-policy-audit"));
    assertTrue(exported.contains("- content_search_policies"));

    SkillSaveCommand parsed = AiSkillMarkdownCodec.parse(exported);
    assertEquals("expense-policy-audit", parsed.code());
    assertEquals("差旅费用合规审查", parsed.name());
    assertEquals("FINANCE", parsed.category());
    assertEquals("1.2.0", parsed.skillVersion());
    assertEquals(List.of("报销审核", "差旅超标"), parsed.triggerHints());
    assertEquals(List.of("content_search_policies", "app_query_records"), parsed.boundToolCodes());
    assertEquals(List.of("finance", "compliance"), parsed.tags());
    assertTrue(parsed.instructionsMarkdown().contains("差旅费用审查步骤"));
  }

  @Test
  void rejectsEmptyOrBodylessSkillMarkdown() {
    assertThrows(AiAgentException.class, () -> AiSkillMarkdownCodec.parse(""));
    assertThrows(
        AiAgentException.class,
        () -> AiSkillMarkdownCodec.parse("---\nname: Empty Body\n---\n   "));
  }
}
