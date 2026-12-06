package com.luma.camera;

/** EXIF 1..8 mapping, including reflections; output pixels always upright. */
public final class Orientation {
  private Orientation() {}

  public static boolean swapsAxes(int orientation) {
    return orientation >= 5 && orientation <= 8;
  }

  // JPEG chroma upsampling needs neighboring MCUs. Decode aligned regions with a halo,
  // then select the exact requested pixels, avoiding colored seams on reversed strips.
  public static int regionStart(int coordinate) {
    return Math.max(0, coordinate / 32 * 32 - 32);
  }

  public static int regionEnd(int inclusiveCoordinate, int limit) {
    return Math.min(limit, ((inclusiveCoordinate + 32) / 32) * 32 + 32);
  }

  public static int sourceX(int x, int y, int w, int h, int o) {
    return switch (o) {
      case 2, 3 -> w - 1 - x;
      case 5, 6 -> y;
      case 7, 8 -> w - 1 - y;
      default -> x;
    };
  }

  public static int sourceY(int x, int y, int w, int h, int o) {
    return switch (o) {
      case 3, 4 -> h - 1 - y;
      case 5, 8 -> x;
      case 6, 7 -> h - 1 - x;
      default -> y;
    };
  }
}
