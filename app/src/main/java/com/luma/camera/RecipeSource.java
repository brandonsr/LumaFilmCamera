package com.luma.camera;

import java.net.URI;
import java.util.*;

final class RecipeSource {
  private static final Set<String> HOSTS =
      Set.of(
          "fujixweekly.com",
          "www.fujixweekly.com",
          "community.fujixweekly.com",
          "fujirecipes.co",
          "www.fujirecipes.co",
          "www.fujistyleapp.com",
          "fujistyleapp.com");

  static boolean allowed(String url) {
    try {
      URI uri = URI.create(url);
      return "https".equalsIgnoreCase(uri.getScheme())
          && uri.getHost() != null
          && HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT))
          && uri.getUserInfo() == null
          && (uri.getPort() == -1 || uri.getPort() == 443);
    } catch (Exception e) {
      return false;
    }
  }

  static String name(String url) {
    if (!allowed(url)) return "RECETAS";
    String host = URI.create(url).getHost().toLowerCase(Locale.ROOT);
    return host.endsWith("fujirecipes.co")
        ? "FUJI RECIPES"
        : host.endsWith("fujistyleapp.com") ? "FUJISTYLE" : "FUJI X WEEKLY";
  }
}
