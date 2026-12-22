package com.luma.camera;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.opengl.*;
import android.os.SystemClock;
import android.util.Size;
import java.nio.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** External camera texture + interpolated 3D color look, with no CPU preview copies. */
public final class FilmPreview extends GLSurfaceView implements GLSurfaceView.Renderer {
  public interface SurfaceReady {
    void ready(SurfaceTexture texture);
  }

  interface Meter {
    void sample(SceneMeter.Stats stats, long timestamp);
  }

  private volatile Meter meter;
  private int meterProgram, meterFramebuffer, meterTexture;
  private long meteredAt;
  private final ByteBuffer meterPixels = ByteBuffer.allocateDirect(64 * 48 * 4);

  void metering(Meter listener) {
    meter = listener;
  }

  private final SurfaceReady callback;
  private SurfaceTexture surfaceTexture;
  private final FloatBuffer vertices = buffer(new float[] {-1, -1, 1, -1, -1, 1, 1, 1});
  private final FloatBuffer uv = buffer(new float[] {0, 0, 1, 0, 0, 1, 1, 1});
  private final float[] cameraMatrix = new float[16];
  private volatile boolean frameAvailable;
  private volatile FilmColor color = new FilmColor(Recipe.defaults().get(0));
  private volatile boolean curvesDirty = true;
  private int program,
      cameraTexture,
      curveTexture,
      noiseTexture,
      width = 1,
      height = 1,
      previewWidth = 4,
      previewHeight = 3,
      rotation = 90;

  public FilmPreview(Context context, SurfaceReady callback) {
    super(context);
    this.callback = callback;
    setEGLContextClientVersion(2);
    setPreserveEGLContextOnPause(true);
    setRenderer(this);
    setRenderMode(RENDERMODE_WHEN_DIRTY);
  }

