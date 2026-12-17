package org.simplepoint.plugin.registry.rest;

import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.registry.api.PluginRegistryException;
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
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/** Stable, namespaced, sanitized error envelopes for Plugin Registry REST endpoints. */
@RestControllerAdvice(
    assignableTypes = {
      PluginPlatformController.class,
      PluginTenantController.class,
      PluginExtensionDiscoveryController.class,
      PluginCapabilitiesController.class
    })
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PluginExceptionHandler {

  private static final Logger LOG = LoggerFactory.getLogger(PluginExceptionHandler.class);

  /** Maps typed plugin registry domain failures to stable {@code code} and {@code messageKey}. */
  @ExceptionHandler(PluginRegistryException.class)
  public ResponseEntity<Map<String, Object>> domainError(final PluginRegistryException error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", error.code());
    body.put("messageKey", error.messageKey());
    body.put("message", error.getMessage());
    return ResponseEntity.status(error.httpStatus())
        .contentType(MediaType.APPLICATION_JSON)
        .body(body);
  }

  /** Maps invalid table filter/sort/pagination queries to HTTP 400 without exposing internals. */
  @ExceptionHandler(InvalidQueryException.class)
  public ResponseEntity<Map<String, Object>> invalidQuery(final InvalidQueryException error) {
    LOG.debug("Rejected invalid plugin table query: {}", error.getMessage());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "PLUGIN_INVALID_QUERY");
    body.put("messageKey", "plugin.error.invalidQuery");
    body.put("message", "查询过滤、排序或分页参数无效");
    return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON).body(body);
  }

  /** Maps illegal argument errors to HTTP 400 without leaking raw internal exception messages. */
  @ExceptionHandler(IllegalArgumentException.class)
  public ResponseEntity<Map<String, Object>> invalid(final IllegalArgumentException error) {
    LOG.warn("Rejected invalid plugin registry request argument: {}", error.getMessage());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "PLUGIN_INVALID_REQUEST");
    body.put("messageKey", "plugin.error.invalidRequest");
    body.put("message", "请求参数非法，请检查输入后重试");
    return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON).body(body);
  }

  /** Maps access denied failures to HTTP 403 with a stable namespaced messageKey. */
  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<Map<String, Object>> accessDenied(final AccessDeniedException error) {
    LOG.debug("Access denied on plugin registry endpoint: {}", error.getMessage());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "PLUGIN_ACCESS_DENIED");
    body.put("messageKey", "plugin.error.accessDenied");
    body.put("message", "当前用户无权执行该插件治理操作");
    return ResponseEntity.status(403).contentType(MediaType.APPLICATION_JSON).body(body);
  }

  /** Maps upload size rejections from servlet multipart limits to HTTP 413. */
  @ExceptionHandler(MaxUploadSizeExceededException.class)
  public ResponseEntity<Map<String, Object>> uploadTooLarge(
      final MaxUploadSizeExceededException error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "PLUGIN_PACKAGE_TOO_LARGE");
    body.put("messageKey", "plugin.error.packageTooLarge");
    body.put("message", "插件包大小超过 32 MiB 上限");
    return ResponseEntity.status(413).contentType(MediaType.APPLICATION_JSON).body(body);
  }

  /** Maps persistence conflicts without exposing database internals. */
  @ExceptionHandler({
    OptimisticLockingFailureException.class,
    jakarta.persistence.OptimisticLockException.class,
    DataIntegrityViolationException.class
  })
  public ResponseEntity<Map<String, Object>> conflict(final Exception error) {
    LOG.warn("Plugin registry persistence conflict: {}", error.getMessage());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "PLUGIN_CONFLICT");
    body.put("messageKey", "plugin.error.conflict");
    body.put("message", "插件状态或索引数据已发生变更，请刷新后重试");
    return ResponseEntity.status(409).contentType(MediaType.APPLICATION_JSON).body(body);
  }
}
