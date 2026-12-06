package com.luma.camera;

import static org.junit.Assert.*;

import java.io.*;
import org.junit.Test;

public class FrameStyleTest {
  @Test
  public void everyFrameKeepsOriginalImageSizeAcrossAspectRatios() {
    int[][] sizes = {{4000, 3000}, {3000, 4000}, {20000, 10000}, {640, 640}, {1, 1}};
    for (FrameStyle style : FrameStyle.values())
      for (int[] size : sizes)
        for (float amount : new float[] {.5f, 1, 1.5f}) {
          FrameStyle.Layout l = style.layout(size[0], size[1], amount);
          assertEquals(size[0], l.photoWidth());
          assertEquals(size[1], l.photoHeight());
          assertEquals(size[0] + 2 * l.left(), l.width());
          assertEquals(size[1] + l.top() + l.bottom(), l.height());
          assertTrue(l.left() > 0);
          assertTrue(l.top() > 0);
          assertTrue(l.bottom() >= l.top());
          if (style.instant() && size[0] > 1) assertTrue(l.bottom() > l.top());
        }
  }

  @Test
  public void borderStrengthChangesOnlyCanvasAndClampsToSupportedRange() {
    for (FrameStyle style : FrameStyle.values()) {
      FrameStyle.Layout small = style.layout(4000, 3000, .5f),
          large = style.layout(4000, 3000, 1.5f);
      assertTrue(large.width() > small.width());
      assertTrue(large.height() > small.height());
      assertEquals(small, style.layout(4000, 3000, -10));
      assertEquals(large, style.layout(4000, 3000, 100));
    }
  }

  @Test
  public void pngRecipeDescriptionRoundTripsWithoutReadingImagePixels() throws Exception {
    String description =
        "Luma Camera · Día de verano\n{\"id\":\"soft\",\"name\":\"Día de verano\"}";
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (PngWriter writer = new PngWriter(bytes, 4, 4, description)) {
      for (int y = 0; y < 4; y++) writer.writeRow(new int[] {1, 2, 3, 4});
    }
    ByteArrayInputStream in = new ByteArrayInputStream(bytes.toByteArray());
    assertEquals(description, PngMetadata.description(in));
    assertTrue("Image data remains unread", in.available() > 12);
  }

  @Test
  public void invalidOrOversizedPngMetadataIsRejected() throws Exception {
    assertThrows(
        IOException.class, () -> PngMetadata.description(new ByteArrayInputStream(new byte[3])));
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    DataOutputStream out = new DataOutputStream(bytes);
    out.writeLong(0x89504e470d0a1a0aL);
    out.writeInt(2 * 1024 * 1024);
    out.writeInt(0x69545874);
    assertThrows(
        IOException.class,
        () -> PngMetadata.description(new ByteArrayInputStream(bytes.toByteArray())));
  }
}
