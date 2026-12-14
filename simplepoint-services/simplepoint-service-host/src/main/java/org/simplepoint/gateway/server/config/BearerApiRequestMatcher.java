/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.gateway.server.config;

import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpHeaders;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Matches stateless Bearer JWT API traffic destined for platform microservices while leaving
 * browser cookie flows, delegated authorization endpoints, AI API-key endpoints, and MCP endpoints
 * on their dedicated security boundaries.
 */
public final class BearerApiRequestMatcher implements ServerWebExchangeMatcher {

  private static final String BEARER_PREFIX = "bearer ";

  private static final List<String> API_PREFIXES =
      List.of(
          "/userinfo",
          "/common",
          "/app",
          "/workflow",
          "/dna",
          "/scheduler",
          "/auditing",
          "/ai");

  @Override
  public Mono<MatchResult> matches(final ServerWebExchange exchange) {
    if (!hasBearerAuthorization(exchange)) {
      return MatchResult.notMatch();
    }
    String path = exchange.getRequest().getPath().pathWithinApplication().value();
    if (!matchesPlatformApiPath(path)) {
      return MatchResult.notMatch();
    }
    return MatchResult.match();
  }

  static boolean hasBearerAuthorization(final ServerWebExchange exchange) {
    String header = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
    if (!StringUtils.hasText(header)) {
      return false;
    }
    String trimmed = header.trim();
    return trimmed.length() > BEARER_PREFIX.length()
        && trimmed.toLowerCase(Locale.ROOT).startsWith(BEARER_PREFIX)
        && StringUtils.hasText(trimmed.substring(BEARER_PREFIX.length()));
  }

  static boolean matchesPlatformApiPath(final String path) {
    if (!StringUtils.hasText(path)) {
      return false;
    }
    // /ai/v1/** uses OpenAI/Anthropic compatible AI API keys rather than platform user JWTs.
    if (matchesPrefix(path, "/ai/v1")) {
      return false;
    }
    for (String prefix : API_PREFIXES) {
      if (matchesPrefix(path, prefix)) {
        return true;
      }
    }
    return false;
  }

  private static boolean matchesPrefix(final String path, final String prefix) {
    return path.equals(prefix) || path.startsWith(prefix + "/");
  }
}
