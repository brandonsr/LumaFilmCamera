package com.luma.camera;

import static org.junit.Assert.*;

import java.nio.ByteBuffer;
import org.junit.Test;

public class MeteringTest {
  private void sample(
      MeteringState state, long t, int iso, long time, int comp, boolean settled, boolean focus) {
    state.observe(iso, time, 100, t * 1000000, t + 40, true, comp, settled, focus);
  }

  @Test
  public void stableRecentPreviewNeedsNoShutterMeteringRestart() {
    MeteringState s = new MeteringState();
    sample(s, 1000, 100, 10000000, 0, true, false);
    sample(s, 1033, 100, 10000000, 0, true, false);
    assertTrue(s.ready(1080, 0));
    assertFalse(s.ready(1400, 0));
    assertFalse(s.ready(1080, 1));
  }

  @Test
  public void movingExposureAndFocusCannotUseFastPath() {
    MeteringState s = new MeteringState();
    sample(s, 1000, 100, 10000000, 0, true, false);
    sample(s, 1033, 800, 10000000, 0, false, false);
    assertFalse(s.ready(1080, 0));
    sample(s, 1066, 800, 10000000, 0, true, true);
    assertFalse(s.ready(1110, 0));
    sample(s, 1099, 800, 10000000, 0, true, false);
    assertTrue(s.ready(1140, 0));
  }

  @Test
  public void oldSensorFramesAndChangedCompensationDoNotCountAsCurrent() {
    MeteringState s = new MeteringState();
    sample(s, 1000, 100, 10000000, 0, true, false);
    s.observe(100, 10000000, 100, 1033000000, 3000, true, 0, true, false);
    assertFalse(s.ready(3020, 0));
    sample(s, 3100, 100, 10000000, 1, true, false);
    assertFalse(s.ready(3140, 1));
    sample(s, 3133, 100, 10000000, 1, true, false);
    assertTrue(s.ready(3173, 1));
    s.reset();
    assertFalse(s.ready(3173, 1));
  }

  @Test
  public void highlightGuardIgnoresPinpointsAndPreservesUserEv() {
    SceneMeter guard = new SceneMeter();
    assertFalse(guard.update(new SceneMeter.Stats(.005f, .92f, .4f), 1000, 0));
    assertTrue(guard.update(new SceneMeter.Stats(.1f, 1, .6f), 1500, 0));
    assertEquals(-1 / 3f, guard.ev(), .001);
    assertFalse(guard.update(new SceneMeter.Stats(.1f, 1, .6f), 1600, 0));
    guard.update(new SceneMeter.Stats(.5f, 1, .9f), 2000, 0);
    assertEquals(-1, guard.ev(), 0);
    assertFalse(guard.update(new SceneMeter.Stats(.8f, 1, 1), 2500, 0));
    assertTrue(guard.update(new SceneMeter.Stats(.8f, 1, 1), 3000, 1));
    assertEquals(0, guard.ev(), 0);
  }

  @Test
  public void impossibleRecipeIsoLowersGainInsteadOfOverexposingAtFastestShutter() {
    ExposurePlan.Limits limits =
        new ExposurePlan.Limits(50, 6400, 100000, 1000000000, 33333333, 1000000000, 100, 100);
    ExposurePlan.Plan plan =
        ExposurePlan.calculate(IsoSetting.parse("6400"), 100, 200000, 100, limits);
    assertTrue(plan.isoLimited());
    assertEquals(200, plan.iso());
    assertEquals(100000, plan.time());
    assertEquals(100L * 200000, (long) plan.iso() * plan.time());
  }

  @Test
  public void guardRecoversOnDarkerSceneAndRgbHistogramIsUngraded() {
    SceneMeter g = new SceneMeter();
    g.update(new SceneMeter.Stats(.8f, 1, 1), 1000, 0);
    assertTrue(g.update(new SceneMeter.Stats(0, .6f, .2f), 2000, 0));
    assertTrue(g.update(new SceneMeter.Stats(0, .6f, .2f), 3000, 0));
    assertEquals(0, g.ev(), 0);
    ByteBuffer pixels = ByteBuffer.allocate(400);
    for (int i = 0; i < 100; i++) pixels.putInt(0xffffffff);
    SceneMeter.Stats stats = SceneMeter.analyze(pixels, 100);
    assertEquals(1, stats.clipped(), 0);
    assertEquals(1, stats.p98(), 0);
  }
}
