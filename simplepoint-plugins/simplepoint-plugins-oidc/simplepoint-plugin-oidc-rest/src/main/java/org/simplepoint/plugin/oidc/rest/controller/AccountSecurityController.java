/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.plugin.oidc.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.oidc.api.error.ExternalIdentityBindingException;
import org.simplepoint.plugin.oidc.api.model.ExternalIdentityConnectionView;
import org.simplepoint.plugin.oidc.api.model.ExternalIdentityLinkTicketView;
import org.simplepoint.plugin.oidc.api.model.OnlineDeviceSessionView;
import org.simplepoint.plugin.oidc.api.model.RevokeOtherSessionsResult;
import org.simplepoint.plugin.oidc.api.service.AccountSessionService;
import org.simplepoint.plugin.oidc.api.service.ExternalIdentityAccountService;
import org.simplepoint.plugin.oidc.api.service.ExternalIdentityProviderService;
import org.simplepoint.security.entity.User;
import org.simplepoint.security.token.CurrentDeviceMetadataContext;
import org.simplepoint.security.token.ExternalIdentityLinkTicketStore;
import org.simplepoint.security.token.QrLoginTicketStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriUtils;

/**
 * Personal account security REST API (mounted under {@code /common/oidc/account}) serving both
 * PC Web and native Mobile clients for online device session management and external identity
 * account connections. Strictly scoped to the currently authenticated principal.
 */
@RestController
@RequestMapping("/oidc/account")
@Tag(name = "个人账号安全", description = "查看与管理当前登录用户的在线设备和第三方账号绑定")
public class AccountSecurityController {

  private static final long LINK_TICKET_TTL_SECONDS = 120L;

  private final AccountSessionService accountSessionService;
  private final ExternalIdentityAccountService externalIdentityAccountService;
  private final ExternalIdentityProviderService externalIdentityProviderService;
  private final ObjectProvider<ExternalIdentityLinkTicketStore> linkTicketStoreProvider;
  private final ObjectProvider<QrLoginTicketStore> qrLoginTicketStoreProvider;

  /** Creates the personal account security controller. */
  public AccountSecurityController(
      final AccountSessionService accountSessionService,
      final ExternalIdentityAccountService externalIdentityAccountService,
      final ExternalIdentityProviderService externalIdentityProviderService,
      final ObjectProvider<ExternalIdentityLinkTicketStore> linkTicketStoreProvider) {
    this(
        accountSessionService,
        externalIdentityAccountService,
        externalIdentityProviderService,
        linkTicketStoreProvider,
        null);
  }

  /** Creates the personal account security controller with optional QR login ticket store. */
  @Autowired
  public AccountSecurityController(
      final AccountSessionService accountSessionService,
      final ExternalIdentityAccountService externalIdentityAccountService,
      final ExternalIdentityProviderService externalIdentityProviderService,
      final ObjectProvider<ExternalIdentityLinkTicketStore> linkTicketStoreProvider,
      final ObjectProvider<QrLoginTicketStore> qrLoginTicketStoreProvider) {
    this.accountSessionService = accountSessionService;
    this.externalIdentityAccountService = externalIdentityAccountService;
    this.externalIdentityProviderService = externalIdentityProviderService;
    this.linkTicketStoreProvider = linkTicketStoreProvider;
    this.qrLoginTicketStoreProvider = qrLoginTicketStoreProvider;
  }

