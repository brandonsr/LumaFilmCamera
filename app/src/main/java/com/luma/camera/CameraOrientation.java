package com.luma.camera;

/** Display rotations are counterclockwise degrees, as reported by Android's Display. */
public final class CameraOrientation {
  private CameraOrientation() {}

  public static int jpegRotation(int sensor, int display, boolean front) {
    return (sensor + (front ? display : -display) + 360) % 360;
  }

  /**
   * Camera2 already includes sensor orientation and front mirroring in SurfaceTexture's producer
   * matrix. Only compensate display rotation here; applying sensor rotation again would turn the
   * image sideways or reverse its motion.
   */
  public static float[] textureCoordinates(int display) {
    return switch ((display % 360 + 360) % 360) {
      case 0 -> new float[] {0, 0, 1, 0, 0, 1, 1, 1};
      case 90 -> new float[] {0, 1, 0, 0, 1, 1, 1, 0};
      case 180 -> new float[] {1, 1, 0, 1, 1, 0, 0, 0};
      case 270 -> new float[] {1, 0, 1, 1, 0, 0, 0, 1};
      default -> throw new IllegalArgumentException("Display rotation must be a multiple of 90");
    };
  }
}
