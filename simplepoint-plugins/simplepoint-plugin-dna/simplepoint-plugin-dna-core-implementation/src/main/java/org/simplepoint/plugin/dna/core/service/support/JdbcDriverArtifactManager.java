package org.simplepoint.plugin.dna.core.service.support;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.simplepoint.plugin.dna.core.api.entity.JdbcDriverDefinition;
import org.simplepoint.plugin.dna.core.api.properties.DnaProperties;
import org.simplepoint.plugin.dna.core.api.repository.JdbcDriverDefinitionRepository;
import org.simplepoint.plugin.dna.core.api.spi.JdbcDriverArtifactDownloader;
import org.simplepoint.plugin.dna.core.api.spi.JdbcDriverArtifactStorage;
import org.simplepoint.plugin.dna.core.service.support.JdbcDriverArtifactMetadataResolver.JdbcDriverArtifactMetadata;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/**
 * Coordinates driver downloads and artifact resolution.
 */
@Component
public class JdbcDriverArtifactManager {

  private final JdbcDriverDefinitionRepository repository;

  private final List<JdbcDriverArtifactDownloader> downloaders;

  private final JdbcDriverArtifactStorage storage;

  private final JdbcDriverArtifactMetadataResolver metadataResolver;

  private final DnaProperties properties;

  /**
   * Creates a driver artifact manager.
   *
   * @param repository repository
   * @param downloaders available downloaders
   * @param storage storage strategy
   * @param metadataResolver metadata resolver
   * @param properties DNA properties
   */
  public JdbcDriverArtifactManager(
      final JdbcDriverDefinitionRepository repository,
      final List<JdbcDriverArtifactDownloader> downloaders,
      final JdbcDriverArtifactStorage storage,
      final JdbcDriverArtifactMetadataResolver metadataResolver,
      final DnaProperties properties
  ) {
    this.repository = repository;
    this.downloaders = downloaders == null ? List.of() : List.copyOf(downloaders);
    this.storage = storage;
    this.metadataResolver = metadataResolver;
    this.properties = properties;
  }

  /**
   * Downloads a driver artifact and updates download metadata.
   *
   * @param driver driver definition
   * @return updated driver definition
   */
  public JdbcDriverDefinition download(final JdbcDriverDefinition driver) {
    return downloadInternal(driver, true);
  }

  /**
   * Downloads a driver artifact for a not-yet-persisted definition.
   *
   * @param driver driver definition draft
   * @return updated draft
   */
  public JdbcDriverDefinition downloadDraft(final JdbcDriverDefinition driver) {
    return downloadInternal(driver, false);
  }

  /**
   * Uploads a driver artifact and updates metadata.
   *
   * @param driver driver definition
   * @param file uploaded driver jar
   * @return updated driver definition
   */
  public JdbcDriverDefinition upload(final JdbcDriverDefinition driver, final MultipartFile file) {
    return uploadInternal(driver, file, true);
  }

  /**
   * Uploads a driver artifact for a not-yet-persisted definition.
   *
   * @param driver driver definition draft
   * @param file uploaded driver jar
   * @return updated draft
   */
  public JdbcDriverDefinition uploadDraft(final JdbcDriverDefinition driver, final MultipartFile file) {
    return uploadInternal(driver, file, false);
  }

  /**
   * Resolves driver metadata from an already downloaded local artifact.
   *
   * @param driver driver definition
   * @return updated driver definition
   */
  public JdbcDriverDefinition resolveLocalMetadata(final JdbcDriverDefinition driver) {
    JdbcDriverDefinition current = requireDriver(driver);
    Path artifactPath = resolveLocalArtifact(current);
    List<Path> extraPaths = parseExtraJarPaths(current);
    JdbcDriverArtifactMetadata metadata = metadataResolver.resolve(artifactPath, extraPaths, current);
    applyMetadata(current, metadata);
    current.setLocalJarPath(artifactPath.toString());
    return current;
  }

  /**
   * Uploads an extra dependency JAR (or ZIP bundle of JARs) for a multi-JAR driver.
   */
  public JdbcDriverDefinition uploadDependency(
      final JdbcDriverDefinition driver, final MultipartFile file) {
    JdbcDriverDefinition current = resolveCurrent(driver);
    MultipartFile uploadFile = requireUploadFile(file);
    String fileName = resolveUploadedFileName(uploadFile);
    Set<String> extraSet = new LinkedHashSet<>(parseExtraJarPathStrings(current));
    try {
      if (isZipFile(fileName)) {
        List<Path> extracted = extractZipJars(current, uploadFile.getInputStream());
        for (Path path : extracted) {
          extraSet.add(path.toString());
        }
      } else {
        try (InputStream inputStream = uploadFile.getInputStream()) {
          Path stored = storage.store(current, fileName, inputStream);
          extraSet.add(stored.toString());
        }
      }
      if (current.getLocalJarPath() != null) {
        extraSet.remove(current.getLocalJarPath().trim());
      }
      current.setExtraJarPaths(extraSet.isEmpty() ? null : String.join("\n", extraSet));
      if (hasStoredArtifact(current)) {
        resolveLocalMetadata(current);
      }
      current.setLastDownloadMessage("附加依赖 JAR 已更新（共 " + extraSet.size() + " 个附加包）");
      return repository.save(current);
    } catch (Exception ex) {
      throw new IllegalStateException("上传依赖驱动包失败: " + ex.getMessage(), ex);
    }
  }

