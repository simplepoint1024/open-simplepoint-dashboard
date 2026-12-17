package org.simplepoint.plugin.mobile.release.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.query.CollectionQuery;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.mobile.release.api.MobileReleaseException;
import org.simplepoint.plugin.mobile.release.api.entity.MobileAppReleaseEntity;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileLatestReleasesView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobilePackageDownloadPayload;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleasePageView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUpdateCheckView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUploadResult;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUpsertRequest;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleasePlatform;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseStatus;
import org.simplepoint.plugin.mobile.release.api.service.MobileReleaseService;
import org.simplepoint.plugin.mobile.release.repository.MobileAppReleaseRepository;
import org.simplepoint.plugin.storage.api.entity.ObjectStorageObject;
import org.simplepoint.plugin.storage.api.model.ObjectStorageSourceContent;
import org.simplepoint.plugin.storage.api.model.ObjectStorageUploadRequest;
import org.simplepoint.plugin.storage.api.service.ObjectStorageObjectService;
import org.simplepoint.plugin.storage.api.service.ObjectStorageSourceService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Authoritative domain service managing mobile application release records, package uploads,
 * highest-build latest resolution, client update checks, and published package downloads.
 */
@Service
public class MobileReleaseServiceImpl implements MobileReleaseService {

  private static final String DEFAULT_SYSTEM_STORAGE_TENANT = "__system__";
  private static final String STORAGE_UPLOAD_DIRECTORY = "mobile-releases";

  private final MobileAppReleaseRepository repository;
  private final ObjectStorageSourceService objectStorageSourceService;
  private final ObjectProvider<ObjectStorageObjectService> objectStorageObjectServiceProvider;
  private final Clock clock;

  /**
   * Creates the mobile release domain service using the UTC system clock.
   *
   * @param repository mobile release JPA repository
   * @param objectStorageSourceService routed storage source service for package downloads
   * @param objectStorageObjectServiceProvider optional co-located object storage service for
   *     package uploads
   */
  @Autowired
  public MobileReleaseServiceImpl(
      final MobileAppReleaseRepository repository,
      final ObjectStorageSourceService objectStorageSourceService,
      final ObjectProvider<ObjectStorageObjectService> objectStorageObjectServiceProvider) {
    this(repository, objectStorageSourceService, objectStorageObjectServiceProvider, Clock.systemUTC());
  }

