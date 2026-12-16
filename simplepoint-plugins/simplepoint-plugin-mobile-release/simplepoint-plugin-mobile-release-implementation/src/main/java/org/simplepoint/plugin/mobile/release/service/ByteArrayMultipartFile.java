package org.simplepoint.plugin.mobile.release.service;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Arrays;
import org.springframework.web.multipart.MultipartFile;

/** Lightweight in-memory {@link MultipartFile} adapter for uploading validated package bytes. */
final class ByteArrayMultipartFile implements MultipartFile {

  private final String name;
  private final String originalFilename;
  private final String contentType;
  private final byte[] content;

  ByteArrayMultipartFile(
      final String name,
      final String originalFilename,
      final String contentType,
      final byte[] content) {
    this.name = name;
    this.originalFilename = originalFilename;
    this.contentType = contentType;
    this.content = content == null ? new byte[0] : Arrays.copyOf(content, content.length);
  }

  @Override
  public String getName() {
    return name;
  }

  @Override
  public String getOriginalFilename() {
    return originalFilename;
  }

  @Override
  public String getContentType() {
    return contentType;
  }

  @Override
  public boolean isEmpty() {
    return content.length == 0;
  }

  @Override
  public long getSize() {
    return content.length;
  }

  @Override
  public byte[] getBytes() {
    return Arrays.copyOf(content, content.length);
  }

  @Override
  public InputStream getInputStream() {
    return new ByteArrayInputStream(content);
  }

  @Override
  public void transferTo(final File dest) throws IOException {
    Files.write(dest.toPath(), content);
  }
}