  /** Lists all active online devices and browser sessions owned by the current user. */
  @GetMapping("/sessions")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "查询当前用户在线设备与会话")
  public Response<List<OnlineDeviceSessionView>> sessions(final Authentication authentication) {
    CallerSessionContext ctx = callerContext(authentication);
    return Response.okay(
        accountSessionService.listActiveSessions(
            ctx.userId(), ctx.accessTokenValue(), ctx.jwtId(), ctx.browserSessionId()));
  }

  /** Immediately terminates all other online sessions except the caller's active session. */
  @DeleteMapping("/sessions/others")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "下线当前用户的其他全部在线设备")
  public Response<RevokeOtherSessionsResult> revokeOtherSessions(
      final Authentication authentication) {
    CallerSessionContext ctx = callerContext(authentication);
    int revoked =
        accountSessionService.revokeOtherSessions(
            ctx.userId(), ctx.accessTokenValue(), ctx.jwtId(), ctx.browserSessionId());
    return Response.okay(new RevokeOtherSessionsResult(revoked));
  }

  /** Immediately terminates a single online device or browser session owned by the current user. */
  @DeleteMapping("/sessions/{sessionKey}")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "移除并强制下线指定在线设备")
  public Response<Void> revokeSession(
      @PathVariable("sessionKey") final String sessionKey,
      final Authentication authentication) {
    accountSessionService.revokeSession(currentUserId(authentication), sessionKey);
    return Response.okay();
  }

  /** Lists enabled external identity providers and the current user's connection status. */
  @GetMapping("/external-identities")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "查询当前用户的第三方账号绑定列表")
  public Response<List<ExternalIdentityConnectionView>> externalIdentities(
      final Authentication authentication) {
    return Response.okay(
        externalIdentityAccountService.connections(currentUserId(authentication)));
  }

  /** Unlinks an external identity provider from the current user's account. */
  @DeleteMapping("/external-identities/{registrationId}")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "解除当前用户的第三方账号绑定")
  public Response<Void> unlinkExternalIdentity(
      @PathVariable("registrationId") final String registrationId,
      final Authentication authentication) {
    externalIdentityAccountService.unlink(currentUserId(authentication), registrationId);
    return Response.okay();
  }

  /**
   * Issues a short-lived, single-use handoff link allowing a Bearer-authenticated mobile client to
   * launch the interactive external OAuth2 linking flow inside a system browser tab.
   */
  @PostMapping("/external-identities/{registrationId}/link-ticket")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "签发第三方账号绑定一次性跳转票据")
  public Response<ExternalIdentityLinkTicketView> issueExternalLinkTicket(
      @PathVariable("registrationId") final String registrationId,
      final Authentication authentication) {
    String userId = currentUserId(authentication);
    if (externalIdentityAccountService.isLinked(userId, registrationId)) {
      throw new ExternalIdentityBindingException(
          ExternalIdentityBindingException.Reason.ACCOUNT_IN_USE);
    }
    // Validate that the target provider exists and is currently enabled before issuing a ticket.
    var resolved = externalIdentityProviderService.resolve(registrationId);
    ExternalIdentityLinkTicketStore store =
        linkTicketStoreProvider == null ? null : linkTicketStoreProvider.getIfAvailable();
    if (store == null) {
      throw new IllegalStateException("External link ticket store is not configured");
    }
    String ticket = store.issue(userId, resolved.registrationId());
    String linkPath =
        "/account/external-identities/handoff?ticket="
            + UriUtils.encodeQueryParam(ticket, StandardCharsets.UTF_8);
    return Response.okay(
        new ExternalIdentityLinkTicketView(
            resolved.registrationId(), ticket, linkPath, LINK_TICKET_TTL_SECONDS));
  }

  /** Marks a browser QR-code login ticket as scanned and returns target browser details. */
  @PostMapping("/qr-login/{ticket}/scan")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "移动端扫描登录二维码")
  public Response<QrLoginSessionPreviewView> scanQrLogin(
      @PathVariable("ticket") final String ticket, final Authentication authentication) {
    QrLoginTicketStore store = requireQrLoginTicketStore();
    var updated =
        store
            .markScanned(ticket, currentUserId(authentication), currentDisplayName(authentication))
            .orElseThrow(() -> new NoSuchElementException("QR login ticket expired or invalid"));
    return Response.okay(
        new QrLoginSessionPreviewView(
            updated.ticket(),
            updated.status().name(),
            updated.clientIp(),
            updated.userAgent(),
            updated.deviceSummary(),
            updated.expiresAt()));
  }

  /** Confirms a scanned QR-code login ticket from an authenticated mobile session. */
  @PostMapping("/qr-login/{ticket}/confirm")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "移动端确认扫码登录")
  public Response<QrLoginActionResult> confirmQrLogin(
      @PathVariable("ticket") final String ticket, final Authentication authentication) {
    QrLoginTicketStore store = requireQrLoginTicketStore();
    var updated =
        store
            .confirm(ticket, currentUserId(authentication), currentDisplayName(authentication))
            .orElseThrow(() -> new NoSuchElementException("QR login ticket expired or invalid"));
    return Response.okay(new QrLoginActionResult(updated.ticket(), updated.status().name()));
  }

  /** Rejects a scanned or pending QR-code login ticket from an authenticated mobile session. */
  @PostMapping("/qr-login/{ticket}/reject")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "移动端拒绝扫码登录")
  public Response<QrLoginActionResult> rejectQrLogin(
      @PathVariable("ticket") final String ticket, final Authentication authentication) {
    QrLoginTicketStore store = requireQrLoginTicketStore();
    var updated =
        store
            .reject(ticket, currentUserId(authentication))
            .orElseThrow(() -> new NoSuchElementException("QR login ticket expired or invalid"));
    return Response.okay(new QrLoginActionResult(updated.ticket(), updated.status().name()));
  }

  /** Preview metadata returned to mobile clients after scanning a web login QR code. */
  public record QrLoginSessionPreviewView(
      String ticket,
      String status,
      String clientIp,
      String userAgent,
      String deviceSummary,
      Instant expiresAt) {}

  /** Action outcome returned when mobile clients confirm or reject a QR login ticket. */
  public record QrLoginActionResult(String ticket, String status) {}

  private QrLoginTicketStore requireQrLoginTicketStore() {
    QrLoginTicketStore store =
        qrLoginTicketStoreProvider == null ? null : qrLoginTicketStoreProvider.getIfAvailable();
    if (store == null) {
      throw new IllegalStateException("QR login ticket store is not configured");
    }
    return store;
  }

  private static String currentDisplayName(final Authentication authentication) {
    if (authentication == null) {
      return null;
    }
    if (authentication.getPrincipal() instanceof User user) {
      if (StringUtils.hasText(user.getNickname())) {
        return user.getNickname();
      }
      if (StringUtils.hasText(user.getName())) {
        return user.getName();
      }
      if (StringUtils.hasText(user.getEmail())) {
        return user.getEmail();
      }
    }
    if (authentication instanceof JwtAuthenticationToken jwtAuth && jwtAuth.getToken() != null) {
      String preferred = jwtAuth.getToken().getClaimAsString("nickname");
      if (StringUtils.hasText(preferred)) {
        return preferred;
      }
      String name = jwtAuth.getToken().getClaimAsString("name");
      if (StringUtils.hasText(name)) {
        return name;
      }
      String email = jwtAuth.getToken().getClaimAsString("email");
      if (StringUtils.hasText(email)) {
        return email;
      }
    }
    return authentication.getName();
  }

  /** Translates external binding domain errors without reflecting submitted identifiers. */
  @ExceptionHandler(ExternalIdentityBindingException.class)
  public ResponseEntity<Map<String, String>> bindingFailure(
      final ExternalIdentityBindingException error) {
    int status =
        switch (error.getReason()) {
          case INVALID_INPUT -> 400;
          case NOT_LINKED -> 404;
          default -> 409;
        };
    return ResponseEntity.status(status)
        .body(
            Map.of(
                "code",
                "OIDC_BINDING_" + error.getReason().name(),
                "messageKey",
                error.getMessageKey()));
  }

  /** Translates missing or non-owned session lookup failures into HTTP 404 envelopes. */
  @ExceptionHandler(NoSuchElementException.class)
  public ResponseEntity<Map<String, String>> sessionNotFound() {
    return ResponseEntity.status(404)
        .body(
            Map.of(
                "code",
                "ACCOUNT_SESSION_NOT_FOUND",
                "messageKey",
                "oidc.account.session.notFound"));
  }

  /** Translates malformed session key requests into HTTP 400 envelopes. */
  @ExceptionHandler(IllegalArgumentException.class)
  public ResponseEntity<Map<String, String>> invalidArgument() {
    return ResponseEntity.badRequest()
        .body(
            Map.of(
                "code",
                "ACCOUNT_SECURITY_INVALID_REQUEST",
                "messageKey",
                "oidc.account.error.invalidRequest"));
  }

  private record CallerSessionContext(
      String userId,
      String accessTokenValue,
      String jwtId,
      String browserSessionId) {}

  private static CallerSessionContext callerContext(final Authentication authentication) {
    String userId = currentUserId(authentication);
    String accessTokenValue = null;
    String jwtId = null;
    if (authentication instanceof JwtAuthenticationToken jwtAuth) {
      Jwt jwt = jwtAuth.getToken();
      if (jwt != null) {
        accessTokenValue = jwt.getTokenValue();
        jwtId = jwt.getClaimAsString(JwtClaimNames.JTI);
      }
    }
    String browserSessionId = CurrentDeviceMetadataContext.getBrowserSessionId();
    return new CallerSessionContext(userId, accessTokenValue, jwtId, browserSessionId);
  }

  private static String currentUserId(final Authentication authentication) {
    if (authentication == null || !authentication.isAuthenticated()) {
      throw new IllegalStateException("Authentication required");
    }
    if (authentication.getPrincipal() instanceof User user && StringUtils.hasText(user.getId())) {
      return user.getId();
    }
    return authentication.getName();
  }
}
