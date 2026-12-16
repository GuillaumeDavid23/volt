package app.organicmaps.sdk.search;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * VoltNav: offline Places packs (shops and services from Overture Maps and SIRENE) merged into the native
 * search results by the core (libs/search/volt). Each pack is described by fields separated by U+001F:
 * region, places count, generation date, attribution, file path.
 */
public final class PlacesPacks
{
  public static final String FIELD_SEPARATOR = "\u001f";

  private PlacesPacks() {}

  /** Loads every *.sqlite pack of the directory; a pack of an already loaded region replaces it. */
  public static native int nativeLoadDirectory(@NonNull String dir);

  public static native void nativeClear();

  @NonNull
  public static native String[] nativeGetPacks();

  /** Description of a pack file, or null if it is not a readable pack of a supported schema. */
  @Nullable
  public static native String nativeInspect(@NonNull String path);
}
