package com.luma.camera;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.*;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public final class MainActivity extends androidx.activity.ComponentActivity
    implements CameraEngine.Listener {
  private FrameLayout root, overlay, viewfinder, cameraLayout;
  private LinearLayout cameraHeader, cameraFooter, lensRow, exposureRow, modeRow;
  private FilmPreview preview;
  private GridView grid;
  private CameraEngine camera;
  private CameraEngine.Lens lens;
  private List<CameraEngine.Lens> lenses = Collections.emptyList();
  private android.graphics.SurfaceTexture texture;
  private RecipeStore store;
  private Recipe recipe, shotRecipe;
  private TextView recipeName,
      simulationLabel,
      resolutionLabel,
      statusLabel,
      evLabel,
      torchButton,
      modeButton,
      permissionHint;
  private TextView exposureInfo, portraitButton, hdrButton;
  private String exposureMessage = "", lastStatus = "";
  private Shutter shutter;
  private SeekBar exposureControl;
  private boolean resumed, capturing, exporting, torch, portrait, previewReady;
  private final Runnable hideStatus =
      () -> {
        if (!capturing && statusLabel != null) statusLabel.setVisibility(View.GONE);
      };
  private String screen = "camera";
  private Runnable backAction = this::finish;
  private Uri lastPhoto;
  private android.util.Size previewSize;
  private int sensorRotation;
  private boolean previewFront;
  private final DisplayManager.DisplayListener displayListener =
      new DisplayManager.DisplayListener() {
        @Override
        public void onDisplayAdded(int id) {}

        @Override
        public void onDisplayRemoved(int id) {}

        @Override
        public void onDisplayChanged(int id) {
          if (root.getDisplay() != null && root.getDisplay().getDisplayId() == id)
            updatePreviewOrientation();
        }
      };
  private final ExecutorService worker = Executors.newSingleThreadExecutor(),
      images = Executors.newFixedThreadPool(2);
  private final Handler main = new Handler(Looper.getMainLooper());

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    getOnBackPressedDispatcher()
        .addCallback(
            this,
            new androidx.activity.OnBackPressedCallback(true) {
              @Override
              public void handleOnBackPressed() {
                backAction.run();
              }
            });
    store = new RecipeStore(this);
    recipe =
        store.all().stream()
            .filter(r -> r.id.equals(store.selected()))
            .findFirst()
            .orElse(Recipe.defaults().get(1));
    camera = new CameraEngine(this, this);
    root = new FrameLayout(this);
    root.setBackgroundColor(Ui.BG);
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          v.setPadding(
              insets.getSystemWindowInsetLeft(),
              insets.getSystemWindowInsetTop(),
              insets.getSystemWindowInsetRight(),
              insets.getSystemWindowInsetBottom());
          return insets;
        });
    if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    buildCamera();
    overlay = new FrameLayout(this);
    overlay.setBackgroundColor(Ui.BG);
    overlay.setVisibility(View.GONE);
    root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
    setContentView(root);
    if (state != null) {
      String uri = state.getString("lastPhoto");
      if (uri != null) lastPhoto = Uri.parse(uri);
    }
    loadLenses();
    if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
      requestPermissions(new String[] {Manifest.permission.CAMERA}, 10);
  }

  private void buildCamera() {
    cameraLayout = new FrameLayout(this);
    cameraLayout.setPadding(dp(18), 0, dp(18), 0);
    root.addView(cameraLayout, new FrameLayout.LayoutParams(-1, -1));
    cameraHeader = Ui.column(this);
    cameraFooter = Ui.column(this);
    cameraLayout.addView(cameraHeader);
    LinearLayout top = Ui.row(this);
    LinearLayout brand = Ui.column(this);
    TextView name = Ui.text(this, "LUMA", 25, Ui.ACCENT);
    name.setLetterSpacing(.18f);
    name.setTypeface(null, Typeface.BOLD);
    brand.addView(name);
    TextView sub = Ui.text(this, "FILM CAMERA", 9, Ui.MUTED);
    sub.setLetterSpacing(.2f);
    brand.addView(sub);
    Ui.weight(top, brand);
    torchButton =
        Ui.button(
            this,
            "Luz · OFF",
            false,
            () -> {
              torch = !torch;
              camera.torch(torch);
              updateHdr();
              torchButton.setText(torch ? "Luz · ON" : "Luz · OFF");
            });
    top.addView(torchButton);
    TextView settings = Ui.button(this, "⚙", false, this::settings);
    settings.setContentDescription("Ajustes e información de cámara");
    top.addView(settings);
    cameraHeader.addView(top, Ui.match(66, this));
    LinearLayout recipeBar = Ui.row(this);
    recipeBar.setPadding(0, dp(8), 0, dp(10));
    LinearLayout recipeTitle = Ui.column(this);
    simulationLabel = Ui.text(this, "", 10, Ui.ACCENT);
    simulationLabel.setLetterSpacing(.13f);
    recipeTitle.addView(simulationLabel);
    recipeName = Ui.text(this, "", 19, Ui.TEXT);
    recipeName.setTypeface(null, Typeface.BOLD);
    recipeTitle.addView(recipeName);
    Ui.weight(recipeBar, recipeTitle);
    TextView change = Ui.button(this, "Recetas  ↗", false, this::library);
    recipeBar.addView(change);
    cameraHeader.addView(recipeBar, Ui.match(64, this));
    viewfinder = new FrameLayout(this);
    viewfinder.setBackground(Ui.background(0xff0b100d, 20, this));
    viewfinder.setClipToOutline(true);
    preview =
        new FilmPreview(
            this,
            t -> {
              texture = t;
              if (resumed && screen.equals("camera")) openCamera();
            });
    preview.metering(camera::meter);
    viewfinder.addView(preview, new FrameLayout.LayoutParams(-1, -1));
    grid = new GridView(this);
    grid.setContentDescription("Guía de composición por tercios");
    viewfinder.addView(grid, new FrameLayout.LayoutParams(-1, -1));
    LinearLayout badges = Ui.row(this);
    badges.setPadding(dp(12), dp(10), dp(12), 0);
    exposureInfo = Ui.text(this, "Auto", 10, Ui.TEXT);
    exposureInfo.setSingleLine(true);
    exposureInfo.setPadding(dp(10), dp(7), dp(10), dp(7));
    exposureInfo.setBackground(Ui.background(0xc0101410, 14, this));
    exposureInfo.setContentDescription("Ver exposición y datos de captura");
    exposureInfo.setTooltipText("Datos de captura");
    exposureInfo.setOnClickListener(
        v ->
            Ui.info(
                this,
                "Captura",
                exposureMessage
                    + "\n\n"
                    + (lens == null ? "" : lens.title() + " · " + lens.resolution())
                    + "\n"
                    + recipe.iso.label()));
    badges.addView(exposureInfo);
    Ui.weight(badges, new View(this));
    hdrButton =
        Ui.chip(
            this,
            store.hdr() ? "HDR" : "HDR · OFF",
            store.hdr(),
            () -> {
              if (capturing || portrait || torch) return;
              store.hdr(!store.hdr());
              camera.hdr(store.hdr());
              updateHdr();
            });
    hdrButton.setTag("hdr-toggle");
    badges.addView(hdrButton, new LinearLayout.LayoutParams(dp(78), dp(34)));

    resolutionLabel = Ui.text(this, "— MP", 10, Ui.TEXT);
    resolutionLabel.setPadding(dp(10), dp(7), dp(10), dp(7));
    resolutionLabel.setBackground(Ui.background(0xc0101410, 14, this));
    badges.addView(resolutionLabel);
    viewfinder.addView(badges, new FrameLayout.LayoutParams(-1, dp(44), Gravity.TOP));
    permissionHint = Ui.text(this, "", 15, Ui.TEXT);
    permissionHint.setGravity(Gravity.CENTER);
    permissionHint.setPadding(dp(32), 0, dp(32), 0);
    permissionHint.setOnClickListener(
        v -> {
          if (checkSelfPermission(Manifest.permission.CAMERA)
              != PackageManager.PERMISSION_GRANTED) {
            startActivity(
                new Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
          } else openCamera();
        });
    viewfinder.addView(permissionHint, new FrameLayout.LayoutParams(-1, -1));
    HorizontalScrollView lensesScroll = new HorizontalScrollView(this);
    lensesScroll.setHorizontalScrollBarEnabled(false);
    lensesScroll.setFillViewport(true);
    lensRow = Ui.row(this);
    lensRow.setGravity(Gravity.CENTER);
    lensRow.setPadding(dp(8), dp(6), dp(8), dp(8));
    lensesScroll.addView(lensRow);
    FrameLayout.LayoutParams lensParams = new FrameLayout.LayoutParams(-1, dp(56), Gravity.BOTTOM);
    viewfinder.addView(lensesScroll, lensParams);
    cameraLayout.addView(viewfinder);
    cameraLayout.addView(cameraFooter);
    LinearLayout exposure = Ui.row(this);
    exposureRow = exposure;
    evLabel = Ui.text(this, "EV  0", 12, Ui.MUTED);
    exposure.addView(evLabel, new LinearLayout.LayoutParams(dp(48), -2));
    SeekBar ev = new SeekBar(this);
    exposureControl = ev;
    ev.setMax(4);
    ev.setProgress(2);
    ev.setContentDescription("Compensación de exposición de menos dos a más dos EV");
    ev.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {}

          public void onProgressChanged(SeekBar s, int p, boolean user) {
            evLabel.setText("EV  " + signed(p - 2));
            camera.exposure(p - 2);
          }
        });
    Ui.weight(exposure, ev);
    TextView gridButton =
        Ui.iconButton(
            this,
            "grid",
            "Cuadrícula",
            () -> {
              grid.visible = !grid.visible;
              grid.invalidate();
            });
    gridButton.setBackground(Ui.background(Color.TRANSPARENT, 16, this));
    exposure.addView(gridButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
    cameraFooter.addView(exposure, Ui.match(44, this));
    LinearLayout modes = Ui.row(this);
    modeRow = modes;
    modes.setGravity(Gravity.CENTER);
    modeButton = Ui.chip(this, "Foto", true, () -> selectMode(false));
    modeButton.setContentDescription("Modo Foto");
    portraitButton = Ui.chip(this, "Retrato", false, () -> selectMode(true));
    portraitButton.setContentDescription("Modo Retrato nativo");
    modes.addView(modeButton, new LinearLayout.LayoutParams(dp(56), dp(44)));
    LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(dp(72), dp(44));
    mp.leftMargin = dp(4);
    modes.addView(portraitButton, mp);
    cameraFooter.addView(modes, Ui.match(44, this));
    LinearLayout controls = Ui.row(this);
    controls.setGravity(Gravity.CENTER);
    TextView gallery = Ui.iconButton(this, "gallery", "Abrir galería", this::showGallery);
    gallery.setPadding(dp(16), dp(16), dp(16), dp(16));
    controls.addView(gallery, new LinearLayout.LayoutParams(dp(56), dp(56)));
    FrameLayout shutterContainer = new FrameLayout(this);
    shutter = new Shutter(this);
    shutter.setContentDescription("Tomar foto a máxima resolución");
    shutter.setFocusable(true);
    shutter.setClickable(true);
    shutter.setOnClickListener(
        v -> {
          shutter.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
          takePhoto();
        });
    FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(dp(80), dp(80), Gravity.CENTER);
    shutterContainer.addView(shutter, sp);
    controls.addView(shutterContainer, new LinearLayout.LayoutParams(0, dp(90), 1));
    TextView flip =
        Ui.iconButton(this, "flip", "Cambiar cámara frontal o trasera", this::flipCamera);
    flip.setPadding(dp(16), dp(16), dp(16), dp(16));
    controls.addView(flip, new LinearLayout.LayoutParams(dp(56), dp(56)));
    cameraFooter.addView(controls);
    statusLabel = Ui.text(this, "", 11, Ui.TEXT);
    statusLabel.setGravity(Gravity.CENTER);
    statusLabel.setSingleLine(true);
    statusLabel.setEllipsize(TextUtils.TruncateAt.END);
    statusLabel.setPadding(dp(12), dp(8), dp(12), dp(8));
    statusLabel.setBackground(Ui.background(0xe01d251f, 16, this));
    statusLabel.setVisibility(View.GONE);
    statusLabel.setOnClickListener(v -> Ui.info(this, "Estado", lastStatus));
    FrameLayout.LayoutParams statusParams =
        new FrameLayout.LayoutParams(-1, dp(36), Gravity.BOTTOM);
    statusParams.setMargins(dp(14), 0, dp(14), dp(64));
    viewfinder.addView(statusLabel, statusParams);
    adaptCameraLayout(getResources().getConfiguration());
    updateRecipe();
  }

  private void adaptCameraLayout(Configuration configuration) {
    boolean landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE;
    int panelWidth = landscape ? dp(260) : -1;
    FrameLayout.LayoutParams header =
        new FrameLayout.LayoutParams(panelWidth, dp(130), Gravity.TOP | Gravity.RIGHT);
    FrameLayout.LayoutParams footer =
        new FrameLayout.LayoutParams(
            panelWidth, dp(landscape ? 178 : 134), Gravity.BOTTOM | Gravity.RIGHT);
    FrameLayout.LayoutParams finder = new FrameLayout.LayoutParams(-1, -1);
    if (landscape) finder.rightMargin = dp(276);
    else {
      finder.topMargin = dp(130);
      finder.bottomMargin = dp(134);
    }
    ViewGroup destination = landscape ? cameraFooter : exposureRow;
    if (modeRow.getParent() != destination) {
      ((ViewGroup) modeRow.getParent()).removeView(modeRow);
      if (landscape) cameraFooter.addView(modeRow, 1, Ui.match(44, this));
      else exposureRow.addView(modeRow, new LinearLayout.LayoutParams(dp(132), dp(44)));
    }
    cameraHeader.setLayoutParams(header);
    cameraFooter.setLayoutParams(footer);
    viewfinder.setLayoutParams(finder);
  }

  @Override
  public void onConfigurationChanged(Configuration configuration) {
    super.onConfigurationChanged(configuration);
    adaptCameraLayout(configuration);
    updatePreviewOrientation();
  }

  private int displayDegrees() {
    Display display = root.getDisplay();
    return (display == null ? Surface.ROTATION_0 : display.getRotation()) * 90;
  }

  private void updatePreviewOrientation() {
    if (previewSize != null)
      preview.geometry(previewSize, sensorRotation, previewFront, displayDegrees());
  }

  private void loadLenses() {
    try {
      lenses = camera.lenses();
      lens =
          lenses.stream()
              .filter(l -> !l.front() && l.title().startsWith("Auto"))
              .findFirst()
              .orElse(lenses.isEmpty() ? null : lenses.get(0));
      renderLenses();
    } catch (Exception e) {
      status("No se pudieron consultar los lentes: " + e.getMessage());
    }
  }

  private void renderLenses() {
    lensRow.removeAllViews();
    for (CameraEngine.Lens l : lenses) {
      if (lens != null && l.front() != lens.front()) continue;
      String text =
          l.title().startsWith("Auto")
              ? "Auto"
              : l.front()
                  ? String.format(
                      Locale.US,
                      "%.1f MP",
                      l.photoSize().getWidth() * l.photoSize().getHeight() / 1e6)
                  : String.format(Locale.US, "%.1f mm", l.focalLength());
      TextView item =
          Ui.chip(
              this,
              text,
              l.equals(lens),
              () -> {
                if (capturing) return;
                lens = l;
                if (portrait && !l.supportsPortrait()) {
                  portrait = false;
                  status("Este lente usa modo Foto; no anuncia retrato nativo.");
                  modeButton.setText("Foto ▾");
                }
                renderLenses();
                openCamera();
              });
      item.setTextSize(12);
      item.setContentDescription(l.title() + ", " + l.resolution());
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(44));
      p.setMargins(dp(3), 0, dp(3), 0);
      lensRow.addView(item, p);
    }
  }

  private void openCamera() {
    if (!resumed || !screen.equals("camera") || texture == null) return;
    if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
      permissionHint.setText(
          "Activa el permiso de cámara en Ajustes.\nPuedes explorar las recetas mientras tanto.");
      return;
    }
    if (lens == null) {
      permissionHint.setText("No hay cámaras disponibles en este dispositivo.");
      return;
    }
    permissionHint.setVisibility(View.VISIBLE);
    permissionHint.setText("Abriendo cámara…");
    exposureInfo.setText("Auto");
    updateModeControls();
    shutter.setEnabled(false);
    previewReady = false;
    previewSize = null;
    camera.hdr(store.hdr());
    camera.open(lens, texture, portrait);
    updateHdr();
    torchButton.setEnabled(!portrait);
    torchButton.setText(portrait ? "Luz · AUTO" : torch ? "Luz · ON" : "Luz · OFF");
    exposureControl.setEnabled(!portrait);
    evLabel.setText(portrait ? "EV AUTO" : "EV  " + signed(exposureControl.getProgress() - 2));
    evLabel.setAlpha(portrait ? .4f : 1f);
  }

  @Override
  protected void onResume() {
    super.onResume();
    resumed = true;
    getSystemService(DisplayManager.class).registerDisplayListener(displayListener, main);
    preview.onResume();
    updatePreviewOrientation();
    if (screen.equals("camera")) openCamera();
  }

  @Override
  protected void onPause() {
    resumed = false;
    getSystemService(DisplayManager.class).unregisterDisplayListener(displayListener);
    if (capturing && !exporting) {
      capturing = false;
      shutter.busy = false;
      shutter.invalidate();
      status("Captura interrumpida al salir de la cámara.");
    }
    camera.close();
    preview.onPause();
    super.onPause();
  }

  @Override
  protected void onDestroy() {
    main.removeCallbacks(hideStatus);
    camera.destroy();
    worker.shutdown();
    images.shutdownNow();
    super.onDestroy();
  }

  @Override
  protected void onSaveInstanceState(Bundle out) {
    if (lastPhoto != null) out.putString("lastPhoto", lastPhoto.toString());
    super.onSaveInstanceState(out);
  }

  @Override
  public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
    super.onRequestPermissionsResult(code, permissions, results);
    if (code == 10) openCamera();
  }

  @Override
  public void ready(CameraEngine.Lens selected, android.util.Size size, int rotation) {
    if (isDestroyed() || !screen.equals("camera")) return;
    permissionHint.setText("");
    permissionHint.setVisibility(View.GONE);
    previewReady = true;
    updateHdr();
    resolutionLabel.setText(
        String.format(
            Locale.US,
            "%.1f MP",
            selected.photoSize().getWidth() * selected.photoSize().getHeight() / 1e6));
    previewSize = size;
    sensorRotation = rotation;
    previewFront = selected.front();
    updatePreviewOrientation();
    shutter.setEnabled(!capturing);
  }

  @Override
  public void exposureInfo(String message) {
    if (isDestroyed()) return;
    exposureMessage = message;
    exposureInfo.setContentDescription("Datos de captura. " + message);
    String iso = "", time = "";
    for (String part : message.split(" · ")) {
      if (iso.isEmpty() && part.matches("ISO \\d+.*")) iso = part;
      if (time.isEmpty() && part.matches(".*[0-9] s.*")) time = part;
    }
    exposureInfo.setText(iso.isEmpty() ? "Auto" : iso + (time.isEmpty() ? "" : " · " + time));
  }

  @Override
  public void error(String message) {
    if (isDestroyed()) return;
    capturing = false;
    shutter.busy = false;
    shutter.invalidate();
    shutter.setEnabled(previewReady);
    if (previewSize == null) {
      permissionHint.setVisibility(View.VISIBLE);
      permissionHint.setText(message + "\nToca para reintentar.");
    }
    status(message);
    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
  }

  @Override
  public void captured(File jpeg, CameraEngine.Lens selected) {
    develop(jpeg, null);
  }

  @Override
  public void captured(HdrCapture capture, CameraEngine.Lens selected) {
    develop(capture.reference(), capture);
  }

  private void develop(File jpeg, HdrCapture hdr) {
    exporting = true;
    Recipe applied = shotRecipe == null ? recipe.copy() : shotRecipe;
    boolean keep = store.keepOriginal();
    PhotoFormat format = store.photoFormat();
    worker.execute(
        () -> {
          try {
            long started = SystemClock.elapsedRealtime();
            PhotoExporter exporter = new PhotoExporter(this);
            PhotoExporter.Progress progress = text -> main.post(() -> status(text));
            PhotoExporter.Result result =
                hdr == null
                    ? exporter.export(jpeg, applied, keep, format, progress)
                    : exporter.export(hdr, applied, keep, format, progress);
            if (hdr != null) hdr.delete();
            else jpeg.delete();
            main.post(
                () -> {
                  if (isDestroyed()) return;
                  exporting = false;
                  lastPhoto = result.photo();
                  capturing = false;
                  shutter.busy = false;
                  shutter.setEnabled(previewReady);
                  shutter.invalidate();
                  status(
                      result.warning().isEmpty()
                          ? "Guardada · "
                              + result.width()
                              + " × "
                              + result.height()
                              + " · "
                              + applied.name
                              + (result.processing().startsWith("HDR")
                                  ? " · HDR"
                                  : hdr == null ? "" : " · referencia")
                              + String.format(
                                  Locale.US,
                                  " · %.1f s",
                                  (SystemClock.elapsedRealtime() - started) / 1000.0)
                          : result.warning());
                  if (!result.warning().isEmpty())
                    new AlertDialog.Builder(this)
                        .setMessage(result.warning())
                        .setPositiveButton("Entendido", null)
                        .show();
                });
          } catch (Exception e) {
            main.post(
                () -> {
                  exporting = false;
                  error(
                      "No se pudo publicar la foto. El JPEG permanece en la caché para"
                          + " recuperación: "
                          + e.getMessage());
                });
          }
        });
  }

  private void takePhoto() {
    if (capturing) return;
    if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
      requestPermissions(new String[] {Manifest.permission.CAMERA}, 10);
      return;
    }
    capturing = true;
    if (!portrait) previewReady = false;
    shutter.setEnabled(false);
    shotRecipe = recipe.copy();
    shutter.busy = true;
    shutter.invalidate();
    status(portrait ? "Capturando retrato nativo…" : "Midiendo exposición y enfoque…");
    camera.capture(displayDegrees());
  }

  private void updateModeControls() {
    modeButton.setText("Foto");
    Ui.select(modeButton, !portrait);
    Ui.select(portraitButton, portrait);
    boolean available =
        lenses.stream()
            .anyMatch(l -> l.supportsPortrait() && (lens == null || l.front() == lens.front()));
    portraitButton.setAlpha(available ? 1 : .4f);
    portraitButton.setContentDescription(
        available ? "Modo Retrato nativo" : "Retrato no disponible en esta cámara");
  }

  private void selectMode(boolean next) {
    if (capturing || portrait == next) return;
    if (next && (lens == null || !lens.supportsPortrait())) {
      CameraEngine.Lens available =
          lenses.stream()
              .filter(l -> l.supportsPortrait() && (lens == null || l.front() == lens.front()))
              .findFirst()
              .orElse(null);
      if (available == null) {
        Toast.makeText(this, "Retrato no disponible en esta cámara", Toast.LENGTH_SHORT).show();
        return;
      }
      lens = available;
    }
    portrait = next;
    updateModeControls();
    renderLenses();
    openCamera();
  }

  private void flipCamera() {
    if (capturing || lens == null) return;
    lens = lenses.stream().filter(l -> l.front() != lens.front()).findFirst().orElse(lens);
    if (portrait && !lens.supportsPortrait()) {
      portrait = false;
      modeButton.setText("Foto ▾");
    }
    renderLenses();
    openCamera();
  }

  private void updateRecipe() {
    recipeName.setText(recipe.name);
    simulationLabel.setText(
        recipe.simulation.equals("Natural")
            ? "COLOR ORIGINAL"
            : "RECETA ACTIVA · " + recipe.simulation.toUpperCase(Locale.ROOT));
    preview.recipe(recipe);
    camera.recipe(recipe);
  }

  private void apply(Recipe selected) {
    recipe = selected;
    store.selected(recipe.id);
    updateRecipe();
    showCamera();
    status("«" + recipe.name + "» aplicada · vista previa en vivo");
  }

  private void status(String message) {
    lastStatus = message;
    String compact = message;
    if (message.startsWith("Guardada")) compact = "Foto guardada";
    else if (message.startsWith("Guardando")) compact = "Guardando…";
    else if (message.startsWith("Revelando")) {
      java.util.regex.Matcher progress =
          java.util.regex.Pattern.compile("[0-9]+%").matcher(message);
      compact = "Revelando" + (progress.find() ? " · " + progress.group() : "…");
    } else if (message.contains("aplicada")) compact = "Receta aplicada";
    statusLabel.setText(compact);
    statusLabel.setContentDescription(message);
    statusLabel.setVisibility(View.VISIBLE);
    main.removeCallbacks(hideStatus);
    if (!capturing) main.postDelayed(hideStatus, 4000);
  }

  private void showCamera() {
    backAction = this::finish;
    screen = "camera";
    overlay.removeAllViews();
    overlay.setVisibility(View.GONE);
    cameraLayout.setVisibility(View.VISIBLE);
    openCamera();
  }

  private LinearLayout page(String name, Runnable back) {
    backAction = back;
    camera.close();
    screen = name;
    cameraLayout.setVisibility(View.GONE);
    overlay.setVisibility(View.VISIBLE);
    overlay.removeAllViews();
    LinearLayout page = Ui.column(this);
    page.setPadding(dp(20), 0, dp(20), 0);
    overlay.addView(page, new FrameLayout.LayoutParams(-1, -1));
    LinearLayout header = Ui.row(this);
    header.addView(
        Ui.iconButton(this, "back", "Volver", back), new LinearLayout.LayoutParams(dp(48), dp(48)));
    TextView title = Ui.text(this, name, 23, Ui.TEXT);
    title.setPadding(dp(14), 0, 0, 0);
    title.setTypeface(null, Typeface.BOLD);
    Ui.weight(header, title);
    page.addView(header, Ui.match(68, this));
    return page;
  }

  private void library() {
    if (capturing) {
      Toast.makeText(this, "Espera a que termine de guardar", Toast.LENGTH_SHORT).show();
      return;
    }
    LinearLayout page = page("Recetas", this::showCamera);
    Runnable create =
        () ->
            edit(
                new Recipe(
                    UUID.randomUUID().toString(), "Mi receta", "Classic Chrome", "Receta personal"),
                true);
    ((LinearLayout) page.getChildAt(0))
        .addView(
            Ui.iconButton(this, "plus", "Crear receta", create),
            new LinearLayout.LayoutParams(dp(48), dp(48)));
    LinearLayout sources = Ui.row(this);
    Ui.weight(
        sources,
        Ui.action(
            this,
            "Fuji X Weekly",
            "globe",
            false,
            () -> browser("https://fujixweekly.com/recipes/")));
    Ui.weight(
        sources,
        Ui.action(
            this, "FujiRecipes", "globe", false, () -> browser("https://fujirecipes.co/recipes")));
    page.addView(sources, Ui.match(56, this));
    Ui.gap(page, 6);
    page.addView(
        Ui.action(
            this,
            "FujiStyle",
            "globe",
            false,
            () -> browser("https://www.fujistyleapp.com/fujifilm-recipes/")),
        Ui.match(48, this));
    Ui.gap(page, 12);
    EditText search = input("Buscar recetas", "");
    search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
    search.setOnEditorActionListener(
        (v, action, event) -> {
          if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
          ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
              .hideSoftInputFromWindow(search.getWindowToken(), 0);
          search.clearFocus();
          return true;
        });
    UiIcon searchIcon = new UiIcon("search", Ui.MUTED);
    searchIcon.setBounds(0, 0, dp(20), dp(20));
    search.setCompoundDrawables(searchIcon, null, null, null);
    search.setCompoundDrawablePadding(dp(10));
    page.addView(search, Ui.match(48, this));
    Ui.gap(page, 10);
    LinearLayout filter = Ui.row(this);
    String[] mode = {"Todas"}, query = {""};
    LinearLayout list = Ui.column(this);
    Runnable render =
        () -> {
          list.removeAllViews();
          LinearLayout row = null;
          int count = 0;
          int cols =
              Math.max(2, Math.min(3, getResources().getConfiguration().screenWidthDp / 175));
          for (Recipe r : store.all()) {
            boolean mono =
                r.simulation.toLowerCase(Locale.ROOT).contains("acros")
                    || r.simulation.toLowerCase(Locale.ROOT).contains("monochrome");
            if (!(r.name + " " + r.simulation).toLowerCase(Locale.ROOT).contains(query[0])
                || mode[0].equals("B&N") && !mono
                || mode[0].equals("Color") && mono
                || mode[0].equals("Mías") && store.isBuiltIn(r.id)) continue;
            if (count % cols == 0) {
              row = Ui.row(this);
              row.setGravity(Gravity.TOP);
              list.addView(row);
            }
            recipeCard(row, r);
            count++;
          }
          if (count == 0) {
            TextView empty = Ui.text(this, "Sin resultados", 16, Ui.MUTED);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(44), 0, dp(44));
            list.addView(empty);
          } else if (count % cols != 0)
            for (int n = count % cols; n < cols; n++)
              row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        };
    for (String tab : new String[] {"Todas", "Color", "B&N", "Mías"}) {
      TextView chip = Ui.chip(this, tab, tab.equals(mode[0]), () -> {});
      chip.setOnClickListener(
          v -> {
            mode[0] = tab;
            for (int i = 0; i < filter.getChildCount(); i++)
              Ui.select((TextView) filter.getChildAt(i), filter.getChildAt(i) == chip);
            render.run();
          });
      LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(44), 1);
      params.setMargins(dp(2), 0, dp(2), 0);
      filter.addView(chip, params);
    }
    page.addView(filter);
    Ui.gap(page, 12);
    ScrollView scroll = new ScrollView(this);
    scroll.setClipToPadding(false);
    scroll.setVerticalScrollBarEnabled(false);
    scroll.addView(list);
    page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    search.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int st, int c, int a) {}

          public void onTextChanged(CharSequence value, int st, int before, int count) {
            query[0] = value.toString().toLowerCase(Locale.ROOT);
            render.run();
          }

          public void afterTextChanged(Editable value) {}
        });
    render.run();
  }

  private void recipeCard(LinearLayout parent, Recipe r) {
    LinearLayout card = Ui.column(this);
    card.setBackground(Ui.background(Ui.PANEL, 16, this));
    card.setClipToOutline(true);
    addImage(card, r, 116);
    LinearLayout info = Ui.column(this);
    info.setPadding(dp(12), dp(10), dp(12), dp(12));
    TextView tag =
        Ui.text(this, r.simulation + (r.id.equals(recipe.id) ? " · ✓" : ""), 10, Ui.ACCENT);
    tag.setSingleLine(true);
    tag.setEllipsize(TextUtils.TruncateAt.END);
    info.addView(tag);
    TextView name = Ui.text(this, r.name, 16, Ui.TEXT);
    name.setTypeface(null, Typeface.BOLD);
    name.setLines(2);
    name.setEllipsize(TextUtils.TruncateAt.END);
    name.setPadding(0, dp(5), 0, 0);
    info.addView(name);
    card.addView(info);
    card.setOnClickListener(v -> detail(r));
    card.setFocusable(true);
    card.setContentDescription("Ver receta " + r.name + (r.id.equals(recipe.id) ? ", activa" : ""));
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
    params.setMargins(dp(4), 0, dp(4), dp(12));
    parent.addView(card, params);
  }

  private void addImage(LinearLayout parent, Recipe r, int height) {
    if (r.imageUrl.startsWith("https://")) {
      FrameLayout box = new FrameLayout(this);
      box.setBackgroundColor(Ui.LINE);
      TextView loading = Ui.text(this, "Cargando…", 12, Ui.MUTED);
      loading.setGravity(Gravity.CENTER);
      box.addView(loading, new FrameLayout.LayoutParams(-1, -1));
      ImageView image = new ImageView(this);
      image.setScaleType(ImageView.ScaleType.CENTER_CROP);
      image.setContentDescription("Imagen de referencia de " + r.name);
      box.addView(image, new FrameLayout.LayoutParams(-1, -1));
      parent.addView(box, Ui.match(height, this));
      loadImage(r.imageUrl, image, loading);
      TextView source = Ui.text(this, "Foto de la fuente ↗", 10, Ui.MUTED);
      source.setPadding(dp(12), dp(4), dp(12), dp(4));
      parent.addView(source);
    } else {
      parent.addView(new SampleArt(this, r), Ui.match(height, this));
      TextView note = Ui.text(this, "Ilustración", 9, Ui.MUTED);
      note.setPadding(dp(12), dp(4), dp(12), dp(4));
      parent.addView(note);
    }
  }

  private void detail(Recipe r) {
    LinearLayout page = page("La receta", this::library);
    ScrollView scroll = new ScrollView(this);
    LinearLayout content = Ui.column(this);
    scroll.addView(content);
    page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    addImage(content, r, 220);
    Ui.gap(content, 20);
    TextView title = Ui.text(this, r.name, 28, Ui.TEXT);
    title.setTypeface(null, Typeface.BOLD);
    content.addView(title);
    Ui.gap(content, 6);
    content.addView(Ui.text(this, r.simulation, 14, Ui.ACCENT));
    Ui.gap(content, 18);
    String[][] settings = {
      {"Simulación base", r.simulation},
      {"Sensibilidad", r.iso.label()},
      {"Balance de blancos", r.kelvin + " K"},
      {"Desplazamiento WB", "R " + signed(r.red) + " / B " + signed(r.blue)},
      {"Luces", signed(r.highlights)},
      {"Sombras", signed(r.shadows)},
      {"Color", signed(r.color)},
      {"Grano", r.grain == 0 ? "Sin grano" : r.grain > .025 ? "Fuerte" : "Suave"}
    };
    LinearLayout settingRow = null;
    for (int i = 1; i < settings.length; i++) {
      if ((i - 1) % 2 == 0) {
        settingRow = Ui.row(this);
        content.addView(settingRow);
      }
      LinearLayout tile = Ui.column(this);
      tile.setPadding(dp(12), dp(10), dp(12), dp(10));
      tile.setBackground(Ui.background(Ui.PANEL, 12, this));
      tile.addView(Ui.text(this, settings[i][0], 10, Ui.MUTED));
      TextView value = Ui.text(this, settings[i][1], 14, Ui.TEXT);
      value.setTypeface(null, Typeface.BOLD);
      tile.addView(value);
      LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
      tp.setMargins(dp(3), 0, dp(3), dp(6));
      settingRow.addView(tile, tp);
    }
    if ((settings.length - 1) % 2 != 0)
      settingRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
    Ui.gap(content, 16);
    content.addView(
        Ui.action(
            this,
            "Sobre esta receta",
            "info",
            false,
            () ->
                Ui.info(
                    this,
                    r.name,
                    r.description
                        + "\n\n"
                        + "Emulación visual. DR, claridad, nitidez, reducción de ruido y Color"
                        + " Chrome de Fujifilm no se trasladan. Consulta los valores originales en"
                        + " la fuente.")));
    if (!r.sourceUrl.isEmpty()) {
      Ui.gap(content, 16);
      content.addView(Ui.button(this, "Ver fuente ↗", false, () -> browser(r.sourceUrl)));
    }
    Ui.gap(content, 12);
    content.addView(Ui.button(this, "Editar receta", false, () -> edit(r, false)));
    if (!store.isBuiltIn(r.id)) {
      Ui.gap(content, 12);
      content.addView(
          Ui.button(
              this,
              "Eliminar receta",
              false,
              () ->
                  new AlertDialog.Builder(this)
                      .setMessage("¿Eliminar «" + r.name + "» de tus recetas?")
                      .setNegativeButton("Cancelar", null)
                      .setPositiveButton(
                          "Eliminar",
                          (d, w) -> {
                            store.delete(r.id);
                            if (recipe.id.equals(r.id)) {
                              recipe = Recipe.defaults().get(1);
                              store.selected(recipe.id);
                              updateRecipe();
                            }
                            library();
                          })
                      .show()));
    }
    Ui.gap(content, 18);
    LinearLayout.LayoutParams ap = Ui.match(54, this);
    ap.setMargins(0, dp(8), 0, dp(10));
    page.addView(Ui.button(this, "Usar receta", true, () -> apply(r)), ap);
  }

  private void browser(String url) {
    startActivityForResult(new Intent(this, RecipeBrowserActivity.class).putExtra("url", url), 20);
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (request == 20 && result == RESULT_OK && data != null) {
      try {
        Recipe imported = Recipe.fromJson(new JSONObject(data.getStringExtra("recipe")));
        edit(imported, true);
      } catch (Exception e) {
        Toast.makeText(this, "No se pudo importar esta receta", Toast.LENGTH_LONG).show();
      }
    }
  }

  private void edit(Recipe original, boolean isNew) {
    Recipe editing = original.copy();
    if (store.isBuiltIn(editing.id)) {
      editing.id = UUID.randomUUID().toString();
      editing.name += " · personal";
    }
    ScrollView scroll = new ScrollView(this);
    LinearLayout form = Ui.column(this);
    form.setPadding(dp(22), dp(12), dp(22), dp(12));
    scroll.addView(form);
    form.addView(Ui.text(this, "Personaliza tu receta", 12, Ui.MUTED));
    Ui.gap(form, 12);
    EditText name = input("Nombre", editing.name);
    form.addView(name);
    Ui.gap(form, 12);
    form.addView(Ui.text(this, "ISO de captura · Auto, 800 o Auto 160-6400", 12, Ui.ACCENT));
    EditText isoInput = input("ISO", editing.iso.source());
    form.addView(isoInput);
    form.addView(Ui.text(this, "Velocidad automática · EV mantiene tu compensación", 12, Ui.MUTED));
    Ui.gap(form, 12);
    String[] sims = {
      "Classic Chrome",
      "Classic Negative",
      "Provia",
      "Velvia",
      "Astia",
      "Pro Neg. Hi",
      "Pro Neg. Std",
      "Eterna",
      "Eterna Bleach Bypass",
      "Acros",
      "Monochrome",
      "Nostalgic Neg",
      "Reala Ace",
      "Natural"
    };
    Spinner sim = new Spinner(this);
    ArrayAdapter<String> adapter =
        new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, sims);
    sim.setAdapter(adapter);
    for (int i = 0; i < sims.length; i++)
      if (sims[i].equalsIgnoreCase(editing.simulation)) sim.setSelection(i);
    form.addView(Ui.text(this, "Simulación base", 12, Ui.ACCENT));
    form.addView(sim, Ui.match(50, this));
    toneSlider(form, "Luces", editing.highlights, v -> editing.highlights = v / 2f);
    toneSlider(form, "Sombras", editing.shadows, v -> editing.shadows = v / 2f);
    slider(form, "Color", -4, 4, editing.color, v -> editing.color = v);
    slider(form, "Balance de blancos (K)", 2500, 10000, editing.kelvin, v -> editing.kelvin = v);
    slider(form, "WB rojo", -9, 9, editing.red, v -> editing.red = v);
    slider(form, "WB azul", -9, 9, editing.blue, v -> editing.blue = v);
    slider(form, "Grano", 0, 60, Math.round(editing.grain * 1000), v -> editing.grain = v / 1000f);
    slider(
        form,
        "Negros levantados",
        0,
        100,
        Math.round(editing.fade * 1000),
        v -> editing.fade = v / 1000f);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle(isNew ? "Guardar receta" : "Ajustar receta")
            .setView(scroll)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar", null)
            .create();
    dialog.setOnShowListener(
        d ->
            dialog
                .getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(
                    v -> {
                      String value = name.getText().toString().trim();
                      if (value.isEmpty()) {
                        name.setError("Escribe un nombre");
                        return;
                      }
                      editing.name = value;
                      IsoSetting iso = IsoSetting.parse(isoInput.getText().toString());
                      if (iso.mode() == IsoSetting.Mode.UNRECOGNIZED
                          && !isoInput.getText().toString().trim().equals(editing.iso.source())) {
                        isoInput.setError("Usa Auto, un ISO fijo (800) o un rango (Auto 160-6400)");
                        return;
                      }
                      editing.iso = iso;
                      editing.simulation = (String) sim.getSelectedItem();
                      store.save(editing);
                      dialog.dismiss();
                      detail(editing);
                    }));
    dialog.show();
  }

  private interface IntChange {
    void set(int n);
  }

  private void toneSlider(LinearLayout parent, String label, float current, IntChange change) {
    TextView text = Ui.text(this, label + "  ·  " + signed(current), 13, Ui.TEXT);
    parent.addView(text);
    SeekBar bar = new SeekBar(this);
    bar.setMax(12);
    bar.setProgress(Math.round((current + 2) * 2));
    bar.setContentDescription(label);
    bar.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {}

          public void onProgressChanged(SeekBar s, int p, boolean user) {
            text.setText(label + "  ·  " + signed((p - 4) / 2f));
            change.set(p - 4);
          }
        });
    parent.addView(bar, Ui.match(42, this));
  }

  private String signed(float n) {
    return (n > 0 ? "+" : "")
        + (n == Math.round(n) ? Integer.toString(Math.round(n)) : Float.toString(n));
  }

  private void slider(
      LinearLayout parent, String label, int min, int max, int current, IntChange changed) {
    TextView text = Ui.text(this, label + "  ·  " + current, 13, Ui.TEXT);
    parent.addView(text);
    SeekBar bar = new SeekBar(this);
    bar.setMax(max - min);
    bar.setProgress(current - min);
    bar.setContentDescription(label);
    bar.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {}

          public void onProgressChanged(SeekBar s, int p, boolean user) {
            text.setText(label + "  ·  " + (p + min));
            changed.set(p + min);
          }
        });
    parent.addView(bar, Ui.match(42, this));
  }

  private EditText input(String hint, String value) {
    EditText input = new EditText(this);
    input.setTextColor(Ui.TEXT);
    input.setHintTextColor(Ui.MUTED);
    input.setTextSize(14);
    input.setHint(hint);
    input.setText(value);
    input.setPadding(dp(14), dp(12), dp(14), dp(12));
    input.setBackground(Ui.background(Ui.PANEL, 12, this));
    input.setSingleLine(true);
    return input;
  }

  private void updateHdr() {
    if (hdrButton == null) return;
    boolean available = !portrait && !torch && camera.hdrAvailable();
    hdrButton.setText(available ? store.hdr() ? "HDR" : "HDR · OFF" : "HDR —");
    Ui.select(hdrButton, available && store.hdr());
    hdrButton.setEnabled(available);
    hdrButton.setAlpha(available ? 1 : .4f);
    hdrButton.setContentDescription(
        available
            ? "HDR de tres tomas, " + (store.hdr() ? "activado" : "desactivado")
            : "HDR no disponible: requiere Foto, linterna apagada y control manual del lente");
  }

  private void settings() {
    if (capturing) {
      Toast.makeText(this, "Espera a que termine de guardar la foto.", Toast.LENGTH_SHORT).show();
      return;
    }
    LinearLayout page = page("Ajustes", this::showCamera);
    ScrollView scroll = new ScrollView(this);
    LinearLayout content = Ui.column(this);
    scroll.addView(content);
    page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    Ui.gap(content, 12);
    content.addView(Ui.text(this, "CAPTURA", 11, Ui.ACCENT));
    Switch hdrSetting = new Switch(this);
    hdrSetting.setText("HDR de tres tomas");
    hdrSetting.setTextColor(Ui.TEXT);
    hdrSetting.setChecked(store.hdr());
    hdrSetting.setTag("hdr-setting");
    hdrSetting.setOnCheckedChangeListener(
        (button, enabled) -> {
          store.hdr(enabled);
          camera.hdr(enabled);
          updateHdr();
        });
    content.addView(hdrSetting, Ui.match(56, this));
    content.addView(
        Ui.text(
            this,
            "Recupera luces y sombras antes de aplicar la receta. Mantén el teléfono firme; las"
                + " zonas con movimiento conservan la referencia. Foto, sin linterna y en lentes"
                + " con control manual.",
            12,
            Ui.MUTED));
    TextView quality = Ui.text(this, "Formato de guardado", 15, Ui.TEXT);
    quality.setPadding(0, dp(12), 0, dp(12));
    content.addView(quality);
    LinearLayout formats = Ui.row(this);
    TextView png = Ui.chip(this, "PNG", store.photoFormat() == PhotoFormat.PNG, () -> {});
    TextView jpg = Ui.chip(this, "JPG", store.photoFormat() == PhotoFormat.JPG, () -> {});
    png.setTag("format-PNG");
    jpg.setTag("format-JPG");
    TextView formatHint = Ui.text(this, "", 13, Ui.MUTED);
    formatHint.setPadding(0, dp(10), 0, dp(12));
    Runnable refreshFormat =
        () -> {
          PhotoFormat format = store.photoFormat();
          Ui.select(png, format == PhotoFormat.PNG);
          Ui.select(jpg, format == PhotoFormat.JPG);
          formatHint.setText(
              format == PhotoFormat.PNG
                  ? "Sin pérdida al guardar · archivos más grandes. Ideal para seguir editando."
                  : "Calidad alta · menos espacio. Ideal para uso diario y compartir; añade"
                      + " compresión con pérdida.");
        };
    png.setOnClickListener(
        v -> {
          store.photoFormat(PhotoFormat.PNG);
          refreshFormat.run();
        });
    jpg.setOnClickListener(
        v -> {
          store.photoFormat(PhotoFormat.JPG);
          refreshFormat.run();
        });
    Ui.weight(formats, png);
    Ui.weight(formats, jpg);
    content.addView(formats);
    refreshFormat.run();
    content.addView(formatHint);
    content.addView(
        Ui.text(
            this,
            "Ambos conservan la resolución completa. Se aplica a recetas y copias con marco.",
            12,
            Ui.MUTED));
    Ui.gap(content, 8);
    Switch keep = new Switch(this);
    keep.setText("Guardar original JPEG");
    keep.setTextColor(Ui.TEXT);
    keep.setChecked(store.keepOriginal());
    keep.setOnCheckedChangeListener((button, checked) -> store.keepOriginal(checked));
    content.addView(keep, Ui.match(56, this));
    content.addView(
        Ui.action(
            this,
            "Cómo se guardan las fotos",
            "info",
            false,
            () ->
                Ui.info(
                    this,
                    "Tus archivos",
                    "PNG conserva los píxeles revelados sin añadir compresión con pérdida. Elige"
                        + " PNG para archivar o seguir editando; suele ocupar más espacio.\n\n"
                        + "JPG se guarda con calidad 97 y color 4:4:4: ocupa menos y es práctico"
                        + " para compartir, aunque puede perder algo de detalle por compresión.\n\n"
                        + "Ambos mantienen las dimensiones completas y la receta registrada. Las"
                        + " copias con marco usan el mismo formato. El tamaño depende de la"
                        + " foto.\n\n"
                        + "El JPEG original del teléfono conserva los metadatos del fabricante. El"
                        + " modo Natural sin HDR guarda ese JPEG directamente. Cambiar el formato"
                        + " no convierte las fotos anteriores. Los archivos se guardan en"
                        + " Pictures/Luma.")));
    Ui.gap(content, 24);
    content.addView(Ui.text(this, "CÁMARAS", 11, Ui.ACCENT));
    Ui.gap(content, 10);
    StringBuilder diagnostics = new StringBuilder();
    for (CameraEngine.Lens l : lenses) {
      diagnostics
          .append(l.title())
          .append("\nID: ")
          .append(l.key())
          .append(" · ")
          .append(l.resolution())
          .append(
              l.supportsPortrait()
                  ? "\nRetrato: " + l.forPortrait().resolution()
                  : "\nSin retrato nativo")
          .append("\n\n");
    }
    content.addView(
        Ui.action(
            this,
            lenses.size() + " cámaras disponibles",
            "camera",
            false,
            () ->
                Ui.info(
                    this,
                    "Lentes disponibles",
                    diagnostics
                        + "El fabricante decide qué cámaras y tamaños expone a las"
                        + " aplicaciones.")));
    Ui.gap(content, 20);
    content.addView(
        Ui.action(
            this,
            "Acerca de Luma",
            "info",
            false,
            () ->
                Ui.info(
                    this,
                    "Luma Camera",
                    "Proyecto independiente de Fujifilm y Fuji X Weekly. Las recetas son"
                        + " emulaciones visuales. Las páginas e imágenes de la fuente pertenecen a"
                        + " sus autores.\n\n"
                        + "JPEG: libjpeg-turbo. This software is based in part on the work of the"
                        + " Independent JPEG Group.")));
    Ui.gap(content, 20);
    File[] recoverable =
        getCacheDir()
            .listFiles((dir, name) -> name.startsWith("luma_capture_") && name.endsWith(".jpg"));
    if (recoverable != null && recoverable.length > 0) {
      content.addView(
          Ui.button(
              this,
              "Recuperar JPEG pendientes (" + recoverable.length + ")",
              false,
              () -> recover(recoverable)));
      Ui.gap(content, 20);
    }
  }

  private void recover(File[] files) {
    worker.execute(
        () -> {
          int saved = 0;
          for (File f : files)
            try {
              PhotoExporter.Result r =
                  new PhotoExporter(this).export(f, Recipe.defaults().get(0), true, t -> {});
              f.delete();
              saved++;
            } catch (Exception ignored) {
            }
          int total = saved;
          main.post(
              () ->
                  Toast.makeText(this, "Originales recuperados: " + total, Toast.LENGTH_LONG)
                      .show());
        });
  }

  private void showGallery() {
    if (capturing) {
      Toast.makeText(this, "Espera a que termine de guardar la foto.", Toast.LENGTH_SHORT).show();
      return;
    }
    startActivity(new Intent(this, GalleryActivity.class));
  }

  private void loadImage(String url, ImageView image, TextView hint) {
    images.execute(
        () -> {
          HttpURLConnection connection = null;
          try {
            URL address = new URL(url);
            if (!address.getProtocol().equals("https")) return;
            connection = (HttpURLConnection) address.openConnection();
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(15000);
            connection.setInstanceFollowRedirects(false);
            if (connection.getResponseCode() != 200)
              throw new IOException("HTTP " + connection.getResponseCode());
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
              byte[] buf = new byte[8192];
              int n;
              while ((n = in.read(buf)) != -1) {
                if (bytes.size() + n > 10 * 1024 * 1024)
                  throw new IOException("Imagen demasiado grande para previsualizar");
                bytes.write(buf, 0, n);
              }
            }
            byte[] data = bytes.toByteArray();
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, options);
            options.inSampleSize = 1;
            while (options.outWidth / options.inSampleSize > 1600
                || options.outHeight / options.inSampleSize > 1600) options.inSampleSize *= 2;
            options.inJustDecodeBounds = false;
            Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (bitmap == null) throw new IOException("Imagen inválida");
            main.post(
                () -> {
                  if (!isDestroyed()) {
                    image.setImageBitmap(bitmap);
                    hint.setVisibility(View.GONE);
                  }
                });
          } catch (Exception | OutOfMemoryError e) {
            main.post(() -> hint.setText("Imagen no disponible · consulta la página original"));
          } finally {
            if (connection != null) connection.disconnect();
          }
        });
  }

  private int dp(float n) {
    return Ui.dp(this, n);
  }

  private String signed(int n) {
    return n > 0 ? "+" + n : Integer.toString(n);
  }

  private final class GridView extends View {
    boolean visible = true;
    private final Paint paint = new Paint();

    GridView(Context c) {
      super(c);
      setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onDraw(Canvas c) {
      if (!visible) return;
      paint.setColor(0x40ffffff);
      paint.setStrokeWidth(dp(.5f));
      for (int i = 1; i < 3; i++) {
        c.drawLine(getWidth() * i / 3f, 0, getWidth() * i / 3f, getHeight(), paint);
        c.drawLine(0, getHeight() * i / 3f, getWidth(), getHeight() * i / 3f, paint);
      }
      paint.setColor(0x70ffffff);
      float x = getWidth() / 2f, y = getHeight() / 2f;
      c.drawLine(x - dp(6), y, x + dp(6), y, paint);
      c.drawLine(x, y - dp(6), x, y + dp(6), paint);
    }
  }

  private final class Shutter extends View {
    boolean busy;
    private final Paint paint = new Paint(3);

    Shutter(Context c) {
      super(c);
    }

    @Override
    protected void onDraw(Canvas c) {
      float x = getWidth() / 2f, y = getHeight() / 2f, r = Math.min(x, y) - dp(3);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(dp(2));
      paint.setColor(Ui.ACCENT);
      c.drawCircle(x, y, r, paint);
      paint.setStyle(Paint.Style.FILL);
      paint.setColor(busy ? Ui.LINE : Ui.ACCENT);
      c.drawCircle(x, y, r - dp(7), paint);
      if (busy) {
        paint.setColor(Ui.ACCENT);
        paint.setTextSize(dp(11));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        c.drawArc(
            x - dp(12),
            y - dp(12),
            x + dp(12),
            y + dp(12),
            (SystemClock.uptimeMillis() / 4) % 360,
            260,
            false,
            paint);
        postInvalidateDelayed(24);
      }
    }
  }
}
