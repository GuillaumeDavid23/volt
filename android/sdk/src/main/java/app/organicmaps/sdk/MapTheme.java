package app.organicmaps.sdk;

import androidx.annotation.NonNull;

/**
 * Volt: colours of the map, independent of the {@link MapStyle} and of its light and dark appearances. The choice is
 * kept in the native settings. Use on the main thread after framework initialization.
 */
public enum MapTheme
{
  // The order of the native enum.
  Clarte,
  Graphite,
  Nature;

  @NonNull
  public static MapTheme get()
  {
    return values()[nativeGet()];
  }

  /**
   * Applies and saves the theme.
   * @param isRenderingActive false when no map is drawn now: the next renderer takes the theme, as in
   *                          {@link MapStyle#mark}.
   */
  public static void set(@NonNull MapTheme theme, boolean isRenderingActive)
  {
    nativeSet(theme.ordinal(), isRenderingActive);
  }

  private static native void nativeSet(int theme, boolean isRenderingActive);

  private static native int nativeGet();
}
