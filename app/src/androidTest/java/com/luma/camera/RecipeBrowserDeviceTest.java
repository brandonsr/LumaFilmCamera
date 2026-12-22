package com.luma.camera;

import static org.junit.Assert.*;

import android.app.*;
import android.content.*;
import android.os.SystemClock;
import android.webkit.WebView;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import org.json.*;
import org.junit.Test;

/** Exercises the exact bundled DOM reader in Android WebView; no imported user data persists. */
public class RecipeBrowserDeviceTest {
  private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  private final Context context = instrumentation.getTargetContext();

  private Object field(Object o, String name) throws Exception {
    Field f = o.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(o);
  }

  private String script() throws Exception {
    try (InputStream in = context.getAssets().open("recipe-page.js");
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      byte[] b = new byte[8192];
      int n;
      while ((n = in.read(b)) != -1) out.write(b, 0, n);
      return out.toString(StandardCharsets.UTF_8.name());
    }
  }

  private JSONObject read(WebView web, String script) throws Exception {
    BlockingQueue<String> result = new LinkedBlockingQueue<>();
    instrumentation.runOnMainSync(() -> web.evaluateJavascript(script, result::add));
    String value = result.poll(8, TimeUnit.SECONDS);
    assertNotNull("WebView reader callback", value);
    return new JSONObject((String) new JSONTokener(value).nextValue());
  }

  @Test
  public void readsParagraphsStructuredOverlayAndStyleLabelsAndDetectsVerification()
      throws Exception {
    Activity activity =
        instrumentation.startActivitySync(
            new Intent(context, RecipeBrowserActivity.class)
                .putExtra("url", "https://fujirecipes.co/recipes")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      WebView web = (WebView) field(activity, "web");
      String script = script();
      instrumentation.runOnMainSync(
          () -> {
            web.stopLoading();
            web.getSettings().setBlockNetworkLoads(true);
          });
      String[] bodies = {
        "<h1>FUJI X WEEKLY</h1><article><h1 class='entry-title'>Weekly fixture</h1><div"
            + " class='entry-content'><p>Film Simulation: Classic Chrome<br>Highlight:"
            + " -1.5<br>Shadow: +0.5<br>White Balance: Daylight, +4 Red &amp; -5 Blue<br>ISO: Auto,"
            + " up to ISO 6400</p></div></article>",
        "<h1>Catalogue (must not become the recipe name)</h1><div id='detail'><h2>Overlay"
            + " fixture</h2><img id='detail-main-img'"
            + " src='https://images.fujirecipes.co/test.jpg'><div class='setting-row'><span"
            + " class='k'>Film Simulation</span><span class='v'>Classic Chrome</span></div><div"
            + " class='setting-row'><span class='k'>Highlight Tone</span><span"
            + " class='v'>-1</span></div><div class='setting-row'><span class='k'>Shadow"
            + " Tone</span><span class='v'>-1</span></div><div class='setting-row'><span"
            + " class='k'>WB Shift</span><span class='v'>R +3 / B +2</span></div></div>",
        "<main><h1>Style fixture</h1><div><p>Film Simulation</p><p>Classic"
            + " Chrome</p></div><div><p>Highlight</p><p>-1.0</p></div><div><p>Shadow</p><p>-1.0</p></div><div><p>WB"
            + " Shift Red</p><p>-3</p></div><div><p>WB Shift Blue</p><p>-2</p></div></main>"
      };
      for (int i = 0; i < bodies.length; i++) {
        final String body = bodies[i];
        final String baseUrl =
            "https://fujirecipes.co/recipes/fixture?case="
                + i
                + "&run="
                + java.util.UUID.randomUUID();
        CountDownLatch loaded = new CountDownLatch(1);
        instrumentation.runOnMainSync(
            () -> {
              web.stopLoading();
              web.setWebViewClient(
                  new android.webkit.WebViewClient() {
                    public void onPageFinished(WebView w, String u) {
                      if (baseUrl.equals(u)) loaded.countDown();
                    }
                  });
              web.loadDataWithBaseURL(
                  baseUrl,
                  "<html><head><meta charset='utf-8'></head><body>" + body + "</body></html>",
                  "text/html",
                  "UTF-8",
                  null);
            });
        assertTrue(loaded.await(10, TimeUnit.SECONDS));
        JSONObject page = read(web, script);
        assertTrue(page.toString(), RecipeParser.isRecipe(page.getString("text")));
        Recipe r =
            RecipeParser.parse(
                page.getString("title"),
                page.getString("text"),
                page.getString("url"),
                page.optString("image"));
        if (i == 0) {
          assertEquals("Weekly fixture", r.name);
          assertEquals(-1.5, r.highlights, 0);
          assertEquals(.5, r.shadows, 0);
          assertEquals(6400, r.iso.maximum());
        }
        if (i == 1) {
          assertEquals("Overlay fixture", r.name);
          assertTrue(r.imageUrl.endsWith("/test.jpg"));
          assertEquals(3, r.red);
          assertEquals(2, r.blue);
        }
        if (i == 2) {
          assertEquals(-3, r.red);
          assertEquals(-2, r.blue);
        }
      }
      instrumentation.runOnMainSync(
          () ->
              web.loadDataWithBaseURL(
                  "https://fujixweekly.com/",
                  "<title>Checking your browser</title><h1>Confirm you are human</h1>",
                  "text/html",
                  "UTF-8",
                  null));
      SystemClock.sleep(300);
      assertTrue(read(web, script).getBoolean("blocked"));
    } finally {
      instrumentation.runOnMainSync(activity::finish);
    }
  }

