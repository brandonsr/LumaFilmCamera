package com.luma.camera;

/** Original frame designs: the image rectangle always keeps its original pixel dimensions. */
public enum FrameStyle {
  INSTANT_WHITE("Instantánea blanca", 0xfff6f3e9, .055f, .23f),
  INSTANT_CREAM("Instantánea crema", 0xffeadcbf, .06f, .22f),
  INSTANT_BLACK("Instantánea negra", 0xff20221f, .065f, .24f),
  INSTANT_SAGE("Instantánea salvia", 0xffaebba3, .06f, .21f),
  INSTANT_ROSE("Instantánea rosa", 0xffd7b7ad, .06f, .21f),
  AGED_PAPER("Papel envejecido", 0xffd7c6a1, .085f, .085f),
  DARKROOM("Borde de laboratorio", 0xffefeadb, .035f, .035f),
  FILM_35("Película 35 mm", 0xff181915, .10f, .085f);

  public final String title;
  public final int paper;
  private final float edge, bottom;

  FrameStyle(String title, int paper, float edge, float bottom) {
    this.title = title;
    this.paper = paper;
    this.edge = edge;
    this.bottom = bottom;
  }

  public boolean instant() {
    return name().startsWith("INSTANT_");
  }

  public Layout layout(int photoWidth, int photoHeight, float amount) {
    if (photoWidth <= 0 || photoHeight <= 0)
      throw new IllegalArgumentException("Invalid photograph size");
    float scale = Math.max(.5f, Math.min(1.5f, amount));
    int shortSide = Math.min(photoWidth, photoHeight);
    int border = Math.max(2, Math.round(shortSide * edge * scale));
    int foot = Math.max(border, Math.round(shortSide * bottom * scale));
    return new Layout(
        photoWidth + border * 2,
        photoHeight + border + foot,
        border,
        border,
        photoWidth,
        photoHeight,
        foot);
  }

  public record Layout(
      int width, int height, int left, int top, int photoWidth, int photoHeight, int bottom) {}
}