  /**
   * Removes an extra dependency JAR from a multi-JAR driver definition.
   */
  public JdbcDriverDefinition removeDependency(
      final JdbcDriverDefinition driver, final String jarPath) {
    JdbcDriverDefinition current = resolveCurrent(driver);
    String target = trimToNull(jarPath);
    if (target == null) {
      throw new IllegalArgumentException("依赖驱动包路径不能为空");
    }
    Set<String> extraSet = new LinkedHashSet<>(parseExtraJarPathStrings(current));
    extraSet.remove(target);
    current.setExtraJarPaths(extraSet.isEmpty() ? null : String.join("\n", extraSet));
    current.setLastDownloadMessage("已移除依赖驱动包: " + Path.of(target).getFileName());
    return repository.save(current);
  }

  /**
   * Returns whether the driver already has a local artifact on disk.
   *
   * @param driver driver definition
   * @return true when a local artifact exists
   */
  public boolean hasStoredArtifact(final JdbcDriverDefinition driver) {
    if (driver == null) {
      return false;
    }
    String localJarPath = trimToNull(driver.getLocalJarPath());
    if (localJarPath == null) {
      return false;
    }
    try {
      return Files.exists(storage.resolve(localJarPath));
    } catch (IllegalArgumentException ex) {
      return false;
    }
  }

  /**
   * Ensures the driver artifact exists locally.
   *
   * @param driver driver definition
   * @return driver definition with local artifact
   */
  public JdbcDriverDefinition ensureDownloaded(final JdbcDriverDefinition driver) {
    if (driver == null) {
      throw new IllegalArgumentException("驱动定义不能为空");
    }
    String localJarPath = trimToNull(driver.getLocalJarPath());
    if (localJarPath != null && Files.exists(storage.resolve(localJarPath))) {
      return driver;
    }
    if (!Boolean.TRUE.equals(properties.getAutoDownloadDriver())) {
      throw new IllegalStateException("驱动尚未下载: " + driver.getCode());
    }
    return download(driver);
  }

  /**
   * Resolves all runtime artifact URLs (primary JAR plus optional multi-JAR dependencies).
   *
   * @param driver driver definition
   * @return artifact URLs
   */
  public URL[] resolveArtifactUrls(final JdbcDriverDefinition driver) {
    JdbcDriverDefinition resolved = ensureDownloaded(driver);
    try {
      List<URL> urls = new ArrayList<>();
      Path primary = storage.resolve(resolved.getLocalJarPath());
      urls.add(primary.toUri().toURL());
      for (Path extra : parseExtraJarPaths(resolved)) {
        if (!extra.equals(primary) && Files.exists(extra)) {
          urls.add(extra.toUri().toURL());
        }
      }
      return urls.toArray(URL[]::new);
    } catch (Exception ex) {
      throw new IllegalStateException("无法解析驱动文件路径: " + resolved.getLocalJarPath(), ex);
    }
  }

  private JdbcDriverDefinition downloadInternal(
      final JdbcDriverDefinition driver,
      final boolean persist
  ) {
    JdbcDriverDefinition current = resolveCurrent(driver);
    URI downloadUri = parseDownloadUri(resolveEffectiveDownloadUrl(current));
    JdbcDriverArtifactDownloader downloader = resolveDownloader(downloadUri);
    try (InputStream inputStream = downloader.download(current, downloadUri)) {
      String sourceHint = extractFileHint(downloadUri, current);
      if (isZipFile(sourceHint)) {
        List<Path> extracted = extractZipJars(current, inputStream);
        applyZipBundle(current, extracted, "下载驱动压缩包成功，已自动识别主驱动与依赖包");
      } else {
        Path storedPath = storage.store(current, sourceHint != null ? sourceHint : downloadUri.getPath(), inputStream);
        JdbcDriverArtifactMetadata metadata =
            metadataResolver.resolve(storedPath, parseExtraJarPaths(current), current);
        applyMetadata(current, metadata);
        current.setLocalJarPath(storedPath.toString());
        current.setDownloadedAt(Instant.now());
        current.setLastDownloadMessage("下载成功，已自动识别驱动元数据");
      }
      return persist ? repository.save(current) : current;
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      current.setLastDownloadMessage("下载失败: 下载任务被中断");
      if (persist) {
        repository.save(current);
      }
      throw new IllegalStateException("驱动下载被中断", ex);
    } catch (Exception ex) {
      current.setLastDownloadMessage("下载失败: " + ex.getMessage());
      if (persist) {
        repository.save(current);
      }
      throw new IllegalStateException("驱动下载失败: " + ex.getMessage(), ex);
    }
  }

