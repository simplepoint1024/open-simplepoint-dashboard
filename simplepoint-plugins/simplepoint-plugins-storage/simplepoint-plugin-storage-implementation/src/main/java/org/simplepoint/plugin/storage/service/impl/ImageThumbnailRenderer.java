/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.plugin.storage.service.impl;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.SequenceInputStream;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.simplepoint.plugin.storage.api.spi.ObjectStorageReadResult;

/**
 * Bounded on-demand thumbnail renderer and LRU cache for object-storage images.
 *
 * <p>Callers must authorize object access before reading from or populating this cache.
 */
final class ImageThumbnailRenderer {

  private static final int MAX_CACHE_ENTRIES = 128;
  private static final int MAX_CACHED_BYTES = 256 * 1024;
  private static final int MAX_SOURCE_BYTES = 20 * 1024 * 1024;
  private static final long MAX_PIXELS = 25_000_000L;
  private static final int SMALL_IMAGE_THRESHOLD = 64 * 1024;
  private static final float JPEG_QUALITY = 0.82f;
  private static final Set<String> RESIZABLE_TYPES =
      Set.of("image/jpeg", "image/jpg", "image/png", "image/bmp");

  private final Map<String, CachedThumbnail> cache =
      new LinkedHashMap<>(MAX_CACHE_ENTRIES, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(final Map.Entry<String, CachedThumbnail> eldest) {
          return size() > MAX_CACHE_ENTRIES;
        }
      };

  /** Snaps an arbitrary requested width to a small fixed bucket to bound cache cardinality. */
  static Integer normalizeWidth(final Integer requestedWidth) {
    if (requestedWidth == null || requestedWidth <= 0) {
      return null;
    }
    if (requestedWidth <= 64) {
      return 64;
    }
    if (requestedWidth <= 128) {
      return 128;
    }
    if (requestedWidth <= 256) {
      return 256;
    }
    return 512;
  }

  synchronized ObjectStorageReadResult getCached(final String objectId, final int targetWidth) {
    CachedThumbnail cached = cache.get(cacheKey(objectId, targetWidth));
    if (cached == null) {
      return null;
    }
    return new ObjectStorageReadResult(
        new ByteArrayInputStream(cached.bytes()),
        cached.contentType(),
        (long) cached.bytes().length,
        cached.fileName());
  }

  synchronized void evictByObjectIds(final Iterable<String> objectIds) {
    if (objectIds == null) {
      return;
    }
    for (String id : objectIds) {
      if (id == null || id.isBlank()) {
        continue;
      }
      String prefix = id + ":";
      cache.keySet().removeIf(key -> key.startsWith(prefix));
    }
  }

  ObjectStorageReadResult renderAndCache(
      final String objectId, final ObjectStorageReadResult source, final int targetWidth) {
    String contentType = normalizeType(source.getContentType());
    if (!RESIZABLE_TYPES.contains(contentType)) {
      return source;
    }
    if (source.getContentLength() != null && source.getContentLength() > MAX_SOURCE_BYTES) {
      return source;
    }
    var input = source.getInputStream();
    byte[] raw;
    try {
      raw = input.readNBytes(MAX_SOURCE_BYTES + 1);
    } catch (IOException ex) {
      closeQuietly(input);
      throw new IllegalStateException("读取图片内容失败: " + ex.getMessage(), ex);
    }
    if (raw.length > MAX_SOURCE_BYTES) {
      // Preserve the complete original image stream instead of truncating at MAX_SOURCE_BYTES + 1.
      return new ObjectStorageReadResult(
          new SequenceInputStream(new ByteArrayInputStream(raw), input),
          contentType,
          source.getContentLength(),
          source.getFileName());
    }
    closeQuietly(input);
    if (raw.length == 0) {
      return new ObjectStorageReadResult(
          new ByteArrayInputStream(raw), contentType, 0L, source.getFileName());
    }
    CachedThumbnail rendered = tryResize(raw, contentType, source.getFileName(), targetWidth);
    if (rendered.bytes().length <= MAX_CACHED_BYTES) {
      synchronized (this) {
        cache.put(cacheKey(objectId, targetWidth), rendered);
      }
    }
    return new ObjectStorageReadResult(
        new ByteArrayInputStream(rendered.bytes()),
        rendered.contentType(),
        (long) rendered.bytes().length,
        rendered.fileName());
  }

