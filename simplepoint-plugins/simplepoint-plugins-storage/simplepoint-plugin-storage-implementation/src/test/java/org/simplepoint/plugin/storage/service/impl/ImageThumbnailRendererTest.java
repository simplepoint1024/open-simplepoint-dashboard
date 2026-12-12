package org.simplepoint.plugin.storage.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.storage.api.spi.ObjectStorageReadResult;

class ImageThumbnailRendererTest {

  @Test
  void normalizeWidthSnapsRequestedSizesToBoundedBuckets() {
    assertNull(ImageThumbnailRenderer.normalizeWidth(null));
    assertNull(ImageThumbnailRenderer.normalizeWidth(0));
    assertNull(ImageThumbnailRenderer.normalizeWidth(-10));
    assertEquals(64, ImageThumbnailRenderer.normalizeWidth(40));
    assertEquals(128, ImageThumbnailRenderer.normalizeWidth(128));
    assertEquals(256, ImageThumbnailRenderer.normalizeWidth(200));
    assertEquals(512, ImageThumbnailRenderer.normalizeWidth(4096));
  }

  @Test
  void renderAndCacheResizesLargeOpaqueImageAndSupportsEviction() throws Exception {
    BufferedImage large = new BufferedImage(1200, 1200, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = large.createGraphics();
    try {
      for (int y = 0; y < 1200; y += 8) {
        g.setColor(new Color((y * 13) % 255, (y * 29) % 255, (y * 53) % 255));
        g.fillRect(0, y, 1200, 8);
      }
    } finally {
      g.dispose();
    }
    ByteArrayOutputStream png = new ByteArrayOutputStream();
    ImageIO.write(large, "png", png);
    byte[] original = png.toByteArray();

    ImageThumbnailRenderer renderer = new ImageThumbnailRenderer();
    ObjectStorageReadResult source =
        new ObjectStorageReadResult(
            new ByteArrayInputStream(original), "image/png", (long) original.length, "avatar.png");

    ObjectStorageReadResult resized = renderer.renderAndCache("img-1", source, 128);
    byte[] thumbBytes = resized.getInputStream().readAllBytes();
    BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(thumbBytes));

    assertEquals("image/jpeg", resized.getContentType());
    assertNotNull(decoded);
    assertEquals(128, decoded.getWidth());
    assertEquals(128, decoded.getHeight());
    assertTrue(thumbBytes.length < original.length);

    ObjectStorageReadResult cached = renderer.getCached("img-1", 128);
    assertNotNull(cached);
    assertEquals(thumbBytes.length, cached.getInputStream().readAllBytes().length);

    renderer.evictByObjectIds(List.of("img-1"));
    assertNull(renderer.getCached("img-1", 128));
  }

  @Test
  void renderAndCachePassesSvgThroughUnchanged() throws Exception {
    byte[] svg = "<svg xmlns='http://www.w3.org/2000/svg'></svg>".getBytes(StandardCharsets.UTF_8);
    ImageThumbnailRenderer renderer = new ImageThumbnailRenderer();
    ObjectStorageReadResult source =
        new ObjectStorageReadResult(
            new ByteArrayInputStream(svg), "image/svg+xml", (long) svg.length, "logo.svg");

    ObjectStorageReadResult result = renderer.renderAndCache("svg-1", source, 128);
    assertEquals("image/svg+xml", result.getContentType());
    assertEquals(svg.length, result.getInputStream().readAllBytes().length);
    assertNull(renderer.getCached("svg-1", 128));
  }

  @Test
  void renderAndCachePreservesCompleteStreamWhenUnknownLengthExceedsCap() throws Exception {
    int totalBytes = 20 * 1024 * 1024 + 4096;
    byte[] payload = new byte[totalBytes];
    payload[0] = 0x11;
    payload[totalBytes - 1] = 0x77;

    ImageThumbnailRenderer renderer = new ImageThumbnailRenderer();
    ObjectStorageReadResult source =
        new ObjectStorageReadResult(
            new ByteArrayInputStream(payload), "image/png", null, "huge.png");

    ObjectStorageReadResult result = renderer.renderAndCache("huge-1", source, 128);
    byte[] read = result.getInputStream().readAllBytes();
    assertEquals(totalBytes, read.length);
    assertEquals(0x11, read[0]);
    assertEquals(0x77, read[totalBytes - 1]);
    assertNull(renderer.getCached("huge-1", 128));
  }
}