  private JdbcDriverDefinition uploadInternal(
      final JdbcDriverDefinition driver,
      final MultipartFile file,
      final boolean persist
  ) {
    JdbcDriverDefinition current = resolveCurrent(driver);
    MultipartFile uploadFile = requireUploadFile(file);
    String uploadedName = resolveUploadedFileName(uploadFile);
    try (InputStream inputStream = uploadFile.getInputStream()) {
      if (isZipFile(uploadedName)) {
        List<Path> extracted = extractZipJars(current, inputStream);
        applyZipBundle(current, extracted, "上传驱动压缩包成功，已自动识别主驱动与依赖包");
      } else {
        Path storedPath = storage.store(current, uploadedName, inputStream);
        JdbcDriverArtifactMetadata metadata =
            metadataResolver.resolve(storedPath, parseExtraJarPaths(current), current);
        applyMetadata(current, metadata);
        current.setLocalJarPath(storedPath.toString());
        current.setDownloadedAt(Instant.now());
        current.setLastDownloadMessage("上传成功，已自动识别驱动元数据");
      }
      return persist ? repository.save(current) : current;
    } catch (Exception ex) {
      current.setLastDownloadMessage("上传失败: " + ex.getMessage());
      if (persist) {
        repository.save(current);
      }
      throw new IllegalStateException("驱动上传失败: " + ex.getMessage(), ex);
    }
  }

  private void applyZipBundle(
      final JdbcDriverDefinition current,
      final List<Path> extractedJars,
      final String successMessage) {
    if (extractedJars.isEmpty()) {
      throw new IllegalArgumentException("压缩包内未找到任何 .jar 驱动文件");
    }
    Path primary = null;
    JdbcDriverArtifactMetadata resolvedMeta = null;
    for (Path candidate : extractedJars) {
      try {
        resolvedMeta = metadataResolver.resolve(candidate, extractedJars, current);
        primary = candidate;
        break;
      } catch (RuntimeException ignored) {
        // Not the primary Driver jar; keep trying remaining jars in the bundle.
      }
    }
    if (primary == null || resolvedMeta == null) {
      throw new IllegalStateException("未能从驱动压缩包内的 JAR 中识别 JDBC Driver 实现");
    }
    applyMetadata(current, resolvedMeta);
    current.setLocalJarPath(primary.toString());
    Set<String> extras = new LinkedHashSet<>();
    for (Path path : extractedJars) {
      if (!path.equals(primary)) {
        extras.add(path.toString());
      }
    }
    current.setExtraJarPaths(extras.isEmpty() ? null : String.join("\n", extras));
    current.setDownloadedAt(Instant.now());
    current.setLastDownloadMessage(
        successMessage + (extras.isEmpty() ? "" : "（含 " + extras.size() + " 个依赖 JAR）"));
  }

  private List<Path> extractZipJars(
      final JdbcDriverDefinition driver, final InputStream zipStream) throws IOException {
    List<Path> stored = new ArrayList<>();
    try (ZipInputStream zis = new ZipInputStream(zipStream)) {
      ZipEntry entry;
      while ((entry = zis.getNextEntry()) != null) {
        if (entry.isDirectory()) {
          continue;
        }
        String rawName = entry.getName();
        int slash = Math.max(rawName.lastIndexOf('/'), rawName.lastIndexOf('\\'));
        String simpleName = slash >= 0 ? rawName.substring(slash + 1) : rawName;
        if (simpleName.isBlank() || !simpleName.toLowerCase(Locale.ROOT).endsWith(".jar")
            || simpleName.startsWith("._")) {
          continue;
        }
        Path temp = Files.createTempFile("dna-driver-entry-", ".jar");
        try {
          Files.copy(zis, temp, StandardCopyOption.REPLACE_EXISTING);
          try (InputStream entryIn = Files.newInputStream(temp)) {
            stored.add(storage.store(driver, simpleName, entryIn));
          }
        } finally {
          Files.deleteIfExists(temp);
        }
      }
    }
    return stored;
  }

