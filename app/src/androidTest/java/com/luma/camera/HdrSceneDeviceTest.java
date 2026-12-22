package com.luma.camera;

import static org.junit.Assert.*;

import android.graphics.BitmapFactory;
import android.os.Bundle;
import androidx.exifinterface.media.ExifInterface;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.util.List;
import org.junit.Assume;
import org.junit.Test;

/** Optional reproducible real-scene evaluation; inputs are staged explicitly, never user photos. */
public class HdrSceneDeviceTest {
  @Test
  public void reprocessSavedExposurePairAtFullResolution() throws Exception {
    var instrumentation = InstrumentationRegistry.getInstrumentation();
    File cache = instrumentation.getTargetContext().getCacheDir();
    File base = new File(cache, "hdr-scene-reference.jpg");
    File shortFrame = new File(cache, "hdr-scene-short.jpg");
    Assume.assumeTrue(
        "Stage a matched reference/short pair to evaluate a real scene",
        base.isFile() && shortFrame.isFile());
    ExifInterface a = new ExifInterface(base), b = new ExifInterface(shortFrame);
    HdrCapture.Frame reference =
        new HdrCapture.Frame(
            base,
            1,
            a.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0),
            Math.round(1e9 * a.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0)),
            100);
    HdrCapture.Frame shorter =
        new HdrCapture.Frame(
            shortFrame,
            2,
            b.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0),
            Math.round(1e9 * b.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0)),
            100);
    assertEquals(.25, shorter.energy() / reference.energy(), .02);
    File result = new File(cache, "hdr-scene-result.jpg");
    try (OutputStream stream = new FileOutputStream(result)) {
      HdrDeveloping.render(
          new HdrCapture(List.of(reference, shorter), ""),
          Recipe.defaults().get(0),
          stream,
          "Real HDR scene evaluation",
          message -> {},
          PhotoFormat.JPG);
    }
    BitmapFactory.Options original = new BitmapFactory.Options(),
        output = new BitmapFactory.Options();
    original.inJustDecodeBounds = output.inJustDecodeBounds = true;
    BitmapFactory.decodeFile(base.getAbsolutePath(), original);
    BitmapFactory.decodeFile(result.getAbsolutePath(), output);
    assertEquals(
        (long) original.outWidth * original.outHeight, (long) output.outWidth * output.outHeight);
    Bundle status = new Bundle();
    status.putString(
        "stream",
        "\nSaved real HDR scene "
            + output.outWidth
            + "x"
            + output.outHeight
            + " bytes="
            + result.length()
            + "\n");
    instrumentation.sendStatus(0, status);
  }
}
