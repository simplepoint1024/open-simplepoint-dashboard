package org.simplepoint.plugin.ai.mcp.api.service;

import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.ai.mcp.api.model.PlatformMcpModels.PlatformToolCallResult;
import org.simplepoint.plugin.ai.mcp.api.model.PlatformMcpModels.PlatformToolDescriptor;

/** Service contract for the RBAC-governed built-in SimplePoint platform MCP server. */
public interface PlatformMcpService {

  /** Lists only the built-in platform MCP tools the current authenticated caller is authorized to use. */
  List<PlatformToolDescriptor> listAuthorizedTools();

  /** Invokes a built-in platform MCP tool after enforcing the caller's RBAC & workspace scope. */
  PlatformToolCallResult callTool(String name, Map<String, Object> arguments);

  /** Handles a standard Streamable HTTP MCP JSON-RPC 2.0 request ({@code initialize}, {@code tools/list}, {@code tools/call}). */
  Map<String, Object> handleJsonRpc(Map<String, Object> request);
}
