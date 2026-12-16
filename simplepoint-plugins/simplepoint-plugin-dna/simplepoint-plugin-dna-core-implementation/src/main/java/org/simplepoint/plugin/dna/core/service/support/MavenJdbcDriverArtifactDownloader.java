package org.simplepoint.plugin.dna.core.service.support;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.simplepoint.plugin.dna.core.api.entity.JdbcDriverDefinition;
import org.simplepoint.plugin.dna.core.api.properties.DnaProperties;
import org.simplepoint.plugin.dna.core.api.spi.JdbcDriverArtifactDownloader;
import org.springframework.stereotype.Component;

/**
 * Downloads JDBC driver artifacts from a Maven repository using {@code maven://groupId:artifactId:version}
 * coordinates.
 */
@Component
public class MavenJdbcDriverArtifactDownloader implements JdbcDriverArtifactDownloader {

  private static final String DEFAULT_MAVEN_REPO = "https://repo1.maven.org/maven2";

  private final DnaProperties properties;

  private final HttpClient httpClient =
      HttpClient.newBuilder()
          .connectTimeout(Duration.ofSeconds(15))
          .followRedirects(HttpClient.Redirect.NORMAL)
          .build();

  /** Creates a Maven JDBC driver artifact downloader backed by DNA properties. */
  public MavenJdbcDriverArtifactDownloader(final DnaProperties properties) {
    this.properties = properties;
  }

  @Override
  public boolean supports(final URI downloadUri) {
    return downloadUri != null
        && downloadUri.getScheme() != null
        && "maven".equalsIgnoreCase(downloadUri.getScheme());
  }

  /** Converts a Maven coordinate ({@code groupId:artifactId:version[:classifier]}) into a repository JAR URI. */
  public URI resolveArtifactUri(final JdbcDriverDefinition driver, final String coordinates) {
    if (coordinates == null || coordinates.isBlank()) {
      throw new IllegalArgumentException("Maven 坐标不能为空");
    }
    String normalized = coordinates.trim();
    if (normalized.toLowerCase().startsWith("maven://")) {
      normalized = normalized.substring("maven://".length()).trim();
    } else if (normalized.toLowerCase().startsWith("maven:")) {
      normalized = normalized.substring("maven:".length()).trim();
    }
    String[] parts = normalized.split(":");
    if (parts.length < 3 || parts.length > 4) {
      throw new IllegalArgumentException(
          "Maven 坐标格式应为 groupId:artifactId:version（可选 :classifier），当前值: " + coordinates);
    }
    String groupId = requireSegment(parts[0], "groupId");
    String artifactId = requireSegment(parts[1], "artifactId");
    String version = requireSegment(parts[2], "version");
    String classifier = parts.length == 4 && !parts[3].isBlank() ? "-" + parts[3].trim() : "";

    String repoBase = resolveRepositoryBase(driver);
    String groupPath = groupId.replace('.', '/');
    String fileName = artifactId + "-" + version + classifier + ".jar";
    String fullUrl = repoBase + "/" + groupPath + "/" + artifactId + "/" + version + "/" + fileName;
    return URI.create(fullUrl);
  }

  @Override
  public InputStream download(final JdbcDriverDefinition driver, final URI downloadUri)
      throws IOException, InterruptedException {
    String raw = downloadUri.getSchemeSpecificPart();
    if (raw != null && raw.startsWith("//")) {
      raw = raw.substring(2);
    }
    URI target = resolveArtifactUri(driver, raw);
    HttpRequest request =
        HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(60)).GET().build();
    HttpResponse<InputStream> response =
        httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
    int statusCode = response.statusCode();
    if (statusCode >= 200 && statusCode < 300) {
      return response.body();
    }
    try (InputStream body = response.body()) {
      if (body != null) {
        body.readAllBytes();
      }
    }
    throw new IllegalStateException(
        "从 Maven 仓库下载驱动失败 (HTTP " + statusCode + "): " + target);
  }

  private String resolveRepositoryBase(final JdbcDriverDefinition driver) {
    String custom =
        driver == null || driver.getMavenRepositoryUrl() == null
            ? null
            : driver.getMavenRepositoryUrl().trim();
    String configured =
        properties == null || properties.getMavenRepositoryUrl() == null
            ? null
            : properties.getMavenRepositoryUrl().trim();
    String base =
        custom != null && !custom.isEmpty()
            ? custom
            : (configured != null && !configured.isEmpty() ? configured : DEFAULT_MAVEN_REPO);
    while (base.endsWith("/")) {
      base = base.substring(0, base.length() - 1);
    }
    return base;
  }

  private static String requireSegment(final String value, final String label) {
    String trimmed = value == null ? "" : value.trim();
    if (trimmed.isEmpty() || trimmed.contains("..") || trimmed.contains("/") || trimmed.contains("\\")) {
      throw new IllegalArgumentException("非法的 Maven " + label + ": " + value);
    }
    return trimmed;
  }
}