  private List<Path> parseExtraJarPaths(final JdbcDriverDefinition driver) {
    List<Path> paths = new ArrayList<>();
    for (String entry : parseExtraJarPathStrings(driver)) {
      try {
        paths.add(storage.resolve(entry));
      } catch (IllegalArgumentException ignored) {
        // Ignore invalid legacy path entries.
      }
    }
    return paths;
  }

  private static List<String> parseExtraJarPathStrings(final JdbcDriverDefinition driver) {
    String raw = trimToNull(driver == null ? null : driver.getExtraJarPaths());
    if (raw == null) {
      return List.of();
    }
    List<String> list = new ArrayList<>();
    for (String line : raw.split("[\\r\\n,;]+")) {
      String trimmed = trimToNull(line);
      if (trimmed != null) {
        list.add(trimmed);
      }
    }
    return list;
  }

  private static String resolveEffectiveDownloadUrl(final JdbcDriverDefinition driver) {
    String explicit = trimToNull(driver.getDownloadUrl());
    if (explicit != null) {
      return explicit;
    }
    String maven = trimToNull(driver.getMavenCoordinates());
    if (maven != null) {
      return maven.toLowerCase(Locale.ROOT).startsWith("maven:") ? maven : "maven://" + maven;
    }
    return null;
  }

  private static String extractFileHint(
      final URI downloadUri, final JdbcDriverDefinition driver) {
    if (downloadUri == null) {
      return null;
    }
    if ("maven".equalsIgnoreCase(downloadUri.getScheme())) {
      String coords = trimToNull(driver == null ? null : driver.getMavenCoordinates());
      if (coords != null) {
        String[] parts = coords.replaceFirst("(?i)^maven:(?://)?", "").split(":");
        if (parts.length >= 3) {
          String classifier = parts.length == 4 && !parts[3].isBlank() ? "-" + parts[3].trim() : "";
          return parts[1].trim() + "-" + parts[2].trim() + classifier + ".jar";
        }
      }
    }
    String path = downloadUri.getPath();
    if (path != null && !path.isBlank()) {
      int idx = path.lastIndexOf('/');
      return idx >= 0 ? path.substring(idx + 1) : path;
    }
    return null;
  }

  private static boolean isZipFile(final String name) {
    return name != null && name.toLowerCase(Locale.ROOT).endsWith(".zip");
  }

  private JdbcDriverDefinition resolveCurrent(final JdbcDriverDefinition driver) {
    JdbcDriverDefinition current = requireDriver(driver);
    String id = trimToNull(current.getId());
    return id == null ? current : repository.findActiveById(id).orElse(current);
  }

  private static JdbcDriverDefinition requireDriver(final JdbcDriverDefinition driver) {
    if (driver == null) {
      throw new IllegalArgumentException("驱动定义不能为空");
    }
    return driver;
  }

  private Path resolveLocalArtifact(final JdbcDriverDefinition driver) {
    String localJarPath = trimToNull(driver.getLocalJarPath());
    if (localJarPath == null) {
      throw new IllegalStateException("驱动尚未下载: " + driver.getCode());
    }
    Path artifactPath = storage.resolve(localJarPath);
    if (!Files.exists(artifactPath)) {
      throw new IllegalStateException("驱动文件不存在: " + artifactPath);
    }
    return artifactPath;
  }

  private static void applyMetadata(
      final JdbcDriverDefinition driver,
      final JdbcDriverArtifactMetadata metadata
  ) {
    driver.setDriverClassName(metadata.driverClassName());
    driver.setJdbcUrlPattern(metadata.jdbcUrlPattern());
    driver.setVersion(trimToNull(metadata.version()));
  }

  private JdbcDriverArtifactDownloader resolveDownloader(final URI downloadUri) {
    return downloaders.stream()
        .filter(downloader -> downloader.supports(downloadUri))
        .findFirst()
        .orElseThrow(() -> new IllegalStateException("未找到可用的驱动下载器: " + downloadUri));
  }

  private static URI parseDownloadUri(final String downloadUrl) {
    String normalized = trimToNull(downloadUrl);
    if (normalized == null) {
      throw new IllegalArgumentException("驱动下载地址不能为空");
    }
    try {
      return URI.create(normalized);
    } catch (IllegalArgumentException ex) {
      throw new IllegalArgumentException("驱动下载地址格式不正确: " + normalized, ex);
    }
  }

  private static MultipartFile requireUploadFile(final MultipartFile file) {
    if (file == null || file.isEmpty()) {
      throw new IllegalArgumentException("驱动JAR不能为空");
    }
    return file;
  }

  private static String resolveUploadedFileName(final MultipartFile file) {
    String originalFileName = trimToNull(file.getOriginalFilename());
    if (originalFileName != null) {
      return originalFileName;
    }
    return trimToNull(file.getName());
  }

  private static String trimToNull(final String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }
}
