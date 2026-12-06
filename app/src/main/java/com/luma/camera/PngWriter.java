package com.luma.camera;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;

/** Lossless RGB PNG encoder with bounded batches to amortize zlib and storage calls. */
public final class PngWriter implements Closeable {
  private final DataOutputStream output;
  private final Deflater deflater = new Deflater(3);
  private final byte[] compressed = new byte[65536], row;
  private final byte[] pending;
  private int pendingBytes;
  private final int height, width;
  private int rows;
  private boolean closed;

  public PngWriter(OutputStream stream, int width, int height, String description)
      throws IOException {
    if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid image size");
    this.width = width;
    this.height = height;
    output = new DataOutputStream(new BufferedOutputStream(stream, 262144));
    row = new byte[1 + width * 3];
    pending = new byte[Math.max(262144, row.length)];
    output.writeLong(0x89504e470d0a1a0aL);
    ByteArrayOutputStream b = new ByteArrayOutputStream();
    DataOutputStream hdr = new DataOutputStream(b);
    hdr.writeInt(width);
    hdr.writeInt(height);
    hdr.write(new byte[] {8, 2, 0, 0, 0});
    chunk("IHDR", b.toByteArray(), b.size());
    chunk("sRGB", new byte[] {0}, 1);
    // UTF-8 iTXt, uncompressed, language and translated keyword empty.
    b.reset();
    b.write("Description".getBytes(StandardCharsets.US_ASCII));
    b.write(new byte[] {0, 0, 0, 0, 0});
    b.write(description.getBytes(StandardCharsets.UTF_8));
    chunk("iTXt", b.toByteArray(), b.size());
  }

  public void writeRow(int[] pixels) throws IOException {
    if (closed || rows >= height || pixels.length < width) throw new IOException("Invalid PNG row");
    row[0] = 1; // PNG Sub predictor improves photographic compression without extra memory.
    int lastR = 0, lastG = 0, lastB = 0;
    for (int x = 0; x < width; x++) {
      int p = pixels[x], r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255, i = 1 + x * 3;
      row[i] = (byte) (r - lastR);
      row[i + 1] = (byte) (g - lastG);
      row[i + 2] = (byte) (b - lastB);
      lastR = r;
      lastG = g;
      lastB = b;
    }
    if (pendingBytes + row.length > pending.length) flushInput();
    System.arraycopy(row, 0, pending, pendingBytes, row.length);
    pendingBytes += row.length;
    rows++;
  }

  private void flushInput() throws IOException {
    if (pendingBytes == 0) return;
    deflater.setInput(pending, 0, pendingBytes);
    while (!deflater.needsInput()) drain();
    pendingBytes = 0;
  }

  private void drain() throws IOException {
    int n = deflater.deflate(compressed);
    if (n > 0) chunk("IDAT", compressed, n);
  }

  private void chunk(String type, byte[] data, int length) throws IOException {
    byte[] name = type.getBytes(StandardCharsets.US_ASCII);
    CRC32 crc = new CRC32();
    crc.update(name);
    crc.update(data, 0, length);
    output.writeInt(length);
    output.write(name);
    output.write(data, 0, length);
    output.writeInt((int) crc.getValue());
  }

  @Override
  public void close() throws IOException {
    if (closed) return;
    closed = true;
    try {
      if (rows != height) throw new IOException("Incomplete image: " + rows + "/" + height);
      flushInput();
      deflater.finish();
      while (!deflater.finished()) drain();
      chunk("IEND", new byte[0], 0);
      output.flush();
    } finally {
      deflater.end();
      output.close();
    }
  }
}
