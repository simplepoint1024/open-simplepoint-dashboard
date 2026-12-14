package org.simplepoint.plugin.ai.mcp.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.ai.mcp.api.constants.AiMcpPaths;
import org.simplepoint.plugin.ai.mcp.api.model.PlatformMcpModels.PlatformToolCallResult;
import org.simplepoint.plugin.ai.mcp.api.model.PlatformMcpModels.PlatformToolDescriptor;
import org.simplepoint.plugin.ai.mcp.api.service.PlatformMcpService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** RBAC-governed built-in SimplePoint platform MCP server endpoints. */
@RestController
@RequestMapping(AiMcpPaths.PLATFORM_MCP)
@PreAuthorize("isAuthenticated()")
@Tag(name = "内置平台 MCP 工具服务", description = "继承当前用户 RBAC 与工作空间隔离的平台内置 MCP JSON-RPC 2.0 端点")
public class AiPlatformMcpController {

  private final PlatformMcpService platformMcpService;

  /** Creates the built-in platform MCP controller. */
  public AiPlatformMcpController(final PlatformMcpService platformMcpService) {
    this.platformMcpService = platformMcpService;
  }

  /** Lists built-in platform MCP tools permitted for the current authenticated user. */
  @GetMapping("/tools")
  @Operation(summary = "查询当前用户已授权的内置平台 MCP 工具")
  public Response<List<PlatformToolDescriptor>> tools() {
    return Response.okay(platformMcpService.listAuthorizedTools());
  }

  /** Invokes one built-in platform MCP tool strictly within the caller's RBAC scope. */
  @PostMapping("/tools/{name}/call")
  @Operation(summary = "调用内置平台 MCP 工具")
  public Response<?> call(
      @PathVariable("name") final String name,
      @RequestBody(required = false) final Map<String, Object> arguments) {
    try {
      PlatformToolCallResult result = platformMcpService.callTool(name, arguments);
      return Response.okay(result);
    } catch (NoSuchElementException ex) {
      return Response.of(
          ResponseEntity.status(HttpStatus.NOT_FOUND)
              .contentType(MediaType.APPLICATION_JSON)
              .body(Map.of("code", "MCP_TOOL_NOT_FOUND", "message", ex.getMessage())));
    } catch (IllegalArgumentException ex) {
      return Response.of(
          ResponseEntity.status(HttpStatus.BAD_REQUEST)
              .contentType(MediaType.APPLICATION_JSON)
              .body(Map.of("code", "MCP_TOOL_INVALID_ARGS", "message", ex.getMessage())));
    }
  }

  /** Standard Streamable HTTP MCP JSON-RPC 2.0 endpoint inheriting the caller's OAuth2 scope. */
  @PostMapping(
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(summary = "内置平台 MCP Streamable HTTP JSON-RPC 2.0 入口")
  public ResponseEntity<Map<String, Object>> jsonRpc(
      @RequestBody final Map<String, Object> request) {
    return ResponseEntity.ok(platformMcpService.handleJsonRpc(request));
  }
}