  MobileReleaseServiceImpl(
      final MobileAppReleaseRepository repository,
      final ObjectStorageSourceService objectStorageSourceService,
      final ObjectProvider<ObjectStorageObjectService> objectStorageObjectServiceProvider,
      final Clock clock) {
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
    this.objectStorageSourceService =
        Objects.requireNonNull(
            objectStorageSourceService, "objectStorageSourceService must not be null");
    this.objectStorageObjectServiceProvider =
        Objects.requireNonNull(
            objectStorageObjectServiceProvider,
            "objectStorageObjectServiceProvider must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  @Transactional(readOnly = true)
  public MobileReleasePageView list(
      final String platform,
      final String status,
      final String keyword,
      final int page,
      final int size) {
    requireViewAccess();
    String normalizedPlatform =
        MobileReleaseVersionComparator.trimToNull(platform) == null
            ? null
            : MobileReleaseVersionComparator.normalizePlatform(platform);
    String normalizedStatus =
        MobileReleaseVersionComparator.trimToNull(status) == null
            ? null
            : MobileReleaseVersionComparator.normalizeStatus(status);
    String normalizedKeyword = MobileReleaseVersionComparator.trimToNull(keyword);
    String lowerKeyword =
        normalizedKeyword == null ? null : normalizedKeyword.toLowerCase(Locale.ROOT);

    int safePage = Math.max(page, 0);
    int safeSize =
        size <= 0
            ? TablePagination.DEFAULT_PAGE_SIZE
            : Math.min(size, TablePagination.MAX_PAGE_SIZE);

    List<MobileAppReleaseEntity> active =
        repository.findAllByDeletedAtIsNullOrderByBuildNumberDescCreatedAtDesc();
    Map<String, String> latestPublishedByPlatform = resolveLatestPublishedIds(active);

    List<MobileAppReleaseEntity> filtered =
        active.stream()
            .filter(
                entity ->
                    normalizedPlatform == null || normalizedPlatform.equals(entity.getPlatform()))
            .filter(
                entity -> normalizedStatus == null || normalizedStatus.equals(entity.getStatus()))
            .filter(entity -> matchesKeyword(entity, lowerKeyword))
            .toList();

    long totalElements = filtered.size();
    int totalPages = totalElements == 0 ? 0 : (int) ((totalElements + safeSize - 1) / safeSize);
    int fromIndex = Math.min(safePage * safeSize, filtered.size());
    int toIndex = Math.min(fromIndex + safeSize, filtered.size());

    List<MobileReleaseView> content =
        filtered.subList(fromIndex, toIndex).stream()
            .map(
                entity ->
                    toView(
                        entity,
                        isLatestPublished(
                            entity, latestPublishedByPlatform.get(entity.getPlatform()))))
            .toList();
    return new MobileReleasePageView(content, safePage, safeSize, totalElements, totalPages);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<MobileReleaseView> queryPage(
      final Map<String, String> filters, final Pageable pageable) {
    requireViewAccess();
    Pageable effectivePageable =
        pageable == null ? PageRequest.of(0, TablePagination.DEFAULT_PAGE_SIZE) : pageable;
    CollectionQuery.Prepared<MobileReleaseView> query =
        CollectionQuery.prepare(
            MobileReleaseView.class,
            filters,
            effectivePageable,
            Comparator.comparing(
                    MobileReleaseView::buildNumber,
                    Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(
                    MobileReleaseView::id, Comparator.nullsLast(String::compareTo)));
    List<MobileAppReleaseEntity> active =
        repository.findAllByDeletedAtIsNullOrderByBuildNumberDescCreatedAtDesc();
    Map<String, String> latestPublishedByPlatform = resolveLatestPublishedIds(active);
    List<MobileReleaseView> views =
        active.stream()
            .map(
                entity ->
                    toView(
                        entity,
                        isLatestPublished(
                            entity, latestPublishedByPlatform.get(entity.getPlatform()))))
            .toList();
    return query.page(views);
  }

  @Override
  @Transactional(readOnly = true)
  public MobileReleaseView getById(final String id) {
    requireViewAccess();
    MobileAppReleaseEntity entity = requireActiveEntity(id);
    return toViewWithLatestCheck(entity);
  }

  @Override
  @Transactional(readOnly = true)
  public MobileLatestReleasesView getLatestPublishedReleases() {
    MobileReleaseView android =
        repository
            .findTopByPlatformAndStatusAndDeletedAtIsNullOrderByBuildNumberDesc(
                MobileReleasePlatform.ANDROID.name(), MobileReleaseStatus.PUBLISHED.name())
            .map(entity -> toView(entity, true))
            .orElse(null);
    MobileReleaseView ios =
        repository
            .findTopByPlatformAndStatusAndDeletedAtIsNullOrderByBuildNumberDesc(
                MobileReleasePlatform.IOS.name(), MobileReleaseStatus.PUBLISHED.name())
            .map(entity -> toView(entity, true))
            .orElse(null);
    return new MobileLatestReleasesView(android, ios);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public MobileReleaseView create(final MobileReleaseUpsertRequest request) {
    AuthorizationContext context = requireManageAccess();
    ValidatedUpsert validated = validateUpsertRequest(request);
    if (repository.existsByPlatformAndBuildNumberAndDeletedAtIsNull(
        validated.platform(), validated.buildNumber())) {
      throw duplicateBuildNumber(validated.platform(), validated.buildNumber());
    }
    boolean publishNow = Boolean.TRUE.equals(request.publishNow());
    if (publishNow) {
      requireDownloadSource(validated.downloadUrl(), validated.storageObjectId());
    }
    ResolvedStorageBinding storageBinding =
        resolveStorageBinding(
            validated.storageObjectId(),
            validated.fileName(),
            validated.fileSize(),
            null,
            context);

    MobileAppReleaseEntity entity = new MobileAppReleaseEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setPlatform(validated.platform());
    entity.setVersionName(validated.versionName());
    entity.setBuildNumber(validated.buildNumber());
    entity.setForceUpdate(validated.forceUpdate());
    entity.setMinSupportedBuildNumber(validated.minSupportedBuildNumber());
    entity.setReleaseNotes(validated.releaseNotes());
    entity.setDownloadUrl(validated.downloadUrl());
    entity.setStorageObjectId(validated.storageObjectId());
    entity.setStorageTenantId(storageBinding.storageTenantId());
    entity.setFileName(storageBinding.fileName());
    entity.setFileSize(storageBinding.fileSize());
    entity.setSha256(validated.sha256());
    Instant now = clock.instant();
    String actorId = actorId(context);
    if (publishNow) {
      entity.setStatus(MobileReleaseStatus.PUBLISHED.name());
      entity.setPublishedAt(now);
      entity.setPublishedBy(actorId);
    } else {
      entity.setStatus(MobileReleaseStatus.DRAFT.name());
    }
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    entity.setCreatedBy(actorId);
    entity.setUpdatedBy(actorId);

    MobileAppReleaseEntity saved = repository.save(entity);
    return toViewWithLatestCheck(saved);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public MobileReleaseView update(final String id, final MobileReleaseUpsertRequest request) {
    AuthorizationContext context = requireManageAccess();
    MobileAppReleaseEntity entity = requireActiveEntity(id);
    ValidatedUpsert validated = validateUpsertRequest(request);
    if (repository.existsByPlatformAndBuildNumberAndIdNotAndDeletedAtIsNull(
        validated.platform(), validated.buildNumber(), entity.getId())) {
      throw duplicateBuildNumber(validated.platform(), validated.buildNumber());
    }
    boolean willBePublished =
        MobileReleaseStatus.PUBLISHED.name().equals(entity.getStatus())
            || Boolean.TRUE.equals(request.publishNow());
    if (willBePublished) {
      requireDownloadSource(validated.downloadUrl(), validated.storageObjectId());
    }
    String existingStorageTenant =
        Objects.equals(entity.getStorageObjectId(), validated.storageObjectId())
            ? entity.getStorageTenantId()
            : null;
    ResolvedStorageBinding storageBinding =
        resolveStorageBinding(
            validated.storageObjectId(),
            validated.fileName(),
            validated.fileSize(),
            existingStorageTenant,
            context);

    entity.setPlatform(validated.platform());
    entity.setVersionName(validated.versionName());
    entity.setBuildNumber(validated.buildNumber());
    entity.setForceUpdate(validated.forceUpdate());
    entity.setMinSupportedBuildNumber(validated.minSupportedBuildNumber());
    entity.setReleaseNotes(validated.releaseNotes());
    entity.setDownloadUrl(validated.downloadUrl());
    entity.setStorageObjectId(validated.storageObjectId());
    entity.setStorageTenantId(storageBinding.storageTenantId());
    entity.setFileName(storageBinding.fileName());
    entity.setFileSize(storageBinding.fileSize());
    entity.setSha256(validated.sha256());
    Instant now = clock.instant();
    String actorId = actorId(context);
    if (Boolean.TRUE.equals(request.publishNow())
        && !MobileReleaseStatus.PUBLISHED.name().equals(entity.getStatus())) {
      entity.setStatus(MobileReleaseStatus.PUBLISHED.name());
      entity.setPublishedAt(now);
      entity.setPublishedBy(actorId);
    }
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actorId);

    MobileAppReleaseEntity saved = repository.save(entity);
    return toViewWithLatestCheck(saved);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public MobileReleaseView publish(final String id) {
    AuthorizationContext context = requireManageAccess();
    MobileAppReleaseEntity entity = requireActiveEntity(id);
    requireDownloadSource(entity.getDownloadUrl(), entity.getStorageObjectId());
    if (MobileReleaseStatus.PUBLISHED.name().equals(entity.getStatus())) {
      return toViewWithLatestCheck(entity);
    }
    Instant now = clock.instant();
    String actorId = actorId(context);
    entity.setStatus(MobileReleaseStatus.PUBLISHED.name());
    entity.setPublishedAt(now);
    entity.setPublishedBy(actorId);
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actorId);
    MobileAppReleaseEntity saved = repository.save(entity);
    return toViewWithLatestCheck(saved);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public MobileReleaseView deprecate(final String id) {
    AuthorizationContext context = requireManageAccess();
    MobileAppReleaseEntity entity = requireActiveEntity(id);
    Instant now = clock.instant();
    entity.setStatus(MobileReleaseStatus.DEPRECATED.name());
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actorId(context));
    MobileAppReleaseEntity saved = repository.save(entity);
    return toView(saved, false);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void delete(final String id) {
    AuthorizationContext context = requireManageAccess();
    MobileAppReleaseEntity entity = requireActiveEntity(id);
    Instant now = clock.instant();
    entity.setDeletedAt(now);
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actorId(context));
    repository.save(entity);
  }

  @Override
  @Transactional(readOnly = true)
  public MobileReleaseUpdateCheckView checkUpdate(
      final String platform, final Long currentBuildNumber, final String currentVersionName) {
    String normalizedPlatform = MobileReleaseVersionComparator.normalizePlatform(platform);
    String normalizedCurrentVersion =
        MobileReleaseVersionComparator.trimToNull(currentVersionName);
    Optional<MobileAppReleaseEntity> latestOpt =
        repository.findTopByPlatformAndStatusAndDeletedAtIsNullOrderByBuildNumberDesc(
            normalizedPlatform, MobileReleaseStatus.PUBLISHED.name());
    if (latestOpt.isEmpty()) {
      return new MobileReleaseUpdateCheckView(
          false,
          false,
          normalizedPlatform,
          normalizedCurrentVersion,
          currentBuildNumber,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null);
    }
    MobileAppReleaseEntity latest = latestOpt.get();
    long latestBuild = latest.getBuildNumber() == null ? 0L : latest.getBuildNumber();
    boolean hasBuildNumber = currentBuildNumber != null && currentBuildNumber > 0L;
    boolean hasUpdate;
    if (hasBuildNumber) {
      hasUpdate = latestBuild > currentBuildNumber;
    } else if (normalizedCurrentVersion == null) {
      hasUpdate = true;
    } else {
      hasUpdate =
          MobileReleaseVersionComparator.compareSemVer(
                  latest.getVersionName(), normalizedCurrentVersion)
              > 0;
    }
    boolean belowMinSupported =
        latest.getMinSupportedBuildNumber() != null
            && hasBuildNumber
            && currentBuildNumber < latest.getMinSupportedBuildNumber();
    boolean effectiveForceUpdate = hasUpdate && (latest.isForceUpdate() || belowMinSupported);

    return new MobileReleaseUpdateCheckView(
        hasUpdate,
        effectiveForceUpdate,
        normalizedPlatform,
        normalizedCurrentVersion,
        currentBuildNumber,
        latest.getId(),
        latest.getVersionName(),
        latest.getBuildNumber(),
        latest.getMinSupportedBuildNumber(),
        latest.getReleaseNotes(),
        MobileReleaseVersionComparator.resolveEffectiveDownloadUrl(latest),
        latest.getFileName(),
        latest.getFileSize(),
        latest.getSha256(),
        latest.getPublishedAt());
  }

  @Override
  @Transactional(readOnly = true)
  public MobilePackageDownloadPayload downloadPublishedPackage(final String id) {
    MobileAppReleaseEntity entity = requireActiveEntity(id);
    if (!MobileReleaseStatus.PUBLISHED.name().equals(entity.getStatus())) {
      throw new MobileReleaseException(
          404,
          "MOBILE_RELEASE_NOT_PUBLISHED",
          "mobileRelease.error.releaseNotPublished",
          "该移动版本尚未发布或已下线，无法下载安装包");
    }
    String storageObjectId = MobileReleaseVersionComparator.trimToNull(entity.getStorageObjectId());
    if (storageObjectId == null) {
      throw new MobileReleaseException(
          404,
          "MOBILE_RELEASE_PACKAGE_NOT_AVAILABLE",
          "mobileRelease.error.packageNotAvailable",
          "该版本未托管本地安装包，请使用外部下载地址");
    }
    String storageTenantId = MobileReleaseVersionComparator.trimToNull(entity.getStorageTenantId());
    if (storageTenantId == null) {
      storageTenantId = DEFAULT_SYSTEM_STORAGE_TENANT;
    }
    ObjectStorageSourceContent content;
    try {
      content =
          objectStorageSourceService.downloadSource(
              storageObjectId,
              storageTenantId,
              MobileReleaseModels.STORAGE_SOURCE_SERVICE_NAME,
              MobileReleaseModels.MAX_PACKAGE_BYTES);
    } catch (NoSuchElementException ex) {
      throw new MobileReleaseException(
          404,
          "MOBILE_RELEASE_PACKAGE_NOT_AVAILABLE",
          "mobileRelease.error.packageNotAvailable",
          "安装包文件不存在或已被移除",
          ex);
    } catch (IllegalArgumentException | IllegalStateException ex) {
      throw new MobileReleaseException(
          502,
          "MOBILE_RELEASE_PACKAGE_DOWNLOAD_FAILED",
          "mobileRelease.error.packageDownloadFailed",
          "下载安装包失败: " + ex.getMessage(),
          ex);
    }
    if (content == null || content.content() == null) {
      throw new MobileReleaseException(
          502,
          "MOBILE_RELEASE_PACKAGE_DOWNLOAD_FAILED",
          "mobileRelease.error.packageDownloadFailed",
          "对象存储返回了空的安装包内容");
    }
    byte[] bytes = content.content();
    String fileName = MobileReleaseVersionComparator.trimToNull(entity.getFileName());
    if (fileName == null) {
      fileName = MobileReleaseVersionComparator.trimToNull(content.fileName());
    }
    if (fileName == null) {
      String suffix =
          MobileReleasePlatform.ANDROID.name().equals(entity.getPlatform()) ? ".apk" : ".ipa";
      fileName = "app-" + entity.getVersionName() + suffix;
    }
    String contentType = MobileReleaseVersionComparator.contentTypeForFileName(fileName);
    String sha256 = MobileReleaseVersionComparator.trimToNull(entity.getSha256());
    if (sha256 == null) {
      sha256 = MobileReleaseVersionComparator.sha256Hex(bytes);
    }
    return new MobilePackageDownloadPayload(fileName, contentType, bytes.length, sha256, bytes);
  }

  @Override
  public MobileReleaseUploadResult uploadPackage(
      final String fileName, final String contentType, final byte[] bytes) {
    requireManageAccess();
    if (bytes == null || bytes.length == 0) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_EMPTY_FILE",
          "mobileRelease.error.invalidFile",
          "上传的安装包不能为空");
    }
    if (bytes.length > MobileReleaseModels.MAX_PACKAGE_BYTES) {
      throw new MobileReleaseException(
          413,
          "MOBILE_RELEASE_FILE_TOO_LARGE",
          "mobileRelease.error.fileTooLarge",
          "安装包大小不能超过 64 MiB");
    }
    final String sanitizedFileName = MobileReleaseVersionComparator.sanitizePackageFileName(fileName);
    ObjectStorageObjectService storage = objectStorageObjectServiceProvider.getIfAvailable();
    if (storage == null) {
      throw new MobileReleaseException(
          503,
          "MOBILE_RELEASE_STORAGE_UNAVAILABLE",
          "mobileRelease.error.storageUnavailable",
          "对象存储服务当前不可用，请使用外部下载地址或确认对象存储模块已启用");
    }
    ObjectStorageUploadRequest uploadRequest = new ObjectStorageUploadRequest();
    uploadRequest.setDirectory(STORAGE_UPLOAD_DIRECTORY);
    uploadRequest.setFileName(sanitizedFileName);
    uploadRequest.setSourceServiceName(MobileReleaseModels.STORAGE_SOURCE_SERVICE_NAME);

    final String normalizedContentType =
        MobileReleaseVersionComparator.contentTypeForFileName(sanitizedFileName);
    ByteArrayMultipartFile multipartFile =
        new ByteArrayMultipartFile("file", sanitizedFileName, normalizedContentType, bytes);
    ObjectStorageObject stored;
    try {
      stored = storage.upload(multipartFile, uploadRequest);
    } catch (IllegalArgumentException | IllegalStateException ex) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_UPLOAD_FAILED",
          "mobileRelease.error.uploadFailed",
          "上传安装包到对象存储失败: " + ex.getMessage(),
          ex);
    }
    if (stored == null || MobileReleaseVersionComparator.trimToNull(stored.getId()) == null) {
      throw new MobileReleaseException(
          502,
          "MOBILE_RELEASE_UPLOAD_FAILED",
          "mobileRelease.error.uploadFailed",
          "对象存储未返回有效的对象标识");
    }
    String sha256 = MobileReleaseVersionComparator.sha256Hex(bytes);
    return new MobileReleaseUploadResult(
        stored.getId(), sanitizedFileName, bytes.length, sha256, normalizedContentType);
  }

  private AuthorizationContext requireViewAccess() {
    return requireSystemAccess(false);
  }

  private AuthorizationContext requireManageAccess() {
    return requireSystemAccess(true);
  }

  private AuthorizationContext requireSystemAccess(final boolean manageRequired) {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    if (context == null
        || context.getUserId() == null
        || context.getUserId().isBlank()
        || context.getScopeType() != AuthorizationScopeType.SYSTEM) {
      throw new AccessDeniedException("仅系统工作台允许访问移动端发版管理");
    }
    boolean allowed =
        AuthorizationScopeGuards.isSystemAdministrator(context)
            || context.hasResource("mobile.releases.manage")
            || (!manageRequired && context.hasResource("mobile.releases.view"));
    if (!allowed) {
      throw new AccessDeniedException(
          manageRequired
              ? "缺少移动应用版本维护权限: mobile.releases.manage"
              : "缺少移动应用版本查看权限: mobile.releases.view");
    }
    return context;
  }

  private MobileAppReleaseEntity requireActiveEntity(final String id) {
    String normalizedId = MobileReleaseVersionComparator.trimToNull(id);
    if (normalizedId == null) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_REQUEST",
          "mobileRelease.error.invalidRequest",
          "版本标识不能为空");
    }
    return repository
        .findByIdAndDeletedAtIsNull(normalizedId)
        .orElseThrow(
            () ->
                new MobileReleaseException(
                    404,
                    "MOBILE_RELEASE_NOT_FOUND",
                    "mobileRelease.error.notFound",
                    "未找到移动应用版本: " + normalizedId));
  }

  private ValidatedUpsert validateUpsertRequest(final MobileReleaseUpsertRequest request) {
    if (request == null) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_REQUEST",
          "mobileRelease.error.invalidRequest",
          "版本提交参数不能为空");
    }
    String platform = MobileReleaseVersionComparator.normalizePlatform(request.platform());
    String versionName = MobileReleaseVersionComparator.validateVersionName(request.versionName());
    long buildNumber = MobileReleaseVersionComparator.validateBuildNumber(request.buildNumber());
    Long minSupportedBuildNumber =
        MobileReleaseVersionComparator.validateMinSupportedBuildNumber(
            request.minSupportedBuildNumber(), buildNumber);
    String releaseNotes =
        MobileReleaseVersionComparator.validateReleaseNotes(request.releaseNotes());
    String downloadUrl = MobileReleaseVersionComparator.validateDownloadUrl(request.downloadUrl());
    String storageObjectId =
        MobileReleaseVersionComparator.validateStorageObjectId(request.storageObjectId());
    String fileName = MobileReleaseVersionComparator.sanitizeOptionalFileName(request.fileName());
    Long fileSize = MobileReleaseVersionComparator.validateOptionalFileSize(request.fileSize());
    String sha256 = MobileReleaseVersionComparator.normalizeOptionalSha256(request.sha256());
    boolean forceUpdate = Boolean.TRUE.equals(request.forceUpdate());

    return new ValidatedUpsert(
        platform,
        versionName,
        buildNumber,
        forceUpdate,
        minSupportedBuildNumber,
        releaseNotes,
        downloadUrl,
        storageObjectId,
        fileName,
        fileSize,
        sha256);
  }

  private ResolvedStorageBinding resolveStorageBinding(
      final String storageObjectId,
      final String requestedFileName,
      final Long requestedFileSize,
      final String existingStorageTenantId,
      final AuthorizationContext context) {
    if (storageObjectId == null) {
      return new ResolvedStorageBinding(null, requestedFileName, requestedFileSize);
    }
    String storageTenantId = null;
    String resolvedFileName = requestedFileName;
    Long resolvedFileSize = requestedFileSize;

    ObjectStorageObjectService storage = objectStorageObjectServiceProvider.getIfAvailable();
    if (storage != null) {
      Optional<ObjectStorageObject> found = findActiveStorageObjectSafely(storage, storageObjectId);
      if (found.isPresent()) {
        ObjectStorageObject object = found.get();
        String objectSource =
            MobileReleaseVersionComparator.trimToNull(object.getSourceServiceName());
        if (objectSource != null
            && !MobileReleaseModels.STORAGE_SOURCE_SERVICE_NAME.equals(objectSource)) {
          throw new MobileReleaseException(
              400,
              "MOBILE_RELEASE_INVALID_STORAGE_OBJECT",
              "mobileRelease.error.invalidStorageObject",
              "指定的存储对象不属于移动版本发布服务");
        }
        storageTenantId = MobileReleaseVersionComparator.trimToNull(object.getTenantId());
        if (resolvedFileName == null) {
          resolvedFileName =
              MobileReleaseVersionComparator.sanitizeOptionalFileName(object.getOriginalFileName());
        }
        if (resolvedFileSize == null && object.getContentLength() != null) {
          resolvedFileSize = object.getContentLength();
        }
      }
    }
    if (storageTenantId == null) {
      storageTenantId = MobileReleaseVersionComparator.trimToNull(existingStorageTenantId);
    }
    if (storageTenantId == null && context != null) {
      storageTenantId =
          MobileReleaseVersionComparator.trimToNull(context.getAttribute("X-Tenant-Id"));
    }
    if (storageTenantId == null) {
      storageTenantId = DEFAULT_SYSTEM_STORAGE_TENANT;
    }
    return new ResolvedStorageBinding(storageTenantId, resolvedFileName, resolvedFileSize);
  }

  private static Optional<ObjectStorageObject> findActiveStorageObjectSafely(
      final ObjectStorageObjectService storage, final String storageObjectId) {
    try {
      return storage.findActiveById(storageObjectId);
    } catch (IllegalArgumentException ex) {
      return Optional.empty();
    }
  }

  private static void requireDownloadSource(
      final String downloadUrl, final String storageObjectId) {
    if (MobileReleaseVersionComparator.trimToNull(downloadUrl) == null
        && MobileReleaseVersionComparator.trimToNull(storageObjectId) == null) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_MISSING_PACKAGE_OR_URL",
          "mobileRelease.error.missingPackageOrUrl",
          "发布版本前必须提供外部下载地址或上传安装包");
    }
  }

  private static MobileReleaseException duplicateBuildNumber(
      final String platform, final long buildNumber) {
    return new MobileReleaseException(
        409,
        "MOBILE_RELEASE_DUPLICATE_BUILD_NUMBER",
        "mobileRelease.error.duplicateBuildNumber",
        "平台 " + platform + " 已存在相同的构建号: " + buildNumber);
  }

  private MobileReleaseView toViewWithLatestCheck(final MobileAppReleaseEntity entity) {
    boolean latest = false;
    if (MobileReleaseStatus.PUBLISHED.name().equals(entity.getStatus())) {
      latest =
          repository
              .findTopByPlatformAndStatusAndDeletedAtIsNullOrderByBuildNumberDesc(
                  entity.getPlatform(), MobileReleaseStatus.PUBLISHED.name())
              .map(top -> Objects.equals(top.getId(), entity.getId()))
              .orElse(false);
    }
    return toView(entity, latest);
  }

  private static Map<String, String> resolveLatestPublishedIds(
      final List<MobileAppReleaseEntity> active) {
    Map<String, MobileAppReleaseEntity> highest = new HashMap<>();
    for (MobileAppReleaseEntity entity : active) {
      if (!MobileReleaseStatus.PUBLISHED.name().equals(entity.getStatus())) {
        continue;
      }
      highest.merge(
          entity.getPlatform(),
          entity,
          (existing, candidate) ->
              Comparator.comparingLong(
                          (MobileAppReleaseEntity item) ->
                              item.getBuildNumber() == null ? 0L : item.getBuildNumber())
                      .compare(candidate, existing)
                  > 0
                  ? candidate
                  : existing);
    }
    Map<String, String> result = new HashMap<>();
    highest.forEach((platform, entity) -> result.put(platform, entity.getId()));
    return result;
  }

  private static boolean isLatestPublished(
      final MobileAppReleaseEntity entity, final String latestId) {
    return MobileReleaseStatus.PUBLISHED.name().equals(entity.getStatus())
        && latestId != null
        && latestId.equals(entity.getId());
  }

  private static boolean matchesKeyword(
      final MobileAppReleaseEntity entity, final String lowerKeyword) {
    if (lowerKeyword == null) {
      return true;
    }
    return containsIgnoreCase(entity.getVersionName(), lowerKeyword)
        || containsIgnoreCase(entity.getReleaseNotes(), lowerKeyword)
        || containsIgnoreCase(entity.getFileName(), lowerKeyword)
        || (entity.getBuildNumber() != null
            && String.valueOf(entity.getBuildNumber()).contains(lowerKeyword));
  }

  private static boolean containsIgnoreCase(final String value, final String lowerKeyword) {
    return value != null && value.toLowerCase(Locale.ROOT).contains(lowerKeyword);
  }

  private static MobileReleaseView toView(
      final MobileAppReleaseEntity entity, final boolean latest) {
    return new MobileReleaseView(
        entity.getId(),
        entity.getPlatform(),
        entity.getVersionName(),
        entity.getBuildNumber(),
        entity.getStatus(),
        entity.isForceUpdate(),
        entity.getMinSupportedBuildNumber(),
        entity.getReleaseNotes(),
        MobileReleaseVersionComparator.resolveEffectiveDownloadUrl(entity),
        entity.getStorageObjectId(),
        entity.getFileName(),
        entity.getFileSize(),
        entity.getSha256(),
        latest,
        entity.getPublishedAt(),
        entity.getPublishedBy(),
        entity.getCreatedAt(),
        entity.getUpdatedAt(),
        entity.getCreatedBy(),
        entity.getUpdatedBy(),
        entity.getVersion());
  }

  private static String actorId(final AuthorizationContext context) {
    return context == null
        ? null
        : MobileReleaseVersionComparator.trimToNull(context.getUserId());
  }

  private record ValidatedUpsert(
      String platform,
      String versionName,
      long buildNumber,
      boolean forceUpdate,
      Long minSupportedBuildNumber,
      String releaseNotes,
      String downloadUrl,
      String storageObjectId,
      String fileName,
      Long fileSize,
      String sha256) {}

  private record ResolvedStorageBinding(
      String storageTenantId, String fileName, Long fileSize) {}
}
