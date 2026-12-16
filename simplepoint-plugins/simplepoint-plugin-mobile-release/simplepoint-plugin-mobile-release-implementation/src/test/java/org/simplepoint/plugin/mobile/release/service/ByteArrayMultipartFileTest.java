package org.simplepoint.plugin.mobile.release.service;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ByteArrayMultipartFileTest {

  @Test
  void exposesMetadataDefensiveBytesAndTransfersToDisk(@TempDir final Path tempDir)
      throws Exception {
    byte[] source = "apk-binary".getBytes(StandardCharsets.UTF_8);
    ByteArrayMultipartFile file =
        new ByteArrayMultipartFile(
            "file", "app.apk", "application/vnd.android.package-archive", source);
    source[0] = 'X';

    assertEquals("file", file.getName());
    assertEquals("app.apk", file.getOriginalFilename());
    assertEquals("application/vnd.android.package-archive", file.getContentType());
    assertFalse(file.isEmpty());
    assertEquals(10L, file.getSize());
    assertArrayEquals("apk-binary".getBytes(StandardCharsets.UTF_8), file.getBytes());

    try (InputStream in = file.getInputStream()) {
      assertArrayEquals("apk-binary".getBytes(StandardCharsets.UTF_8), in.readAllBytes());
    }

    File target = tempDir.resolve("copied.apk").toFile();
    file.transferTo(target);
    assertArrayEquals("apk-binary".getBytes(StandardCharsets.UTF_8), Files.readAllBytes(target.toPath()));

    ByteArrayMultipartFile empty = new ByteArrayMultipartFile("file", "empty.apk", null, null);
    assertTrue(empty.isEmpty());
    assertEquals(0L, empty.getSize());
  }
}
