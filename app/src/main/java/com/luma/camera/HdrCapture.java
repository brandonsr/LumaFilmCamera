package com.luma.camera;

import java.io.File;
import java.util.List;

/** Files and measured sensor exposure, in reference/short/bright order. Owned by the exporter. */
public record HdrCapture(List<Frame> frames, String warning) {
  public record Frame(File file, long timestamp, int iso, long time, int boost) {
    public double energy() {
      return (double) iso * time * boost / 100;
    }
  }

  public HdrCapture {
    frames = List.copyOf(frames);
  }

  public File reference() {
    return frames.get(0).file();
  }

  public void delete() {
    for (Frame frame : frames) frame.file().delete();
  }
}
