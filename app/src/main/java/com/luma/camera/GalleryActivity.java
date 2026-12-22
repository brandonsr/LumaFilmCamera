package com.luma.camera;

import android.content.*;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.text.InputFilter;
import android.view.*;
import android.widget.*;
import androidx.activity.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/** Private-to-the-app photo library UI, backed by the app's own MediaStore photographs. */
public final class GalleryActivity extends ComponentActivity {
  private LinearLayout root, toolbar;
  private TextView frameName;
  private TextView title, notice, saveButton;
  private GalleryImages images;
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final Handler main = new Handler(Looper.getMainLooper());
  private List<PhotoLibrary.Photo> photos = Collections.emptyList();
  private String mode = "albums", albumId = null, selectedUri = null, caption = "";
  private boolean allPhotos = false, loading, saving, showDate;
  private int request;
  private FrameStyle frame = FrameStyle.INSTANT_WHITE;
  private float border = 1;
  private android.widget.GridView grid;
  private FramePreviewView framePreview;
  private FrameLayout editorBody;
  private ScrollView editorOptions;
  private FrameLayout photoBody;
  private ZoomPhotoView photoView;
  private LinearLayout photoOptions;
  private EditText captionField;
  private Switch dateSwitch;

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    images = new GalleryImages(this);
    if (state != null) {
      mode = state.getString("mode", "albums");
      albumId = state.getString("album");
      selectedUri = state.getString("photo");
      allPhotos = state.getBoolean("all");
      caption = state.getString("caption", "");
      showDate = state.getBoolean("date");
      border = state.getFloat("border", 1);
      try {
        frame = FrameStyle.valueOf(state.getString("frame", "INSTANT_WHITE"));
      } catch (IllegalArgumentException ignored) {
      }
    } else {
      selectedUri = getIntent().getStringExtra("photo");
      if (selectedUri != null) mode = "photo";
    }
    getOnBackPressedDispatcher()
        .addCallback(
            this,
            new OnBackPressedCallback(true) {
              @Override
              public void handleOnBackPressed() {
                back();
              }
            });
    if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
    root = Ui.column(this);
    root.setBackgroundColor(Ui.BG);
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          v.setPadding(
              Ui.dp(this, 16) + insets.getSystemWindowInsetLeft(),
              insets.getSystemWindowInsetTop(),
              Ui.dp(this, 16) + insets.getSystemWindowInsetRight(),
              insets.getSystemWindowInsetBottom());
          return insets;
        });
    setContentView(root);
    header("Galería");
    message("Preparando tus fotos…");
    loadLibrary();
  }

  @Override
  protected void onSaveInstanceState(Bundle state) {
    state.putString("mode", mode);
    state.putString("album", albumId);
    state.putString("photo", selectedUri);
    state.putBoolean("all", allPhotos);
    state.putString("caption", caption);
    state.putBoolean("date", showDate);
    state.putFloat("border", border);
    state.putString("frame", frame.name());
    super.onSaveInstanceState(state);
  }

  @Override
  protected void onDestroy() {
    images.close();
    worker.shutdown();
    super.onDestroy();
  }

  @Override
  public void onConfigurationChanged(Configuration configuration) {
    super.onConfigurationChanged(configuration);
    if (grid != null) grid.setNumColumns(columns());
    if (editorBody != null) layoutEditor();
    if (photoBody != null) layoutViewer();
  }

  private int dp(float value) {
    return Ui.dp(this, value);
  }

  private void toast(String text) {
    Toast.makeText(this, text, Toast.LENGTH_LONG).show();
  }

  private void back() {
    if (saving) {
      toast("Espera a que termine de guardar la copia.");
      return;
    }
    if (mode.equals("editor")) {
      showPhoto();
      return;
    }
    if (mode.equals("photo")) {
      showCollection();
      return;
    }
    if (albumId != null) {
      albumId = null;
      showCollection();
      return;
    }
    finish();
  }

  private void header(String value) {
    request++;
    grid = null;
    editorBody = null;
    framePreview = null;
    photoBody = null;
    root.removeAllViews();
    LinearLayout bar = Ui.row(this);
    toolbar = bar;
    bar.addView(
        Ui.iconButton(this, "back", "Volver", this::back),
        new LinearLayout.LayoutParams(dp(48), dp(48)));
    title = Ui.text(this, value, 22, Ui.TEXT);
    title.setTypeface(null, android.graphics.Typeface.BOLD);
    title.setSingleLine(true);
    title.setEllipsize(TextUtils.TruncateAt.END);
    title.setPadding(dp(12), 0, dp(8), 0);
    Ui.weight(bar, title);
    root.addView(bar, Ui.match(62, this));
    notice = Ui.text(this, "", 12, Ui.MUTED);
    notice.setPadding(0, dp(4), 0, dp(6));
    notice.setVisibility(View.GONE);
    root.addView(notice);
  }

  private void setNotice(String message) {
    notice.setText(message);
    notice.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
  }

  private void message(String value) {
    TextView text = Ui.text(this, value, 15, Ui.MUTED);
    text.setGravity(Gravity.CENTER);
    text.setPadding(dp(24), dp(24), dp(24), dp(24));
    root.addView(text, new LinearLayout.LayoutParams(-1, 0, 1));
  }

  private void loadLibrary() {
    if (loading) return;
    loading = true;
    worker.execute(
        () -> {
          try {
            List<PhotoLibrary.Photo> found = new PhotoLibrary(this).load();
            main.post(
                () -> {
                  if (isDestroyed()) return;
                  loading = false;
                  photos = found;
                  if ((mode.equals("photo") || mode.equals("editor")) && selected() != null) {
                    if (mode.equals("editor")) showEditor();
                    else showPhoto();
                  } else showCollection();
                });
          } catch (Exception e) {
            main.post(
                () -> {
                  if (isDestroyed()) return;
                  loading = false;
                  header("Galería");
                  message("No se pudieron cargar las fotos de Luma. " + e.getMessage());
                  root.addView(
                      Ui.button(this, "Volver a intentar", true, this::loadLibrary),
                      Ui.match(52, this));
                });
          }
        });
  }

  private PhotoLibrary.Photo selected() {
    for (PhotoLibrary.Photo photo : photos)
      if (photo.uri().toString().equals(selectedUri)) return photo;
    return null;
  }

  private List<PhotoLibrary.Photo> currentPhotos() {
    List<PhotoLibrary.Photo> result = new ArrayList<>();
    for (PhotoLibrary.Photo photo : photos)
      if (albumId == null || photo.metadata().recipe.id.equals(albumId)) result.add(photo);
    return result;
  }

  private int columns() {
    return mode.equals("albums")
        ? Math.max(2, Math.min(4, getResources().getConfiguration().screenWidthDp / 170))
        : Math.max(3, Math.min(6, getResources().getConfiguration().screenWidthDp / 112));
  }

  private void showCollection() {
    mode = albumId == null && !allPhotos ? "albums" : "grid";
    List<PhotoLibrary.Photo> current = currentPhotos();
    String name = "Galería";
    if (albumId != null && !current.isEmpty()) name = current.get(0).metadata().recipe.name;
    header(name);
    LinearLayout tabs = Ui.row(this);
    Ui.weight(
        tabs,
        Ui.chip(
            this,
            "Recetas",
            !allPhotos,
            () -> {
              allPhotos = false;
              albumId = null;
              showCollection();
            }));
    Ui.weight(
        tabs,
        Ui.chip(
            this,
            "Todas",
            allPhotos,
            () -> {
              allPhotos = true;
              albumId = null;
              showCollection();
            }));
    root.addView(tabs, Ui.match(48, this));
    int count = albumId == null ? photos.size() : current.size();
    setNotice(count + (count == 1 ? " foto" : " fotos"));
    if (photos.isEmpty()) {
      message("Tu próxima foto empieza aquí");
      root.addView(Ui.action(this, "Tomar foto", "camera", true, this::finish), Ui.match(52, this));
      return;
    }
    if (current.isEmpty()) {
      albumId = null;
      showCollection();
      return;
    }
    grid = new android.widget.GridView(this);
    grid.setNumColumns(columns());
    grid.setHorizontalSpacing(dp(mode.equals("albums") ? 10 : 4));
    grid.setVerticalSpacing(dp(mode.equals("albums") ? 12 : 4));
    grid.setPadding(0, dp(12), 0, dp(12));
    grid.setClipToPadding(false);
    root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
    List<PhotoLibrary.Album> albums = PhotoLibrary.albums(photos);
    boolean grouped = mode.equals("albums");
    List<?> items = grouped ? albums : current;
    grid.setAdapter(
        new BaseAdapter() {
          @Override
          public int getCount() {
            return items.size();
          }

          @Override
          public Object getItem(int p) {
            return items.get(p);
          }

          @Override
          public long getItemId(int p) {
            return p;
          }

          @Override
          public View getView(int position, View recycled, ViewGroup parent) {
            PhotoLibrary.Album album = grouped ? (PhotoLibrary.Album) items.get(position) : null;
            PhotoLibrary.Photo photo =
                grouped ? album.photos().get(0) : (PhotoLibrary.Photo) items.get(position);
            LinearLayout card = Ui.column(GalleryActivity.this);
            card.setBackground(Ui.background(Ui.PANEL, 14, GalleryActivity.this));
            card.setClipToOutline(true);
            ImageView image = new ImageView(GalleryActivity.this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setContentDescription(grouped ? album.name() : photo.filename());
            int cellWidth =
                (getResources().getConfiguration().screenWidthDp - 32 - (columns() - 1) * 10)
                    / columns();
            card.addView(
                image,
                new LinearLayout.LayoutParams(-1, dp(Math.max(64, Math.min(200, cellWidth)))));
            images.thumbnail(photo.uri(), image);
            if (grouped) {
              TextView label = Ui.text(GalleryActivity.this, album.name(), 14, Ui.TEXT);
              label.setSingleLine(true);
              label.setEllipsize(TextUtils.TruncateAt.END);
              label.setPadding(dp(10), dp(10), dp(10), dp(3));
              card.addView(label);
              TextView number =
                  Ui.text(GalleryActivity.this, album.photos().size() + " fotos", 11, Ui.MUTED);
              number.setPadding(dp(10), 0, dp(10), dp(10));
              card.addView(number);
            }
            card.setOnClickListener(
                v -> {
                  if (grouped) {
                    albumId = album.id();
                    showCollection();
                  } else {
                    selectedUri = photo.uri().toString();
                    showPhoto();
                  }
                });
            card.setFocusable(true);
            return card;
          }
        });
  }

  private void showPhoto() {
    PhotoLibrary.Photo photo = selected();
    if (photo == null) {
      selectedUri = null;
      showCollection();
      return;
    }
    mode = "photo";
    header(photo.metadata().recipe.name);
    String kind = photo.kindLabel();
    if (photo.metadata().kind.equals("frame"))
      try {
        kind = FrameStyle.valueOf(photo.metadata().frame).title;
      } catch (IllegalArgumentException ignored) {
      }
    final String details =
        kind
            + "\n"
            + photo.width()
            + " × "
            + photo.height()
            + " px\n"
            + date(photo.added())
            + (photo.metadata().processing.isEmpty() ? "" : "\n" + photo.metadata().processing)
            + "\n\nPellizca para ampliar. Doble toque para acercar.";
    toolbar.addView(
        Ui.iconButton(
            this, "info", "Información de la foto", () -> Ui.info(this, "Fotografía", details)),
        new LinearLayout.LayoutParams(dp(48), dp(48)));
    photoBody = new FrameLayout(this);
    root.addView(photoBody, new LinearLayout.LayoutParams(-1, 0, 1));
    photoView = new ZoomPhotoView(this);
    ZoomPhotoView view = photoView;
    photoBody.addView(view);
    photoOptions = Ui.column(this);
    photoOptions.setGravity(Gravity.CENTER_VERTICAL);
    photoBody.addView(photoOptions);
    int token = request;
    images.load(
        photo.uri(),
        2200,
        new GalleryImages.Loaded() {
          public void ready(Bitmap bitmap) {
            if (request == token && !isDestroyed()) view.photo(bitmap);
          }

          public void failed() {
            if (request == token)
              setNotice("La foto ya no está disponible. Vuelve a abrir la galería.");
          }
        });
    LinearLayout actions = Ui.row(this);
    List<PhotoLibrary.Photo> sequence = currentPhotos();
    int index = 0;
    for (int i = 0; i < sequence.size(); i++)
      if (sequence.get(i).uri().equals(photo.uri())) index = i;
    TextView previous = Ui.iconButton(this, "back", "Foto anterior", () -> navigate(-1));
    previous.setEnabled(index > 0);
    previous.setAlpha(index > 0 ? 1 : .3f);
    actions.addView(previous, new LinearLayout.LayoutParams(dp(48), dp(48)));
    TextView frameButton =
        Ui.action(
            this,
            "Marco",
            "frame",
            true,
            () -> {
              frame = FrameStyle.INSTANT_WHITE;
              border = 1;
              caption = "";
              showDate = false;
              showEditor();
            });
    frameButton.setContentDescription("Añadir marco");
    LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(0, dp(52), 1);
    fp.setMargins(dp(6), 0, dp(6), 0);
    actions.addView(frameButton, fp);
    actions.addView(
        Ui.iconButton(this, "share", "Compartir foto", () -> share(photo.uri())),
        new LinearLayout.LayoutParams(dp(48), dp(48)));
    TextView next = Ui.iconButton(this, "next", "Foto siguiente", () -> navigate(1));
    next.setEnabled(index < sequence.size() - 1);
    next.setAlpha(next.isEnabled() ? 1 : .3f);
    actions.addView(next, new LinearLayout.LayoutParams(dp(48), dp(48)));
    photoOptions.addView(actions, Ui.match(64, this));
    layoutViewer();
  }

  private void layoutViewer() {
    boolean landscape =
        getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    FrameLayout.LayoutParams view = new FrameLayout.LayoutParams(-1, -1), controls;
    if (landscape) {
      view.rightMargin = dp(280);
      controls = new FrameLayout.LayoutParams(dp(264), -1, Gravity.RIGHT);
    } else {
      view.bottomMargin = dp(76);
      controls = new FrameLayout.LayoutParams(-1, dp(76), Gravity.BOTTOM);
    }
    photoView.setLayoutParams(view);
    photoOptions.setLayoutParams(controls);
  }

  private void navigate(int delta) {
    List<PhotoLibrary.Photo> current = currentPhotos();
    for (int i = 0; i < current.size(); i++)
      if (current.get(i).uri().toString().equals(selectedUri)) {
        int next = i + delta;
        if (next >= 0 && next < current.size()) {
          selectedUri = current.get(next).uri().toString();
          showPhoto();
        } else toast(delta < 0 ? "Esta es la primera foto." : "Esta es la última foto.");
        return;
      }
  }

  private void share(Uri uri) {
    Intent send =
        new Intent(Intent.ACTION_SEND)
            .setType(selected().mime())
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    send.setClipData(ClipData.newRawUri("Foto Luma", uri));
    try {
      startActivity(Intent.createChooser(send, "Compartir foto"));
    } catch (ActivityNotFoundException e) {
      toast("No hay una aplicación disponible para compartir.");
    }
  }

  private void showEditor() {
    PhotoLibrary.Photo photo = selected();
    if (photo == null) {
      showCollection();
      return;
    }
    mode = "editor";
    header("Marcos");
    setNotice("");
    editorBody = new FrameLayout(this);
    root.addView(editorBody, new LinearLayout.LayoutParams(-1, 0, 1));
    framePreview = new FramePreviewView(this);
    editorBody.addView(framePreview);
    editorOptions = new ScrollView(this);
    LinearLayout options = Ui.column(this);
    options.setPadding(dp(6), 0, dp(6), 0);
    editorOptions.addView(options);
    editorBody.addView(editorOptions);
    frameName = Ui.text(this, frame.title, 12, Ui.ACCENT);
    frameName.setPadding(dp(4), 0, 0, dp(4));
    options.addView(frameName);
    HorizontalScrollView scroll = new HorizontalScrollView(this);
    scroll.setHorizontalScrollBarEnabled(false);
    LinearLayout styles = Ui.row(this);
    scroll.addView(styles);
    options.addView(scroll, Ui.match(62, this));
    for (FrameStyle style : FrameStyle.values()) {
      FrameChoice chip = new FrameChoice(this, style);
      chip.setSelected(style == frame);
      chip.setTag("frame-" + style.name());
      chip.setOnClickListener(
          v -> {
            frame = style;
            for (int i = 0; i < styles.getChildCount(); i++)
              styles.getChildAt(i).setSelected(styles.getChildAt(i) == chip);
            frameName.setText(style.title);
            scroll.smoothScrollTo(
                Math.max(0, chip.getLeft() - (scroll.getWidth() - chip.getWidth()) / 2), 0);
            refreshFrame();
          });
      LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(68), dp(60));
      cp.rightMargin = dp(6);
      styles.addView(chip, cp);
    }
    scroll.post(
        () -> {
          for (int i = 0; i < styles.getChildCount(); i++) {
            View selected = styles.getChildAt(i);
            if (selected.isSelected())
              scroll.scrollTo(
                  Math.max(0, selected.getLeft() - (scroll.getWidth() - selected.getWidth()) / 2),
                  0);
          }
        });
    TextView amountLabel = Ui.text(this, "Ancho · " + Math.round(border * 100) + "%", 12, Ui.TEXT);
    LinearLayout widthRow = Ui.row(this);
    widthRow.addView(amountLabel, new LinearLayout.LayoutParams(dp(88), -2));
    SeekBar amount = new SeekBar(this);
    amount.setMax(100);
    amount.setProgress(Math.round(border * 100) - 50);
    amount.setContentDescription("Ancho del marco");
    amount.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {}

          public void onProgressChanged(SeekBar s, int value, boolean user) {
            border = (value + 50) / 100f;
            amountLabel.setText("Ancho · " + (value + 50) + "%");
            refreshFrame();
          }
        });
    Ui.weight(widthRow, amount);
    options.addView(widthRow, Ui.match(44, this));
    captionField = new EditText(this);
    captionField.setTextColor(Ui.TEXT);
    captionField.setHintTextColor(Ui.MUTED);
    captionField.setTextSize(14);
    captionField.setSingleLine(true);
    captionField.setFilters(new InputFilter[] {new InputFilter.LengthFilter(64)});
    captionField.setHint("Escribe algo…");
    captionField.setText(caption);
    captionField.setBackground(Ui.background(Ui.PANEL, 10, this));
    captionField.setPadding(dp(12), dp(10), dp(12), dp(10));
    LinearLayout captionRow = Ui.row(this);
    captionRow.addView(captionField, new LinearLayout.LayoutParams(0, dp(48), 1));
    options.addView(captionRow, Ui.match(48, this));
    captionField.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

          public void onTextChanged(CharSequence s, int start, int before, int count) {
            caption = s.toString();
            refreshFrame();
          }

          public void afterTextChanged(Editable text) {}
        });
    dateSwitch = new Switch(this);
    dateSwitch.setText("Fecha");
    dateSwitch.setTextColor(Ui.TEXT);
    dateSwitch.setChecked(showDate);
    dateSwitch.setOnCheckedChangeListener(
        (button, checked) -> {
          showDate = checked;
          refreshFrame();
        });
    captionRow.addView(dateSwitch, new LinearLayout.LayoutParams(dp(90), dp(48)));
    saveButton = Ui.action(this, "Guardar copia", "frame", true, this::saveFrame);
    LinearLayout.LayoutParams p = Ui.match(54, this);
    p.setMargins(0, dp(8), 0, dp(8));
    root.addView(saveButton, p);
    layoutEditor();
    refreshFrame();
    int token = request;
    saveButton.setEnabled(false);
    images.load(
        photo.uri(),
        1800,
        new GalleryImages.Loaded() {
          public void ready(Bitmap bitmap) {
            if (request == token && !isDestroyed()) {
              framePreview.photo(bitmap);
              saveButton.setEnabled(true);
            }
          }

          public void failed() {
            if (request == token) {
              saveButton.setEnabled(false);
              setNotice("No se pudo leer la foto. El original se conserva.");
            }
          }
        });
  }

  private void layoutEditor() {
    boolean landscape =
        getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    FrameLayout.LayoutParams preview = new FrameLayout.LayoutParams(-1, -1), options;
    if (landscape) {
      preview.rightMargin = dp(276);
      options = new FrameLayout.LayoutParams(dp(260), -1, Gravity.RIGHT);
    } else {
      preview.bottomMargin = dp(184);
      options = new FrameLayout.LayoutParams(-1, dp(184), Gravity.BOTTOM);
    }
    framePreview.setLayoutParams(preview);
    editorOptions.setLayoutParams(options);
  }

  private void refreshFrame() {
    if (framePreview == null) return;
    if (captionField != null) {
      captionField.setEnabled(frame.instant());
      captionField.setVisibility(frame.instant() ? View.VISIBLE : View.GONE);
    }
    if (dateSwitch != null) {
      dateSwitch.setEnabled(frame.instant());
      dateSwitch.setVisibility(frame.instant() ? View.VISIBLE : View.GONE);
    }
    PhotoLibrary.Photo photo = selected();
    long time =
        photo == null
            ? System.currentTimeMillis()
            : photo.metadata().capturedAt > 0 ? photo.metadata().capturedAt : photo.added();
    framePreview.options(frame, border, caption, showDate && frame.instant() ? date(time) : "");
  }

  private void saveFrame() {
    if (saving) return;
    PhotoLibrary.Photo photo = selected();
    if (photo == null) return;
    saving = true;
    saveButton.setEnabled(false);
    enableControls(editorOptions, false);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    setNotice("Guardando copia…");
    ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
        .hideSoftInputFromWindow(root.getWindowToken(), 0);
    FrameStyle chosen = frame;
    float amount = border;
    String text = caption;
    long time = photo.metadata().capturedAt > 0 ? photo.metadata().capturedAt : photo.added();
    String stamp = showDate && chosen.instant() ? date(time) : "";
    worker.execute(
        () -> {
          try {
            PhotoLibrary.Photo saved =
                new FrameExporter(this)
                    .export(
                        photo,
                        chosen,
                        amount,
                        text,
                        stamp,
                        message ->
                            main.post(
                                () -> {
                                  if (!isDestroyed()) setNotice(message);
                                }));
            main.post(
                () -> {
                  if (isDestroyed()) return;
                  saving = false;
                  getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                  List<PhotoLibrary.Photo> updated = new ArrayList<>(photos);
                  updated.add(0, saved);
                  photos = updated;
                  selectedUri = saved.uri().toString();
                  showPhoto();
                  toast("Copia guardada");
                });
          } catch (Exception e) {
            main.post(
                () -> {
                  if (isDestroyed()) return;
                  saving = false;
                  getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                  enableControls(editorOptions, true);
                  refreshFrame();
                  saveButton.setEnabled(true);
                  setNotice("No se pudo guardar: " + e.getMessage());
                });
          }
        });
  }

  private String date(long millis) {
    return new SimpleDateFormat("dd MMM yyyy", new Locale("es")).format(new Date(millis));
  }

  private void enableControls(View view, boolean enabled) {
    view.setEnabled(enabled);
    if (view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) view;
      for (int i = 0; i < group.getChildCount(); i++) enableControls(group.getChildAt(i), enabled);
    }
  }
}
