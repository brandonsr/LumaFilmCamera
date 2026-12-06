package com.luma.camera;

import java.io.*;
import java.nio.charset.StandardCharsets;

/** Reads only PNG headers before IDAT. It never loads the encoded photograph into memory. */
public final class PngMetadata {
  private PngMetadata() {}

  public static String description(InputStream stream) throws IOException {
    DataInputStream in = new DataInputStream(stream);
    if (in.readLong() != 0x89504e470d0a1a0aL) return "";
    for (int chunks = 0; chunks < 128; chunks++) {
      int length = in.readInt();
      int type = in.readInt();
      if (length < 0) throw new IOException("Invalid PNG chunk");
      if (type == 0x49444154 || type == 0x49454e44) return "";
      if (length > 1024 * 1024) throw new IOException("PNG metadata is too large");
      if (type == 0x69545874) {
        byte[] data = new byte[length];
        in.readFully(data);
        in.readInt();
        int keyEnd = zero(data, 0);
        if (keyEnd < 0) continue;
        String key = new String(data, 0, keyEnd, StandardCharsets.US_ASCII);
        int flag = keyEnd + 1;
        if (!key.equals("Description") || flag + 2 >= length || data[flag] != 0) continue;
        int languageEnd = zero(data, flag + 2);
        if (languageEnd < 0) continue;
        int translatedEnd = zero(data, languageEnd + 1);
        if (translatedEnd < 0) continue;
        return new String(
            data, translatedEnd + 1, length - translatedEnd - 1, StandardCharsets.UTF_8);
      }
      byte[] skip = new byte[4096];
      int remaining = length + 4;
      while (remaining > 0) {
        int n = in.read(skip, 0, Math.min(skip.length, remaining));
        if (n < 0) throw new EOFException();
        remaining -= n;
      }
    }
    return "";
  }

  private static int zero(byte[] bytes, int start) {
    for (int i = start; i < bytes.length; i++) if (bytes[i] == 0) return i;
    return -1;
  }
}
