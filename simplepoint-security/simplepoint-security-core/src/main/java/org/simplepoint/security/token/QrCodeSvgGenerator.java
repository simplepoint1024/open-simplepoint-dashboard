/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.security.token;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.util.StringUtils;

/**
 * Generates self-contained inline SVG QR codes on the server without external CDN scripts.
 */
public final class QrCodeSvgGenerator {

  private static final int DEFAULT_SIZE = 220;
  private static final int QUIET_ZONE = 2;

  private QrCodeSvgGenerator() {}

  /**
   * Renders a QR code SVG with default dimensions.
   *
   * @param content payload to encode
   * @return standalone inline SVG markup
   */
  public static String generateSvg(final String content) {
    return generateSvg(content, DEFAULT_SIZE);
  }

  /**
   * Renders a QR code SVG with the given display pixel size.
   *
   * @param content payload to encode
   * @param sizePx width and height in pixels (clamped to 120..512)
   * @return standalone inline SVG markup
   */
  public static String generateSvg(final String content, final int sizePx) {
    if (!StringUtils.hasText(content)) {
      throw new IllegalArgumentException("QR code content must not be blank");
    }
    final int boundedSize = Math.max(120, Math.min(sizePx, 512));
    Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
    hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
    hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
    hints.put(EncodeHintType.MARGIN, QUIET_ZONE);
    BitMatrix matrix;
    try {
      matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints);
    } catch (WriterException ex) {
      throw new IllegalStateException("Failed to generate QR code SVG", ex);
    }
    int width = matrix.getWidth();
    int height = matrix.getHeight();
    StringBuilder path = new StringBuilder();
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        if (matrix.get(x, y)) {
          path.append('M').append(x).append(' ').append(y).append("h1v1h-1z");
        }
      }
    }
    return "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 "
        + width
        + " "
        + height
        + "\" width=\""
        + boundedSize
        + "\" height=\""
        + boundedSize
        + "\" shape-rendering=\"crispEdges\" role=\"img\" aria-label=\"QR Code\">"
        + "<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>"
        + "<path d=\""
        + path
        + "\" fill=\"#111827\"/>"
        + "</svg>";
  }
}
