package com.luma.camera;

import java.io.*;

/** Streaming RGB output, with no full-image allocation or resizing. */
interface RgbWriter extends Closeable {
  void writeRow(int[] pixels) throws IOException;

  static RgbWriter create(
      OutputStream output, int width, int height, String metadata, PhotoFormat format)
      throws IOException {
    return format == PhotoFormat.JPG
        ? new JpegWriter(output, width, height)
        : new PngWriter(output, width, height, metadata);
  }
}
