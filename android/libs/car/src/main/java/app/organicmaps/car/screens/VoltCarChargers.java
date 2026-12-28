package app.organicmaps.car.screens;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import app.organicmaps.sdk.search.SearchResult;

/// The driver's choice to hide the slow chargers, applied to the car's lists. The app sets the source: the rule is the
/// phone's.
public final class VoltCarChargers
{
  public interface Source
  {
    /// @return the results to show, the same objects in the same order.
    @NonNull
    SearchResult[] visible(@NonNull SearchResult[] results);

    /// @return why this slow charger is shown although they are hidden, or null.
    @Nullable
    String slowNote(@NonNull SearchResult result);
  }

  @Nullable
  private static volatile Source sSource;

  private VoltCarChargers() {}

  public static void set(@Nullable Source source)
  {
    sSource = source;
  }

  @NonNull
  public static SearchResult[] visible(@NonNull SearchResult[] results)
  {
    final Source source = sSource;
    return source == null ? results : source.visible(results);
  }

  @Nullable
  public static String slowNote(@NonNull SearchResult result)
  {
    final Source source = sSource;
    return source == null ? null : source.slowNote(result);
  }
}
