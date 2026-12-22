package app.organicmaps.sdk.search;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * VoltNav: offline Places packs (shops and services from Overture Maps and SIRENE) and address packs (Base
 * Adresse Nationale) merged into the native search results by the core (libs/search/volt). Each pack is
 * described by fields separated by U+001F: region, places or addresses count, date (generation date of a
 * Places pack, source batch date of an address pack), attribution, file path, kind ("places", "places-osm",
 * "addresses" or "places-index", the national index of communes).
 */
public final class PlacesPacks
{
  public static final String FIELD_SEPARATOR = "\u001f";

  private PlacesPacks() {}

  /** Loads every *.sqlite pack of the directory; a pack of an already loaded region and kind replaces it. */
  public static native int nativeLoadDirectory(@NonNull String dir);

  public static native void nativeClear();

  /** Loads only the national index of the communes (places-index), used even when the Places packs are off. */
  public static native boolean nativeLoadNationalIndex(@NonNull String path);

  @NonNull
  public static native String[] nativeGetPacks();

  /** Description of a pack file, or null if it is not a readable pack of a supported schema. */
  @Nullable
  public static native String nativeInspect(@NonNull String path);

  /**
   * Towns of the national index whose whole name ends the query, the longest name first, then the most populated,
   * at most {@code max}: name, département, latitude, longitude, separated by {@link #FIELD_SEPARATOR}.
   */
  @NonNull
  public static native String[] nativeAreasEndingQuery(@NonNull String query, int max);
}
