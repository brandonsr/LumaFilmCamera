package com.luma.camera;

/** The saved image format; neither option changes pixel dimensions. */
public enum PhotoFormat {
  PNG("PNG", ".png", "image/png"),
  JPG("JPG", ".jpg", "image/jpeg");
  public final String label, extension, mime;

  PhotoFormat(String label, String extension, String mime) {
    this.label = label;
    this.extension = extension;
    this.mime = mime;
  }
}