  @Test
  public void livePublisherPagesReadOrReportExplicitVerification() throws Exception {
    Activity activity =
        instrumentation.startActivitySync(
            new Intent(context, RecipeBrowserActivity.class)
                .putExtra(
                    "url", "https://www.fujistyleapp.com/fujifilm-recipes/summer-drift-1ef67540/")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      WebView web = (WebView) field(activity, "web");
      String script = script();
      String[] urls = {
        "https://www.fujistyleapp.com/fujifilm-recipes/summer-drift-1ef67540/",
        "https://fujirecipes.co/recipes/snowy-alpine-chrome-01a7697d",
        "https://fujixweekly.com/2023/10/24/kodak-gold-200-fujifilm-x-t5-x-trans-v-film-simulation-recipe/"
      };
      int readable = 0;
      for (String url : urls) {
        instrumentation.runOnMainSync(() -> web.loadUrl(url));
        JSONObject page = null;
        long deadline = SystemClock.elapsedRealtime() + 20000;
        while (SystemClock.elapsedRealtime() < deadline) {
          SystemClock.sleep(500);
          try {
            page = read(web, script);
            boolean currentPage =
                page.optString("url").replaceAll("/+$", "").equals(url.replaceAll("/+$", ""));
            if (currentPage
                && (page.optBoolean("blocked") || RecipeParser.isRecipe(page.optString("text"))))
              break;
          } catch (Exception ignored) {
          }
        }
        assertNotNull(page);
        android.os.Bundle status = new android.os.Bundle();
        if (page.optBoolean("blocked")) {
          status.putString("stream", "\nPublisher requires human verification: " + url + "\n");
        } else {
          assertTrue(url + " " + page.toString(), RecipeParser.isRecipe(page.optString("text")));
          Recipe r =
              RecipeParser.parse(
                  page.getString("title"),
                  page.getString("text"),
                  page.getString("url"),
                  page.optString("image"));
          assertFalse(r.imageUrl.isBlank());
          if (url.contains("kodak-gold-200")) assertTrue(r.name, r.name.contains("Kodak Gold 200"));
          if (url.contains("summer-drift")) assertEquals("Summer Drift", r.name);
          if (url.contains("snowy-alpine")) assertEquals("Snowy Alpine Chrome", r.name);
          assertTrue(RecipeSource.allowed(r.sourceUrl));
          readable++;
          status.putString(
              "stream",
              "\nLive recipe read: "
                  + r.name
                  + " / "
                  + r.simulation
                  + " H="
                  + r.highlights
                  + " S="
                  + r.shadows
                  + " R="
                  + r.red
                  + " B="
                  + r.blue
                  + "\n");
        }
        instrumentation.sendStatus(0, status);
      }
      assertTrue("At least one live source must be accessible on this network", readable > 0);
    } finally {
      instrumentation.runOnMainSync(activity::finish);
    }
  }
}
