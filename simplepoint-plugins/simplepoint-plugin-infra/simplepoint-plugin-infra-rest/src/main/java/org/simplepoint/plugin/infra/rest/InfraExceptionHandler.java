package org.simplepoint.plugin.infra.rest;

import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.infra.api.InfraException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Stable, namespaced, sanitized error envelopes for infrastructure operations REST endpoints. */
@RestControllerAdvice(
    assignableTypes = {
      InfraCapabilitiesAndSnapshotController.class,
      InfraProviderConfigController.class,
      InfraMessageBrokerController.class,
      InfraServiceMonitorController.class,
      InfraConfigCenterController.class,
      InfraObservabilityController.class
    })
@Order(Ordered.HIGHEST_PRECEDENCE)
public class InfraExceptionHandler {

  private static final Logger LOG = LoggerFactory.getLogger(InfraExceptionHandler.class);

  /** Maps typed infrastructure domain errors to stable {@code code} and {@code messageKey}. */
  @ExceptionHandler(InfraException.class)
  public ResponseEntity<Map<String, Object>> domainError(final InfraException error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", error.code());
    body.put("messageKey", error.messageKey());
    if (!error.messageParams().isEmpty()) {
      body.put("messageParams", error.messageParams());
    }
    body.put("message", error.getMessage());
    return ResponseEntity.status(error.httpStatus())
        .contentType(MediaType.APPLICATION_JSON)
        .body(body);
  }

  /** Maps invalid table filter/sort/pagination queries to HTTP 400 without exposing internals. */
  @ExceptionHandler(InvalidQueryException.class)
  public ResponseEntity<Map<String, Object>> invalidQuery(final InvalidQueryException error) {
    LOG.debug("Rejected invalid infra table query: {}", error.getMessage());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "INFRA_INVALID_QUERY");
    body.put("messageKey", "infra.error.invalidQuery");
    body.put("message", "查询过滤、排序或分页参数无效");
    return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON).body(body);
  }

  /** Maps illegal argument failures to HTTP 400 without leaking internal prose. */
  @ExceptionHandler(IllegalArgumentException.class)
  public ResponseEntity<Map<String, Object>> invalidArgument(
      final IllegalArgumentException error) {
    LOG.warn("Rejected invalid infra request argument: {}", error.getMessage());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "INFRA_INVALID_REQUEST");
    body.put("messageKey", "infra.error.invalidRequest");
    body.put("message", "请求参数非法，请检查输入后重试");
    return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON).body(body);
  }

  /** Maps access-denied failures to HTTP 403 with a stable namespaced messageKey. */
  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<Map<String, Object>> accessDenied(final AccessDeniedException error) {
    LOG.debug("Access denied on infra operations endpoint: {}", error.getMessage());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "INFRA_ACCESS_DENIED");
    body.put("messageKey", "infra.error.accessDenied");
    body.put("message", "当前用户无权执行该系统运维操作");
    return ResponseEntity.status(403).contentType(MediaType.APPLICATION_JSON).body(body);
  }

  /** Maps persistence conflicts without exposing database internals. */
  @ExceptionHandler({
    OptimisticLockingFailureException.class,
    jakarta.persistence.OptimisticLockException.class,
    DataIntegrityViolationException.class
  })
  public ResponseEntity<Map<String, Object>> conflict(final Exception error) {
    LOG.warn("Infrastructure persistence conflict: {}", error.getMessage());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "INFRA_CONFLICT");
    body.put("messageKey", "infra.error.conflict");
    body.put("message", "数据状态已发生变更或存在唯一键冲突，请刷新后重试");
    return ResponseEntity.status(409).contentType(MediaType.APPLICATION_JSON).body(body);
  }
}
