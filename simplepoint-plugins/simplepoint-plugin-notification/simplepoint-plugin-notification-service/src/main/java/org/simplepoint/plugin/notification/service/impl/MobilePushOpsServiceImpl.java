package org.simplepoint.plugin.notification.service.impl;

import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import org.simplepoint.api.schema.ReferenceLabel;
import org.simplepoint.core.jackson.FieldPermissionPolicy;
import org.simplepoint.core.query.FilterCondition;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.core.query.QueryCapabilities;
import org.simplepoint.core.query.QueryDocument;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.notification.api.entity.MobilePushDevice;
import org.simplepoint.plugin.notification.api.entity.MobilePushOutbox;
import org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus;
import org.simplepoint.plugin.notification.api.repository.MobilePushDeviceRepository;
import org.simplepoint.plugin.notification.api.repository.MobilePushOutboxRepository;
import org.simplepoint.plugin.notification.api.service.MobilePushOpsService;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.AdminMobileDeviceView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobilePushOutboxView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobilePushPage;
import org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.GlobalAuditIdentityLabels;
import org.simplepoint.plugin.rbac.tenant.api.vo.GlobalAuditIdentityRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Default administrator operations service for mobile push devices and outbox monitoring. */
@Service
public class MobilePushOpsServiceImpl implements MobilePushOpsService {

  private static final Map<String, String> ACTIVE_ONLY_SCOPE = Map.of("deletedAt", "is:null");
  private static final Set<String> TRANSPORT_PARAMS = Set.of("page", "size", "sort");
  private static final Set<String> BOOLEAN_GROUP_OPS = Set.of("and", "or", "not");

  private final MobilePushDeviceRepository deviceRepository;
  private final MobilePushOutboxRepository outboxRepository;
  private final AuditIdentityDirectory identityDirectory;

  /** Creates the mobile push operations service without identity label enrichment. */
  public MobilePushOpsServiceImpl(
      final MobilePushDeviceRepository deviceRepository,
      final MobilePushOutboxRepository outboxRepository) {
    this(deviceRepository, outboxRepository, null);
  }

  /** Creates the mobile push operations service. */
  @Autowired
  public MobilePushOpsServiceImpl(
      final MobilePushDeviceRepository deviceRepository,
      final MobilePushOutboxRepository outboxRepository,
      final ObjectProvider<AuditIdentityDirectory> identityDirectoryProvider) {
    this.deviceRepository = deviceRepository;
    this.outboxRepository = outboxRepository;
    this.identityDirectory =
        identityDirectoryProvider == null ? null : identityDirectoryProvider.getIfAvailable();
  }

  @Override
  public MobilePushPage<AdminMobileDeviceView> listDevices(
      final String userId, final Boolean activeOnly, final int page, final int size) {
    int safePage = Math.max(0, page);
    int safeSize = Math.max(1, Math.min(500, size <= 0 ? 50 : size));
    Page<MobilePushDevice> result =
        deviceRepository.findPage(
            trimToNull(userId),
            Boolean.TRUE.equals(activeOnly) ? Boolean.TRUE : null,
            PageRequest.of(safePage, safeSize));
    return new MobilePushPage<>(
        enrichDeviceViews(result.getContent()),
        result.getTotalElements(),
        safePage,
        safeSize);
  }

