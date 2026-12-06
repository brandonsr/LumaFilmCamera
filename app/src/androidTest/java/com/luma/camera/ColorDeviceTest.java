package com.luma.camera;

import static org.junit.Assert.*;

import android.opengl.*;
import java.nio.*;
import java.util.Random;
import org.junit.Test;

/** Exercises the actual preview lookup GLSL, including atlas seams and grain, without a camera. */
public class ColorDeviceTest {
  private static final int SIDE = 64;

  @Test
  public void gpuLookMatchesExportForAllProfilesAndGrain() {
    EGLDisplay display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
    assertTrue(EGL14.eglInitialize(display, new int[2], 0, new int[2], 1));
    EGLConfig[] configs = new EGLConfig[1];
    assertTrue(
        EGL14.eglChooseConfig(
            display,
            new int[] {
              EGL14.EGL_SURFACE_TYPE,
              EGL14.EGL_PBUFFER_BIT,
              EGL14.EGL_RENDERABLE_TYPE,
              EGL14.EGL_OPENGL_ES2_BIT,
              EGL14.EGL_RED_SIZE,
              8,
              EGL14.EGL_GREEN_SIZE,
              8,
              EGL14.EGL_BLUE_SIZE,
              8,
              EGL14.EGL_ALPHA_SIZE,
              8,
              EGL14.EGL_NONE
            },
            0,
            configs,
            0,
            1,
            new int[1],
            0));
    EGLContext context =
        EGL14.eglCreateContext(
            display,
            configs[0],
            EGL14.EGL_NO_CONTEXT,
            new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE},
            0);
    EGLSurface surface =
        EGL14.eglCreatePbufferSurface(
            display,
            configs[0],
            new int[] {EGL14.EGL_WIDTH, SIDE, EGL14.EGL_HEIGHT, SIDE, EGL14.EGL_NONE},
            0);
    assertNotEquals(EGL14.EGL_NO_CONTEXT, context);
    assertNotEquals(EGL14.EGL_NO_SURFACE, surface);
    try {
      assertTrue(EGL14.eglMakeCurrent(display, surface, surface, context));
      GLES20.glDisable(GLES20.GL_DITHER);
      GLES20.glViewport(0, 0, SIDE, SIDE);
      int[] rgb = new int[SIDE * SIDE];
      Random random = new Random(5162);
      ByteBuffer input = ByteBuffer.allocateDirect(rgb.length * 4);
      for (int i = 0; i < rgb.length; i++) {
        rgb[i] = i < 256 ? i * 0x010101 : random.nextInt(0x1000000);
        input
            .put((byte) (rgb[i] >>> 16))
            .put((byte) (rgb[i] >>> 8))
            .put((byte) rgb[i])
            .put((byte) 255);
      }
      input.position(0);
      for (String precision : new String[] {"highp", "mediump"}) {
        int program = GLES20.glCreateProgram();
        int vertex =
            shader(
                GLES20.GL_VERTEX_SHADER,
                "attribute vec2 aPosition;void main(){gl_Position=vec4(aPosition,0.,1.);}");
        int fragment =
            shader(
                GLES20.GL_FRAGMENT_SHADER,
                "precision "
                    + precision
                    + " float; uniform sampler2D uInput;\n"
                    + FilmColor.LOOK_GLSL
                    + "void main(){gl_FragColor=vec4(film(texture2D(uInput,gl_FragCoord.xy/64.).rgb,gl_FragCoord.xy),1.);}");
        GLES20.glAttachShader(program, vertex);
        GLES20.glAttachShader(program, fragment);
        GLES20.glLinkProgram(program);
        int[] linked = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0);
        assertEquals(GLES20.glGetProgramInfoLog(program), 1, linked[0]);
        GLES20.glUseProgram(program);
        FloatBuffer vertices =
            ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
        vertices.put(new float[] {-1, -1, 1, -1, -1, 1, 1, 1}).position(0);
        int position = GLES20.glGetAttribLocation(program, "aPosition");
        GLES20.glEnableVertexAttribArray(position);
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, vertices);
        int[] textures = new int[3];
        GLES20.glGenTextures(3, textures, 0);
        try {
          texture(0, textures[0], SIDE, SIDE, GLES20.GL_RGBA, input, false);
          texture(
              2,
              textures[2],
              FilmColor.NOISE_SIZE,
              FilmColor.NOISE_SIZE,
              GLES20.GL_LUMINANCE,
              FilmColor.noiseTexture(),
              false);
          GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uInput"), 0);
          GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uLook"), 1);
          GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uNoise"), 2);
          for (String base :
              new String[] {
                "Natural",
                "Provia",
                "Velvia",
                "Astia",
                "Classic Chrome",
                "Classic Negative",
                "Nostalgic Neg.",
                "Reala Ace",
                "Eterna",
                "Eterna Bleach Bypass",
                "Pro Neg. Hi",
                "Pro Neg. Std",
                "Acros",
                "Monochrome",
                "Acros+R"
              }) {
            for (float grain : new float[] {0, .035f}) {
              Recipe recipe = new Recipe("test", "test", base, "");
              recipe.grain = grain;
              FilmColor film = new FilmColor(recipe);
              texture(
                  1,
                  textures[1],
                  FilmColor.TEXTURE_WIDTH,
                  FilmColor.TEXTURE_HEIGHT,
                  GLES20.GL_RGBA,
                  film.texture(),
                  true);
              GLES20.glUniform1f(
                  GLES20.glGetUniformLocation(program, "uNatural"), film.natural ? 1 : 0);
              GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uGrain"), film.grain);
              GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
              ByteBuffer output = ByteBuffer.allocateDirect(rgb.length * 4);
              GLES20.glReadPixels(
                  0, 0, SIDE, SIDE, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, output);
              assertEquals(GLES20.GL_NO_ERROR, GLES20.glGetError());
              int worst = 0;
              String worstPixel = "";
              long total = 0;
              for (int i = 0; i < rgb.length; i++) {
                int expected = film.pixel(rgb[i], i % SIDE, i / SIDE);
                for (int c = 0; c < 3; c++) {
                  int error =
                      Math.abs(((expected >>> (16 - c * 8)) & 255) - (output.get(i * 4 + c) & 255));
                  total += error;
                  if (error > worst) {
                    worst = error;
                    worstPixel =
                        " input="
                            + Integer.toHexString(rgb[i])
                            + " expected="
                            + Integer.toHexString(expected)
                            + " channel="
                            + c
                            + " actual="
                            + (output.get(i * 4 + c) & 255);
                  }
                }
              }
              String label = precision + " " + base + " grain=" + grain;
              assertTrue(
                  label + " worst=" + worst + worstPixel + " mean=" + total / (rgb.length * 3.0),
                  worst <= 3);
              assertTrue(
                  label + " mean=" + total / (rgb.length * 3.0), total / (rgb.length * 3.0) < .6);
            }
          }
        } finally {
          GLES20.glDeleteTextures(3, textures, 0);
          GLES20.glDeleteProgram(program);
          GLES20.glDeleteShader(vertex);
          GLES20.glDeleteShader(fragment);
        }
      }
    } finally {
      EGL14.eglMakeCurrent(
          display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
      EGL14.eglDestroySurface(display, surface);
      EGL14.eglDestroyContext(display, context);
      EGL14.eglTerminate(display);
    }
  }

  private int shader(int type, String source) {
    int shader = GLES20.glCreateShader(type);
    GLES20.glShaderSource(shader, source);
    GLES20.glCompileShader(shader);
    int[] compiled = new int[1];
    GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);
    assertEquals(GLES20.glGetShaderInfoLog(shader), 1, compiled[0]);
    return shader;
  }

  private void texture(
      int unit, int id, int width, int height, int format, ByteBuffer bytes, boolean linear) {
    GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id);
    GLES20.glTexParameteri(
        GLES20.GL_TEXTURE_2D,
        GLES20.GL_TEXTURE_MIN_FILTER,
        linear ? GLES20.GL_LINEAR : GLES20.GL_NEAREST);
    GLES20.glTexParameteri(
        GLES20.GL_TEXTURE_2D,
        GLES20.GL_TEXTURE_MAG_FILTER,
        linear ? GLES20.GL_LINEAR : GLES20.GL_NEAREST);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
    bytes.position(0);
    GLES20.glTexImage2D(
        GLES20.GL_TEXTURE_2D, 0, format, width, height, 0, format, GLES20.GL_UNSIGNED_BYTE, bytes);
  }
}