  private static CachedThumbnail tryResize(
      final byte[] raw, final String contentType, final String fileName, final int targetWidth) {
    try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(raw))) {
      if (iis == null) {
        return new CachedThumbnail(raw, contentType, fileName);
      }
      Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
      if (!readers.hasNext()) {
        return new CachedThumbnail(raw, contentType, fileName);
      }
      ImageReader reader = readers.next();
      try {
        reader.setInput(iis, true, true);
        int width = reader.getWidth(0);
        int height = reader.getHeight(0);
        if (width <= 0 || height <= 0 || (long) width * height > MAX_PIXELS) {
          return new CachedThumbnail(raw, contentType, fileName);
        }
        if (width <= targetWidth && raw.length <= SMALL_IMAGE_THRESHOLD) {
          return new CachedThumbnail(raw, contentType, fileName);
        }
        BufferedImage decoded = reader.read(0);
        if (decoded == null) {
          return new CachedThumbnail(raw, contentType, fileName);
        }
        int outWidth = Math.min(width, targetWidth);
        int outHeight = Math.max(1, (int) Math.round((double) height * outWidth / width));
        boolean hasAlpha = decoded.getColorModel().hasAlpha();
        BufferedImage scaled =
            new BufferedImage(
                outWidth, outHeight, hasAlpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = scaled.createGraphics();
        try {
          graphics.setRenderingHint(
              RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
          graphics.setRenderingHint(
              RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
          graphics.setRenderingHint(
              RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
          graphics.drawImage(decoded, 0, 0, outWidth, outHeight, null);
        } finally {
          graphics.dispose();
        }
        byte[] encoded = hasAlpha ? encodePng(scaled) : encodeJpeg(scaled);
        if (encoded == null || encoded.length == 0 || encoded.length >= raw.length) {
          return new CachedThumbnail(raw, contentType, fileName);
        }
        String outType = hasAlpha ? "image/png" : "image/jpeg";
        return new CachedThumbnail(encoded, outType, fileName);
      } finally {
        reader.dispose();
      }
    } catch (IOException | RuntimeException ex) {
      return new CachedThumbnail(raw, contentType, fileName);
    }
  }

  private static byte[] encodePng(final BufferedImage image) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    return ImageIO.write(image, "png", out) ? out.toByteArray() : null;
  }

  private static byte[] encodeJpeg(final BufferedImage image) throws IOException {
    Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
    if (!writers.hasNext()) {
      return null;
    }
    ImageWriter writer = writers.next();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (MemoryCacheImageOutputStream ios = new MemoryCacheImageOutputStream(out)) {
      writer.setOutput(ios);
      ImageWriteParam param = writer.getDefaultWriteParam();
      if (param.canWriteCompressed()) {
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(JPEG_QUALITY);
      }
      writer.write(null, new IIOImage(image, null, null), param);
      ios.flush();
      return out.toByteArray();
    } finally {
      writer.dispose();
    }
  }

  private static String normalizeType(final String contentType) {
    if (contentType == null) {
      return "";
    }
    int sep = contentType.indexOf(';');
    String base = sep >= 0 ? contentType.substring(0, sep) : contentType;
    return base.trim().toLowerCase(Locale.ROOT);
  }

  private static void closeQuietly(final java.io.InputStream input) {
    if (input == null) {
      return;
    }
    try {
      input.close();
    } catch (IOException ignored) {
      // Ignore secondary close errors during cleanup.
    }
  }

  private static String cacheKey(final String objectId, final int targetWidth) {
    return objectId + ":" + targetWidth;
  }

  private record CachedThumbnail(byte[] bytes, String contentType, String fileName) {}
}
