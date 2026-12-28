package app.organicmaps.maplayer;

import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.maplayer.Mode;
import java.util.ArrayList;
import java.util.List;

public class LayersUtils
{
  public static List<Mode> getAvailableLayers()
  {
    List<Mode> availableLayers = new ArrayList<>();
    // VoltNav: a car app, without the outdoors style, the metro nor the hiking and cycling routes (VoltCarOnly).
    // Volt: no contour lines without terrain files from our own server (VoltTerrain).
    if (fr.hexoria.volt.app.data.VoltTerrain.offered())
      availableLayers.add(Mode.ISOLINES);
    // The Satellite toggle is a quick on/off for an already-configured source; configuration lives in
    // Settings, so only offer the button once a server URL is set.
    if (!Framework.nativeGetBackgroundTilesUrl().isEmpty())
      availableLayers.add(Mode.SATELLITE);
    return availableLayers;
  }

  public static boolean hasLayers()
  {
    return !getAvailableLayers().isEmpty();
  }
}
