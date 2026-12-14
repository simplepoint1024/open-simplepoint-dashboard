package org.simplepoint.plugin.ai.mcp.api.model;

import java.util.List;
import java.util.Map;

/** Transport DTOs for the RBAC-governed built-in SimplePoint platform MCP server. */
public final class PlatformMcpModels {

  private PlatformMcpModels() {}

  /** Metadata describing one governed built-in platform tool. */
  public record PlatformToolDescriptor(
      String name,
      String title,
      String description,
      Map<String, Object> inputSchema,
      List<String> requiredAuthorities,
      boolean readOnly) {}

  /** Standard MCP content block. */
  public record ToolContentBlock(String type, String text) {}

  /** Standard MCP tool call result envelope. */
  public record PlatformToolCallResult(
      List<ToolContentBlock> content,
      Map<String, Object> structuredContent,
      boolean isError) {}
}
