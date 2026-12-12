/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.cloud.oauth.server.configuration;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.csrf.MissingCsrfTokenException;
import org.springframework.util.StringUtils;

/**
 * Redirects expired login-form submissions back to the login page while keeping strict 403
 * rejection for missing tokens, mismatched tokens against live sessions, and all other endpoints.
 */
final class LoginCsrfAccessDeniedHandler implements AccessDeniedHandler {

  private static final String LOGIN_PATH = "/login";
  private static final String CSRF_PARAMETER = "_csrf";

  private final AccessDeniedHandler delegate = new AccessDeniedHandlerImpl();

  @Override
  public void handle(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final AccessDeniedException accessDeniedException)
      throws IOException, ServletException {
    if (isExpiredLoginFormSubmission(request, accessDeniedException)) {
      String location = GatewayAwareLoginAuthenticationEntryPoint.loginLocation(request);
      String separator = location.contains("?") ? "&" : "?";
      response.sendRedirect(location + separator + "error=session_expired");
      return;
    }
    delegate.handle(request, response, accessDeniedException);
  }

  private static boolean isExpiredLoginFormSubmission(
      final HttpServletRequest request, final AccessDeniedException exception) {
    if (!(exception instanceof MissingCsrfTokenException)) {
      return false;
    }
    if (!HttpMethod.POST.matches(request.getMethod())) {
      return false;
    }
    if (!LOGIN_PATH.equals(pathWithoutContext(request))) {
      return false;
    }
    return request.getRequestedSessionId() != null
        && !request.isRequestedSessionIdValid()
        && StringUtils.hasText(request.getParameter(CSRF_PARAMETER));
  }

  private static String pathWithoutContext(final HttpServletRequest request) {
    String requestUri = request.getRequestURI();
    String contextPath = request.getContextPath();
    if (StringUtils.hasText(contextPath) && requestUri.startsWith(contextPath)) {
      return requestUri.substring(contextPath.length());
    }
    return requestUri;
  }
}
