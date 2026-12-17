package org.simplepoint.plugin.invoice.service.parser;

import com.google.zxing.LuminanceSource;
import java.awt.image.BufferedImage;

/**
 * Pure-JDK {@link LuminanceSource} adapter backed by {@link BufferedImage} so ZXing QR decoding
 * works without requiring {@code zxing-javase}.
 */
public final class BufferedImageLuminanceSource extends LuminanceSource {

  private final byte[] luminances;
  private final int dataWidth;
  private final int dataHeight;
  private final int left;
  private final int top;

  /**
   * Creates a luminance source covering the entire buffered image.
   *
   * @param image source image
   */
  public BufferedImageLuminanceSource(final BufferedImage image) {
    this(image, 0, 0, image.getWidth(), image.getHeight());
  }

  /**
   * Creates a luminance source over a bounded rectangular region of a buffered image.
   *
   * @param image source image
   * @param left left x offset
   * @param top top y offset
   * @param width region width
   * @param height region height
   */
  public BufferedImageLuminanceSource(
      final BufferedImage image,
      final int left,
      final int top,
      final int width,
      final int height) {
    super(width, height);
    int sourceWidth = image.getWidth();
    int sourceHeight = image.getHeight();
    if (left + width > sourceWidth || top + height > sourceHeight) {
      throw new IllegalArgumentException("Crop rectangle does not fit within image data.");
    }
    this.dataWidth = sourceWidth;
    this.dataHeight = sourceHeight;
    this.left = left;
    this.top = top;
    int[] rgb = image.getRGB(0, 0, sourceWidth, sourceHeight, null, 0, sourceWidth);
    this.luminances = new byte[sourceWidth * sourceHeight];
    for (int i = 0; i < rgb.length; i++) {
      int pixel = rgb[i];
      int alpha = (pixel >>> 24) & 0xff;
      if (alpha == 0) {
        this.luminances[i] = (byte) 0xff;
      } else {
        int red = (pixel >> 16) & 0xff;
        int green = (pixel >> 8) & 0xff;
        int blue = pixel & 0xff;
        // Standard integer BT.601 luminance approximation.
        int luma = (306 * red + 601 * green + 117 * blue + 512) >> 10;
        this.luminances[i] = (byte) luma;
      }
    }
  }

  private BufferedImageLuminanceSource(
      final byte[] luminances,
      final int dataWidth,
      final int dataHeight,
      final int left,
      final int top,
      final int width,
      final int height) {
    super(width, height);
    this.luminances = luminances;
    this.dataWidth = dataWidth;
    this.dataHeight = dataHeight;
    this.left = left;
    this.top = top;
  }

  @Override
  public byte[] getRow(final int y, final byte[] row) {
    if (y < 0 || y >= getHeight()) {
      throw new IllegalArgumentException("Requested row is outside the image: " + y);
    }
    int width = getWidth();
    byte[] target = row == null || row.length < width ? new byte[width] : row;
    int offset = (y + top) * dataWidth + left;
    System.arraycopy(luminances, offset, target, 0, width);
    return target;
  }

  @Override
  public byte[] getMatrix() {
    int width = getWidth();
    int height = getHeight();
    if (width == dataWidth && height == dataHeight) {
      return luminances.clone();
    }
    byte[] matrix = new byte[width * height];
    int inputOffset = top * dataWidth + left;
    if (width == dataWidth) {
      System.arraycopy(luminances, inputOffset, matrix, 0, width * height);
      return matrix;
    }
    for (int y = 0; y < height; y++) {
      System.arraycopy(luminances, inputOffset, matrix, y * width, width);
      inputOffset += dataWidth;
    }
    return matrix;
  }

  @Override
  public boolean isCropSupported() {
    return true;
  }

  @Override
  public LuminanceSource crop(
      final int cropLeft, final int cropTop, final int cropWidth, final int cropHeight) {
    return new BufferedImageLuminanceSource(
        luminances,
        dataWidth,
        dataHeight,
        this.left + cropLeft,
        this.top + cropTop,
        cropWidth,
        cropHeight);
  }
}
