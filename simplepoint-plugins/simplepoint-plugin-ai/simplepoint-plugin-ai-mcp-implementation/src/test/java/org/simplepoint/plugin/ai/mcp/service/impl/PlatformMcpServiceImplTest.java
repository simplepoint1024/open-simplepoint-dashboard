package org.simplepoint.plugin.ai.mcp.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.ai.core.api.service.AiBillingQueryService;
import org.simplepoint.plugin.ai.core.api.service.AiBillingQuotaService;
import org.simplepoint.plugin.ai.core.api.service.AiModelDefinitionService;
import org.springframework.security.access.AccessDeniedException;

class PlatformMcpServiceImplTest {

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  @SuppressWarnings("unchecked")
  void enforcesRbacOnDiscoveryAndJsonRpcCalls() {
    AiBillingQueryService billing = mock(AiBillingQueryService.class);
    AiBillingQuotaService quotas = mock(AiBillingQuotaService.class);
    AiModelDefinitionService models = mock(AiModelDefinitionService.class);
    when(quotas.listQuotas()).thenReturn(List.of());

    final PlatformMcpServiceImpl mcp =
        new PlatformMcpServiceImpl(
            billing, quotas, models, new ObjectMapper(), List.of());

    // Ordinary user with ONLY ai.workbench.tools.view (no billing/models authority)
    AuthorizationContext userCtx = new AuthorizationContext();
    userCtx.setUserId("u-1");
    userCtx.setScopeType(AuthorizationScopeType.TENANT);
    userCtx.setIsAdministrator(false);
    userCtx.setAttributes(Map.of("X-Tenant-Id", "t-1"));
    userCtx.setResources(Set.of("ai.workbench.tools.view"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, userCtx);

    var tools = mcp.listAuthorizedTools();
    assertEquals(1, tools.size());
    assertEquals("platform_workspace_context", tools.get(0).name());

    // Calling billing tool must be denied
    assertThrows(AccessDeniedException.class, () -> mcp.callTool("platform_ai_quota_status", Map.of()));
    var forbiddenRpc =
        mcp.handleJsonRpc(
            Map.of(
                "jsonrpc",
                "2.0",
                "id",
                2,
                "method",
                "tools/call",
                "params",
                Map.of("name", "platform_ai_quota_status", "arguments", Map.of())));
    Map<String, Object> error = (Map<String, Object>) forbiddenRpc.get("error");
    assertNotNull(error);
    assertEquals(-32003, error.get("code"));

    // Calling authorized workspace context tool via MCP JSON-RPC 2.0 succeeds
    var okRpc =
        mcp.handleJsonRpc(
            Map.of(
                "jsonrpc",
                "2.0",
                "id",
                3,
                "method",
                "tools/call",
                "params",
                Map.of("name", "platform_workspace_context", "arguments", Map.of())));
    Map<String, Object> result = (Map<String, Object>) okRpc.get("result");
    assertFalse((Boolean) result.get("isError"));
    Map<String, Object> structured = (Map<String, Object>) result.get("structuredContent");
    assertEquals("t-1", structured.get("tenantId"));

    // Admin sees all 4 built-in governed platform tools
    AuthorizationContext adminCtx = new AuthorizationContext();
    adminCtx.setUserId("u-admin");
    adminCtx.setScopeType(AuthorizationScopeType.TENANT);
    adminCtx.setIsAdministrator(true);
    adminCtx.setAttributes(Map.of("X-Tenant-Id", "t-1"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, adminCtx);
    assertTrue(mcp.listAuthorizedTools().size() >= 4);
    var initRpc = mcp.handleJsonRpc(Map.of("jsonrpc", "2.0", "id", 1, "method", "initialize"));
    Map<String, Object> initRes = (Map<String, Object>) initRpc.get("result");
    assertEquals("2025-03-26", initRes.get("protocolVersion"));
  }
}
