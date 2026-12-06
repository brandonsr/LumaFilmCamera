package com.luma.camera;

import java.io.*;

/** libjpeg-turbo scanline encoder: quality 97, full chroma (4:4:4), bounded memory. */
final class JpegWriter implements RgbWriter {
  static {
    System.loadLibrary("luma_jpeg");
  }

  private final OutputStream output;
  private final int width, height;
  private final int[] batch;
  private long handle;
  private int pending, rows;

  JpegWriter(OutputStream output, int width, int height) throws IOException {
    if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid image size");
    this.output = output;
    this.width = width;
    this.height = height;
    batch = new int[Math.multiplyExact(width, 16)];
    handle = create(output, width, height, 97);
  }

  @Override
  public void writeRow(int[] pixels) throws IOException {
    if (handle == 0 || rows >= height || pixels.length < width)
      throw new IOException("Invalid JPEG row");
    System.arraycopy(pixels, 0, batch, pending * width, width);
    pending++;
    rows++;
    if (pending == 16) flush();
  }

  private void flush() throws IOException {
    if (pending == 0) return;
    write(handle, batch, pending);
    pending = 0;
  }

  @Override
  public void close() throws IOException {
    if (handle == 0) return;
    try {
      if (rows != height) throw new IOException("Incomplete image: " + rows + "/" + height);
      flush();
      finish(handle);
      output.flush();
    } finally {
      destroy(handle);
      handle = 0;
      output.close();
    }
  }

  private static native long create(OutputStream output, int width, int height, int quality)
      throws IOException;

  private static native void write(long handle, int[] pixels, int rows) throws IOException;

  private static native void finish(long handle) throws IOException;

  private static native void destroy(long handle);
}