  private static FloatBuffer buffer(float[] data) {
    FloatBuffer b =
        ByteBuffer.allocateDirect(data.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    b.put(data).position(0);
    return b;
  }

  public void recipe(Recipe recipe) {
    FilmColor next = new FilmColor(recipe);
    queueEvent(
        () -> {
          color = next;
          curvesDirty = true;
        });
    requestRender();
  }

  public void geometry(Size size, int sensor, boolean front, int display) {
    queueEvent(
        () -> {
          previewWidth = size.getWidth();
          previewHeight = size.getHeight();
          rotation = CameraOrientation.jpegRotation(sensor, display, front);
          uv.position(0);
          uv.put(CameraOrientation.textureCoordinates(display)).position(0);
        });
    requestRender();
  }

  @Override
  public void onSurfaceCreated(GL10 gl, EGLConfig config) {
    program = GLES20.glCreateProgram();
    GLES20.glAttachShader(program, shader(GLES20.GL_VERTEX_SHADER, VERTEX));
    GLES20.glAttachShader(program, shader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT));
    GLES20.glLinkProgram(program);
    int[] linked = new int[1];
    GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0);
    if (linked[0] == 0) throw new IllegalStateException(GLES20.glGetProgramInfoLog(program));
    int[] ids = new int[3];
    GLES20.glGenTextures(3, ids, 0);
    cameraTexture = ids[0];
    curveTexture = ids[1];
    noiseTexture = ids[2];
    GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexture);
    params(GLES11Ext.GL_TEXTURE_EXTERNAL_OES);
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, curveTexture);
    params(GLES20.GL_TEXTURE_2D);
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, noiseTexture);
    params(GLES20.GL_TEXTURE_2D);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
    GLES20.glTexImage2D(
        GLES20.GL_TEXTURE_2D,
        0,
        GLES20.GL_LUMINANCE,
        FilmColor.NOISE_SIZE,
        FilmColor.NOISE_SIZE,
        0,
        GLES20.GL_LUMINANCE,
        GLES20.GL_UNSIGNED_BYTE,
        FilmColor.noiseTexture());
    meterProgram = GLES20.glCreateProgram();
    GLES20.glAttachShader(meterProgram, shader(GLES20.GL_VERTEX_SHADER, VERTEX));
    GLES20.glAttachShader(
        meterProgram,
        shader(
            GLES20.GL_FRAGMENT_SHADER,
            "#extension GL_OES_EGL_image_external : require\n"
                + "precision mediump float; uniform samplerExternalOES uCamera; varying vec2 vUv;"
                + " void main(){gl_FragColor=vec4(texture2D(uCamera,vUv).rgb,1.);}"));
    GLES20.glLinkProgram(meterProgram);
    int[] fbo = new int[1], tex = new int[1];
    GLES20.glGenFramebuffers(1, fbo, 0);
    GLES20.glGenTextures(1, tex, 0);
    meterFramebuffer = fbo[0];
    meterTexture = tex[0];
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, meterTexture);
    params(GLES20.GL_TEXTURE_2D);
    GLES20.glTexImage2D(
        GLES20.GL_TEXTURE_2D,
        0,
        GLES20.GL_RGBA,
        64,
        48,
        0,
        GLES20.GL_RGBA,
        GLES20.GL_UNSIGNED_BYTE,
        null);
    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, meterFramebuffer);
    GLES20.glFramebufferTexture2D(
        GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, meterTexture, 0);
    if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE)
      meterFramebuffer =
          0; // Native AE remains available if the optional analysis target is unsupported.
    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
    curvesDirty = true;
    if (surfaceTexture != null) surfaceTexture.release();
    surfaceTexture = new SurfaceTexture(cameraTexture);
    surfaceTexture.setOnFrameAvailableListener(
        t -> {
          frameAvailable = true;
          requestRender();
        });
    post(() -> callback.ready(surfaceTexture));
  }

  private void params(int target) {
    GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
    GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
    GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
    GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
  }

  @Override
  public void onSurfaceChanged(GL10 gl, int w, int h) {
    width = w;
    height = h;
  }

  @Override
  public void onDrawFrame(GL10 gl) {
    GLES20.glViewport(0, 0, width, height);
    GLES20.glClearColor(.04f, .055f, .04f, 1);
    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
    if (surfaceTexture == null) return;
    if (frameAvailable) {
      surfaceTexture.updateTexImage();
      surfaceTexture.getTransformMatrix(cameraMatrix);
      frameAvailable = false;
      readMeter();
    }
    float ratio =
        (rotation % 180 == 0)
            ? (float) previewWidth / previewHeight
            : (float) previewHeight / previewWidth;
    int vw = width, vh = Math.round(width / ratio);
    if (vh > height) {
      vh = height;
      vw = Math.round(height * ratio);
    }
    GLES20.glViewport((width - vw) / 2, (height - vh) / 2, vw, vh);
    GLES20.glUseProgram(program);
    int pos = GLES20.glGetAttribLocation(program, "aPosition"),
        tex = GLES20.glGetAttribLocation(program, "aUv");
    vertices.position(0);
    uv.position(0);
    GLES20.glEnableVertexAttribArray(pos);
    GLES20.glEnableVertexAttribArray(tex);
    GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 0, vertices);
    GLES20.glVertexAttribPointer(tex, 2, GLES20.GL_FLOAT, false, 0, uv);
    GLES20.glUniformMatrix4fv(
        GLES20.glGetUniformLocation(program, "uMatrix"), 1, false, cameraMatrix, 0);
    GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
    GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexture);
    GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uCamera"), 0);
    GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, curveTexture);
    FilmColor current = color;
    if (curvesDirty) {
      GLES20.glTexImage2D(
          GLES20.GL_TEXTURE_2D,
          0,
          GLES20.GL_RGBA,
          FilmColor.TEXTURE_WIDTH,
          FilmColor.TEXTURE_HEIGHT,
          0,
          GLES20.GL_RGBA,
          GLES20.GL_UNSIGNED_BYTE,
          current.texture());
      curvesDirty = false;
    }
    GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uLook"), 1);
    GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, noiseTexture);
    GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uNoise"), 2);
    GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uNatural"), current.natural ? 1 : 0);
    GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uGrain"), current.grain);
    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
  }

  private void readMeter() {
    Meter listener = meter;
    long now = SystemClock.elapsedRealtime();
    if (listener == null || meterFramebuffer == 0 || now - meteredAt < 200) return;
    meteredAt = now;
    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, meterFramebuffer);
    GLES20.glViewport(0, 0, 64, 48);
    GLES20.glUseProgram(meterProgram);
    int pos = GLES20.glGetAttribLocation(meterProgram, "aPosition"),
        tex = GLES20.glGetAttribLocation(meterProgram, "aUv");
    vertices.position(0);
    uv.position(0);
    GLES20.glEnableVertexAttribArray(pos);
    GLES20.glEnableVertexAttribArray(tex);
    GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 0, vertices);
    GLES20.glVertexAttribPointer(tex, 2, GLES20.GL_FLOAT, false, 0, uv);
    GLES20.glUniformMatrix4fv(
        GLES20.glGetUniformLocation(meterProgram, "uMatrix"), 1, false, cameraMatrix, 0);
    GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
    GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexture);
    GLES20.glUniform1i(GLES20.glGetUniformLocation(meterProgram, "uCamera"), 0);
    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    meterPixels.position(0);
    GLES20.glReadPixels(0, 0, 64, 48, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, meterPixels);
    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
    listener.sample(SceneMeter.analyze(meterPixels, 64 * 48), surfaceTexture.getTimestamp());
  }

  private int shader(int type, String source) {
    int id = GLES20.glCreateShader(type);
    GLES20.glShaderSource(id, source);
    GLES20.glCompileShader(id);
    int[] ok = new int[1];
    GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, ok, 0);
    if (ok[0] == 0) throw new IllegalStateException(GLES20.glGetShaderInfoLog(id));
    return id;
  }

  private static final String VERTEX =
      "attribute vec2 aPosition; attribute vec2 aUv; uniform mat4 uMatrix; varying vec2 vUv; void"
          + " main(){gl_Position=vec4(aPosition,0.,1.); vUv=(uMatrix*vec4(aUv,0.,1.)).xy;}";
  private static final String FRAGMENT =
      "#extension GL_OES_EGL_image_external : require\n"
          + "#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
          + "precision highp float;\n"
          + "#else\n"
          + "precision mediump float;\n"
          + "#endif\n"
          + "uniform samplerExternalOES uCamera; varying vec2 vUv;\n"
          + FilmColor.LOOK_GLSL
          + "void main(){gl_FragColor=vec4(film(texture2D(uCamera,vUv).rgb,gl_FragCoord.xy),1.);}";
}
