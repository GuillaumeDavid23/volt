package app.organicmaps.car.screens;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.List;

/// VoltNav's own things to avoid (small roads, Paris, big cities), in the phone's words. The app sets the source.
public final class VoltCarAvoids
{
  /// @param id what the app calls it.
  public record Item(@NonNull String id, @NonNull String title, boolean on)
  {
  }

  public interface Source
  {
    @NonNull
    List<Item> items();

    /// Takes effect at the next route: the screen's caller asks for it.
    void set(@NonNull String id, boolean on);
  }

  @Nullable
  private static volatile Source sSource;

  private VoltCarAvoids() {}

  public static void set(@Nullable Source source)
  {
    sSource = source;
  }

  @Nullable
  public static Source get()
  {
    return sSource;
  }
}
