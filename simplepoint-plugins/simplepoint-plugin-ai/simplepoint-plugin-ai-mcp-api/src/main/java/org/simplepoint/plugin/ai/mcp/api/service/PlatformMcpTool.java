package org.simplepoint.plugin.ai.mcp.api.service;

import java.util.List;
import java.util.Map;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.plugin.ai.mcp.api.model.PlatformMcpModels.PlatformToolDescriptor;

/** SPI for contributing RBAC-governed SimplePoint domain tools to the built-in platform MCP server. */
public interface PlatformMcpTool {

  /** Descriptor including unique tool name, JSON schema, and required authorities. */
  PlatformToolDescriptor descriptor();

  /** Executes the tool strictly inside the caller's verified authorization context. */
  Map<String, Object> execute(Map<String, Object> arguments, AuthorizationContext context);

  /** Authorities any one of which permits invoking this tool (administrators always permitted). */
  default List<String> requiredAuthorities() {
    return descriptor().requiredAuthorities();
  }
}