  @Override
  public Page<AdminMobileDeviceView> queryDevicesPage(
      final Map<String, String> filters, final Pageable pageable) {
    Pageable safePageable = normalizeAndValidatePage(AdminMobileDeviceView.class, pageable);
    Map<String, String> safeFilters =
        sanitizeAndValidateFilters(AdminMobileDeviceView.class, filters);
    Page<MobilePushDevice> result =
        deviceRepository.limitScoped(safeFilters, ACTIVE_ONLY_SCOPE, safePageable);
    return new PageImpl<>(
        enrichDeviceViews(result.getContent()),
        result.getPageable(),
        result.getTotalElements());
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public AdminMobileDeviceView deactivateDevice(final String id) {
    String normalizedId = requireId(id, "设备记录 ID 不能为空");
    MobilePushDevice device =
        deviceRepository
            .findById(normalizedId)
            .filter(d -> d.getDeletedAt() == null)
            .orElseThrow(() -> new NoSuchElementException("移动推送设备不存在"));
    if (device.isActive()) {
      device.setActive(false);
      device.setLastSeenAt(Instant.now());
      device = deviceRepository.save(device);
    }
    return toDeviceView(device, null);
  }

  @Override
  public MobilePushPage<MobilePushOutboxView> listOutbox(
      final MobilePushOutboxStatus status,
      final String userId,
      final String source,
      final int page,
      final int size) {
    int safePage = Math.max(0, page);
    int safeSize = Math.max(1, Math.min(500, size <= 0 ? 50 : size));
    Page<MobilePushOutbox> result =
        outboxRepository.findPage(
            status, trimToNull(userId), trimToNull(source), PageRequest.of(safePage, safeSize));
    return new MobilePushPage<>(
        enrichOutboxViews(result.getContent()),
        result.getTotalElements(),
        safePage,
        safeSize);
  }

  @Override
  public Page<MobilePushOutboxView> queryOutboxPage(
      final Map<String, String> filters, final Pageable pageable) {
    Pageable safePageable = normalizeAndValidatePage(MobilePushOutboxView.class, pageable);
    Map<String, String> safeFilters =
        sanitizeAndValidateFilters(MobilePushOutboxView.class, filters);
    Page<MobilePushOutbox> result =
        outboxRepository.limitScoped(safeFilters, ACTIVE_ONLY_SCOPE, safePageable);
    return new PageImpl<>(
        enrichOutboxViews(result.getContent()),
        result.getPageable(),
        result.getTotalElements());
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public MobilePushOutboxView retryOutboxItem(final String id) {
    String normalizedId = requireId(id, "推送队列 ID 不能为空");
    MobilePushOutbox entry =
        outboxRepository
            .findById(normalizedId)
            .filter(o -> o.getDeletedAt() == null)
            .orElseThrow(() -> new NoSuchElementException("移动推送记录不存在"));
    if (entry.getStatus() == MobilePushOutboxStatus.SENT) {
      throw new IllegalStateException("该移动推送记录已成功发送，无需重试");
    }
    entry.setStatus(MobilePushOutboxStatus.PENDING);
    entry.setAttempts(0);
    entry.setNextAttemptAt(Instant.now());
    entry.setLastError(null);
    return toOutboxView(outboxRepository.save(entry), null);
  }

  private static Pageable normalizeAndValidatePage(
      final Class<?> modelClass, final Pageable pageable) {
    var declaration = QueryCapabilities.declaration(modelClass);
    Pageable effective =
        pageable == null ? PageRequest.of(0, TablePagination.DEFAULT_PAGE_SIZE) : pageable;
    if (declaration == null
        || effective.isUnpaged()
        || effective.getPageSize() <= 0
        || effective.getPageSize() > declaration.maxPageSize()
        || effective.getOffset() > Integer.MAX_VALUE
        || effective.getSort().stream().count() > 3) {
      throw new InvalidQueryException("查询或分页范围超限");
    }
    Set<String> sorted = new HashSet<>();
    for (var order : effective.getSort()) {
      if (!sorted.add(order.getProperty())) {
        throw new InvalidQueryException("排序字段不能重复");
      }
      QueryCapabilities.require(modelClass, order.getProperty(), null, true);
    }
    return effective;
  }

  private static Map<String, String> sanitizeAndValidateFilters(
      final Class<?> modelClass, final Map<String, String> filters) {
    Map<String, String> safeFilters = new LinkedHashMap<>();
    if (filters == null || filters.isEmpty()) {
      return safeFilters;
    }
    QueryDocument.validateBudget(filters);
    for (var entry : filters.entrySet()) {
      String field = entry.getKey();
      String value = entry.getValue();
      if (field == null) {
        throw new InvalidQueryException("筛选字段不能为空");
      }
      if (TRANSPORT_PARAMS.contains(field)) {
        continue;
      }
      if (QueryDocument.PARAMETER.equals(field) || (value != null && value.startsWith("{"))) {
        var node = QueryDocument.parse(value).where();
        if (!QueryDocument.PARAMETER.equals(field)
            && (!field.equals(node.field()) || !node.children().isEmpty())) {
          throw new InvalidQueryException("无效的列筛选");
        }
        validateQueryNode(modelClass, node);
        safeFilters.put(field, value);
      } else {
        var condition = FilterCondition.parse(value);
        QueryCapabilities.require(modelClass, field, condition.operator(), false);
        safeFilters.put(field, value);
      }
    }
    return safeFilters;
  }

  private static void validateQueryNode(
      final Class<?> modelClass, final QueryDocument.Node node) {
    if (BOOLEAN_GROUP_OPS.contains(node.op())) {
      for (var child : node.children()) {
        validateQueryNode(modelClass, child);
      }
      return;
    }
    if ("exists".equals(node.op())) {
      throw new InvalidQueryException("此关联未开放查询");
    }
    QueryCapabilities.require(modelClass, node.field(), node.op(), false);
  }

  private List<AdminMobileDeviceView> enrichDeviceViews(final List<MobilePushDevice> rows) {
    if (rows == null || rows.isEmpty()) {
      return List.of();
    }
    boolean userVisible = visible(AdminMobileDeviceView.class, "userId");
    GlobalAuditIdentityLabels labels = GlobalAuditIdentityLabels.EMPTY;
    if (identityDirectory != null && userVisible) {
      Set<String> userIds = new LinkedHashSet<>();
      for (MobilePushDevice row : rows) {
        addIfValid(userIds, row.getUserId());
      }
      labels = resolveSafely(userIds, Set.of());
    }
    GlobalAuditIdentityLabels resolved = labels;
    return rows.stream()
        .map(
            row -> {
              Map<String, ReferenceLabel> displayLabels = null;
              if (userVisible && validId(row.getUserId())) {
                displayLabels =
                    Map.of(
                        "userId",
                        ReferenceLabel.of(row.getUserId(), resolved.users().get(row.getUserId())));
              }
              return toDeviceView(row, displayLabels);
            })
        .toList();
  }

  private List<MobilePushOutboxView> enrichOutboxViews(final List<MobilePushOutbox> rows) {
    if (rows == null || rows.isEmpty()) {
      return List.of();
    }
    boolean userVisible = visible(MobilePushOutboxView.class, "userId");
    boolean tenantVisible = visible(MobilePushOutboxView.class, "tenantId");
    GlobalAuditIdentityLabels labels = GlobalAuditIdentityLabels.EMPTY;
    if (identityDirectory != null && (userVisible || tenantVisible)) {
      Set<String> userIds = new LinkedHashSet<>();
      Set<String> tenantIds = new LinkedHashSet<>();
      for (MobilePushOutbox row : rows) {
        if (userVisible) {
          addIfValid(userIds, row.getUserId());
        }
        if (tenantVisible) {
          addIfValid(tenantIds, row.getTenantId());
        }
      }
      labels = resolveSafely(userIds, tenantIds);
    }
    GlobalAuditIdentityLabels resolved = labels;
    return rows.stream()
        .map(
            row -> {
              Map<String, ReferenceLabel> map = new LinkedHashMap<>();
              if (userVisible && validId(row.getUserId())) {
                map.put(
                    "userId",
                    ReferenceLabel.of(row.getUserId(), resolved.users().get(row.getUserId())));
              }
              if (tenantVisible && validId(row.getTenantId())) {
                map.put(
                    "tenantId",
                    ReferenceLabel.of(
                        row.getTenantId(), resolved.tenants().get(row.getTenantId())));
              }
              return toOutboxView(row, map.isEmpty() ? null : map);
            })
        .toList();
  }

  private GlobalAuditIdentityLabels resolveSafely(
      final Set<String> userIds, final Set<String> tenantIds) {
    if (identityDirectory == null || (userIds.isEmpty() && tenantIds.isEmpty())) {
      return GlobalAuditIdentityLabels.EMPTY;
    }
    try {
      return identityDirectory.resolveGlobal(
          new GlobalAuditIdentityRequest(userIds, tenantIds, Set.of(), Set.of()));
    } catch (RuntimeException ignored) {
      return GlobalAuditIdentityLabels.EMPTY;
    }
  }

  private static boolean visible(final Class<?> modelClass, final String field) {
    String access = FieldPermissionPolicy.access(modelClass, field);
    return !FieldPermissionPolicy.hidden(access) && !"MASKED".equals(access);
  }

  private static boolean validId(final String value) {
    return value != null
        && !value.isBlank()
        && value.codePointCount(0, value.length()) <= 64
        && value.equals(value.strip())
        && !"***".equals(value);
  }

  private static void addIfValid(final Set<String> target, final String value) {
    if (validId(value) && target.size() < 100) {
      target.add(value);
    }
  }

  private static AdminMobileDeviceView toDeviceView(
      final MobilePushDevice device, final Map<String, ReferenceLabel> displayLabels) {
    return new AdminMobileDeviceView(
        device.getId(),
        device.getUserId(),
        device.getDeviceId(),
        device.getPlatform(),
        device.getPushChannel(),
        MobilePushDeviceServiceImpl.maskToken(device.getPushToken()),
        device.getAppVersion(),
        device.getOsVersion(),
        device.getLocale(),
        device.isActive(),
        device.getLastSeenAt(),
        device.getCreatedAt(),
        displayLabels);
  }

  private static MobilePushOutboxView toOutboxView(
      final MobilePushOutbox entry, final Map<String, ReferenceLabel> displayLabels) {
    return new MobilePushOutboxView(
        entry.getId(),
        entry.getUserId(),
        entry.getTenantId(),
        entry.getSource(),
        entry.getPriority(),
        entry.getSanitizedTitle(),
        entry.getRoutePath(),
        entry.getStatus(),
        entry.getAttempts(),
        entry.getNextAttemptAt(),
        entry.getSentAt(),
        entry.getLastError(),
        entry.getCreatedAt(),
        displayLabels);
  }

  private static String trimToNull(final String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    return value.trim();
  }

  private static String requireId(final String value, final String message) {
    String normalized = trimToNull(value);
    if (normalized == null) {
      throw new IllegalArgumentException(message);
    }
    return normalized;
  }
}
