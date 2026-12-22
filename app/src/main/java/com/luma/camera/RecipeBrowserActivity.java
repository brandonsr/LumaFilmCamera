package com.luma.camera;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

/** Original publisher pages remain visible, with author attribution and their images. */
public final class RecipeBrowserActivity extends androidx.activity.ComponentActivity {
  private WebView web;
  private TextView status, importButton;
  private ProgressBar progress;
  private String readerScript;
  private TextView sourceTitle;
  private boolean pageFailed;

  private static boolean allowed(String url) {
    return RecipeSource.allowed(url);
  }

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    getOnBackPressedDispatcher()
        .addCallback(
            this,
            new androidx.activity.OnBackPressedCallback(true) {
              @Override
              public void handleOnBackPressed() {
                if (web != null && web.canGoBack()) web.goBack();
                else finish();
              }
            });
    LinearLayout root = Ui.column(this);
    root.setBackgroundColor(Ui.BG);
    root.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          v.setPadding(
              Ui.dp(this, 12),
              insets.getSystemWindowInsetTop(),
              Ui.dp(this, 12),
              insets.getSystemWindowInsetBottom());
          return insets;
        });
    LinearLayout header = Ui.row(this);
    header.addView(
        Ui.iconButton(this, "back", "Volver", this::finish),
        new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
    sourceTitle =
        Ui.text(this, "  " + RecipeSource.name(getIntent().getStringExtra("url")), 16, Ui.ACCENT);
    Ui.weight(header, sourceTitle);
    root.addView(header, Ui.match(60, this));
    status = Ui.text(this, "", 12, Ui.MUTED);
    status.setVisibility(View.GONE);
    root.addView(status, Ui.match(36, this));
    progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    progress.setMax(100);
    root.addView(progress, Ui.match(3, this));
    web = new WebView(this);
    root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
    web.getSettings().setJavaScriptEnabled(true);
    web.getSettings().setDomStorageEnabled(true);
    web.getSettings().setAllowFileAccess(false);
    web.getSettings().setAllowContentAccess(false);
    web.getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    web.getSettings().setSupportMultipleWindows(false);
    CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);
    web.setWebChromeClient(
        new WebChromeClient() {
          @Override
          public void onProgressChanged(WebView view, int p) {
            progress.setProgress(p);
            progress.setVisibility(p == 100 ? View.GONE : View.VISIBLE);
          }
        });
    web.setWebViewClient(
        new WebViewClient() {
          @Override
          public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            // Verification widgets and embedded media stay sandboxed in their frames.
            if (!req.isForMainFrame()) return false;
            if (allowed(req.getUrl().toString())) return false;
            if (req.isForMainFrame() && "https".equals(req.getUrl().getScheme())) {
              try {
                startActivity(new Intent(Intent.ACTION_VIEW, req.getUrl()));
              } catch (ActivityNotFoundException e) {
                status.setVisibility(View.VISIBLE);
                status.setText("No hay navegador externo disponible.");
              }
            }
            return true;
          }

          @Override
          public void onPageStarted(WebView view, String url, Bitmap icon) {
            pageFailed = false;
            importButton.setEnabled(false);
          }

          @Override
          public void onPageFinished(WebView view, String url) {
            if (!pageFailed) status.setVisibility(View.GONE);
            sourceTitle.setText("  " + RecipeSource.name(url));
            importButton.setEnabled(allowed(url) && !pageFailed);
          }

          @Override
          public void onReceivedHttpError(
              WebView view, WebResourceRequest req, WebResourceResponse response) {
            if (!req.isForMainFrame()) return;
            pageFailed = true;
            status.setVisibility(View.VISIBLE);
            status.setText(
                "La web respondió HTTP "
                    + response.getStatusCode()
                    + " · recarga o prueba otra receta");
            importButton.setEnabled(false);
          }

          @Override
          public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError e) {
            if (req.isForMainFrame()) {
              pageFailed = true;
              status.setVisibility(View.VISIBLE);
              status.setText("Sin conexión · toca recargar");
              importButton.setEnabled(false);
            }
          }
        });
    LinearLayout actions = Ui.row(this);
    actions.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
    actions.addView(
        Ui.iconButton(this, "reload", "Recargar página", () -> web.reload()),
        new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
    importButton = Ui.action(this, "Importar", "plus", true, this::importPage);
    Ui.weight(actions, importButton);
    root.addView(actions);
    actions.addView(
        Ui.iconButton(
            this,
            "info",
            "Acerca de la importación",
            () ->
                Ui.info(
                    this,
                    "Importar una receta",
                    "Importa los ajustes desde el artículo original. La emulación es editable: DR,"
                        + " nitidez, reducción de ruido y otros ajustes del sensor Fuji no se"
                        + " reproducen.")),
        new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
    setContentView(root);
    try (java.io.InputStream script = getAssets().open("recipe-page.js")) {
      readerScript =
          new java.io.BufferedReader(new java.io.InputStreamReader(script, StandardCharsets.UTF_8))
              .lines()
              .collect(java.util.stream.Collectors.joining("\n"));
    } catch (java.io.IOException e) {
      throw new IllegalStateException(e);
    }
    String url = getIntent().getStringExtra("url");
    web.loadUrl(allowed(url == null ? "" : url) ? url : "https://fujixweekly.com/recipes/");
  }

  private void importPage() {
    if (!allowed(web.getUrl())) return;
    importButton.setEnabled(false);
    // Read DOM only on explicit tap. No JS bridge and no remote code injection.
    web.evaluateJavascript(
        readerScript,
        value -> {
          importButton.setEnabled(true);
          try {
            String decoded = (String) new JSONTokener(value).nextValue();
            JSONObject page = new JSONObject(decoded);
            if (!allowed(page.getString("url"))) throw new JSONException("Origen no permitido");
            if (page.optBoolean("blocked")) {
              status.setVisibility(View.VISIBLE);
              status.setText("Completa la verificación de la web y vuelve a importar.");
              return;
            }
            String text = page.getString("text");
            if (!RecipeParser.isRecipe(text)) {
              new AlertDialog.Builder(this)
                  .setMessage(
                      "Abre la ficha o el artículo completo de una receta y espera a que aparezcan"
                          + " sus ajustes. Después vuelve a importar. Si la web pide una"
                          + " verificación, complétala en la página.")
                  .setPositiveButton("Entendido", null)
                  .show();
              return;
            }
            Recipe recipe =
                RecipeParser.parse(
                    page.getString("title"), text, page.getString("url"), page.optString("image"));
            setResult(RESULT_OK, new Intent().putExtra("recipe", recipe.toJson().toString()));
            finish();
          } catch (Exception e) {
            status.setVisibility(View.VISIBLE);
            status.setText("No se pudo leer la receta. Prueba otro artículo.");
          }
        });
  }

  @Override
  protected void onDestroy() {
    if (web != null) {
      web.stopLoading();
      web.destroy();
    }
    super.onDestroy();
  }
}
