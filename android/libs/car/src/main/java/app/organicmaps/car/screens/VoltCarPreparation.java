package app.organicmaps.car.screens;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.List;

/// Volt: where the phone's preparation of an electric trip stands, for the car's Start button. The router has a route
/// long before its charging stops are known: without this the car could leave on it. The app sets the source.
public final class VoltCarPreparation
{
  /// @param generation identifies the result Start would launch, 0 while there is none.
  /// @param asksLevel nothing can be planned until the driver gives the battery level.
  /// @param warning Start is allowed, but the destination is not known to be within reach.
  /// @param text the state in a few words, null when there is nothing to say.
  public record State(int generation, boolean canStart, boolean asksLevel, boolean warning, @Nullable String text)
  {
    static final State NOTHING_TO_CHECK = new State(0, true, false, false, null);
  }

  /// One proposed route, in the phone's words.
  /// @param generation with variant, tells which route of which preparation this is.
  /// @param road what sets it apart: tag, toll, cost.
  /// @param energy charges and arrival level, or why it is not a safe choice; null without a battery to follow.
  /// @param warning it does not keep the driver's reserve.
  public record Route(int generation, int variant, @NonNull String title, @NonNull String road, @Nullable String energy,
                      boolean shown, boolean warning)
  {
  }

  /// A planned charge: its charger, then its distance, levels and time.
  public record Stop(@NonNull String name, @NonNull String detail)
  {
  }

  /// @param routes empty when there is only one.
  public record Trip(@NonNull List<Route> routes, @NonNull List<Stop> stops)
  {
    public boolean isEmpty()
    {
      return routes.isEmpty() && stops.isEmpty();
    }
  }

  public interface Source
  {
    @NonNull
    State state();

    /// The routes and charges behind the state, null while they are being prepared.
    @Nullable
    Trip trip();

    /// Shows another route, as a tap on the phone does. @return false when the trip changed since it was listed.
    boolean choose(@NonNull Route route);

    /// Whether a start the driver asked for is kept until the car's position is known.
    boolean waitsForPosition();

    /// The driver starts a trip shown with a warning: a resumed one that never got ready may leave then.
    default void onStartAnyway() {}

    /// The driver left the trip in the car: an interrupted one ends there, else it would come back each time.
    void onPlanningClosed();

    /// The listener runs on the main thread, after each change of the state.
    void addListener(@NonNull Runnable listener);

    void removeListener(@NonNull Runnable listener);
  }

  @Nullable
  private static volatile Source sSource;

  private VoltCarPreparation() {}

  public static void set(@Nullable Source source)
  {
    sSource = source;
  }

  @Nullable
  static Source get()
  {
    return sSource;
  }

  @NonNull
  static State state()
  {
    final Source source = sSource;
    return source == null ? State.NOTHING_TO_CHECK : source.state();
  }

  static boolean hasDetails()
  {
    final Source source = sSource;
    final Trip trip = source == null ? null : source.trip();
    return trip != null && !trip.isEmpty();
  }
}
