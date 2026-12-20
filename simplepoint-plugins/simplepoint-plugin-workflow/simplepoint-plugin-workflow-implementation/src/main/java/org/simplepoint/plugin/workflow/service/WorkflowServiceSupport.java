package org.simplepoint.plugin.workflow.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Date;
import java.util.HexFormat;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.workflow.api.WorkflowException;
import org.simplepoint.plugin.workflow.api.WorkflowException.Code;
import org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes;
import org.simplepoint.plugin.workflow.entity.WorkflowInstanceEntity;

/** Shared stateless validation, paging, search, and exception helpers for workflow services. */
final class WorkflowServiceSupport {

  static final Pattern KEY = Pattern.compile("[A-Za-z][A-Za-z0-9_-]{2,79}");
  static final int MAX_PAGE_SIZE = TablePagination.MAX_PAGE_SIZE;

  private WorkflowServiceSupport() {}

  static void requireRuntimeView() {
    if (!WorkflowAccess.allowed(WorkflowResourceCodes.TASKS_HANDLE)
        && !WorkflowAccess.allowed(WorkflowResourceCodes.INSTANCES_PARTICIPATE)
        && !WorkflowAccess.allowed(WorkflowResourceCodes.INSTANCES_VIEW)) {
      throw forbidden("当前用户没有流程查看权限");
    }
  }

  static void requireRunning(final WorkflowInstanceEntity instance) {
    if (!"RUNNING".equals(instance.getStatus())) {
      throw conflict("流程已经结束，请刷新后查看处理结果");
    }
  }

  static String checksum(final String value) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException exception) {
      throw new IllegalStateException("SHA-256 is unavailable", exception);
    }
  }

  static String required(final String value, final String message, final int maxLength) {
    if (!hasText(value)) {
      throw invalid(message);
    }
    String normalized = value.trim();
    if (normalized.length() > maxLength) {
      throw invalid(message.replace("不能为空", "不能超过 " + maxLength + " 个字符"));
    }
    return normalized;
  }

  static String optional(final String value, final int maxLength, final String label) {
    if (!hasText(value)) {
      return null;
    }
    String normalized = value.trim();
    if (normalized.length() > maxLength) {
      throw invalid(label + "不能超过 " + maxLength + " 个字符");
    }
    return normalized;
  }

  static <T> String value(final T source, final Function<T, String> getter) {
    return source == null ? null : getter.apply(source);
  }

  static Instant instant(final Date value) {
    return value == null ? null : value.toInstant();
  }

  static String escapeLike(final String value) {
    return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
  }

  static boolean hasText(final String value) {
    return value != null && !value.isBlank();
  }

  static WorkflowException invalid(final String message) {
    return new WorkflowException(Code.VALIDATION, message);
  }

  static WorkflowException notFound(final String message) {
    return new WorkflowException(Code.NOT_FOUND, message);
  }

  static WorkflowException conflict(final String message) {
    return new WorkflowException(Code.CONFLICT, message);
  }

  static WorkflowException forbidden(final String message) {
    return new WorkflowException(Code.FORBIDDEN, message);
  }

  record PageBounds(int page, int size, int offset) {

    static PageBounds of(final int requestedPage, final int requestedSize) {
      int page = Math.max(0, requestedPage);
      int size = Math.max(1, Math.min(MAX_PAGE_SIZE, requestedSize));
      int maxPage = Integer.MAX_VALUE / size;
      page = Math.min(page, maxPage);
      return new PageBounds(page, size, page * size);
    }
  }

  record Search(String value, String pattern) {

    static Search of(final String keyword) {
      String value = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
      if (value.length() > 100) {
        throw invalid("搜索词不能超过 100 个字符");
      }
      return new Search(value, "%" + escapeLike(value) + "%");
    }
  }
}
