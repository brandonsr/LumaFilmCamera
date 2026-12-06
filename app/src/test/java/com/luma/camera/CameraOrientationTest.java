package com.luma.camera;

import static org.junit.Assert.*;

import org.junit.Test;

public class CameraOrientationTest {
  @Test
  public void jpegOrientationFollowsDisplayForBothCameras() {
    int[] back = {90, 0, 270, 180}, front = {270, 0, 90, 180};
    for (int i = 0; i < 4; i++) {
      assertEquals(back[i], CameraOrientation.jpegRotation(90, i * 90, false));
      assertEquals(front[i], CameraOrientation.jpegRotation(270, i * 90, true));
    }
  }

  @Test
  public void naturalDisplayPreservesCameraProducerTransform() {
    assertArrayEquals(
        new float[] {0, 0, 1, 0, 0, 1, 1, 1}, CameraOrientation.textureCoordinates(0), 0);
  }

  @Test
  public void displayRotationsPreserveHandednessAndNeverIntroduceAnotherMirror() {
    for (int rotation = 0; rotation < 360; rotation += 90) {
      float[] uv = CameraOrientation.textureCoordinates(rotation);
      float dx1 = uv[2] - uv[0], dy1 = uv[3] - uv[1], dx2 = uv[4] - uv[0], dy2 = uv[5] - uv[1];
      assertEquals(1f, dx1 * dy2 - dy1 * dx2, 0);
      for (float coordinate : uv) assertTrue(coordinate == 0 || coordinate == 1);
    }
  }

  @Test
  public void samsungProducerRotationIsNotAppliedTwice() {
    // Measured rear Camera2 matrix: (u,v) -> (1-v,1-u). In landscape the final map is (u,1-v).
    float[] uv = CameraOrientation.textureCoordinates(90), expected = {0, 1, 1, 1, 0, 0, 1, 0};
    for (int i = 0; i < 8; i += 2) {
      assertEquals(expected[i], 1 - uv[i + 1], 0);
      assertEquals(expected[i + 1], 1 - uv[i], 0);
    }
  }
}
