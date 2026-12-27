package app.organicmaps.car.screens;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.List;

/// Volt: the driver's vehicles and battery level for the car screens. The app sets the source, which reads and writes
/// the phone's own garage and level: both screens always show the same thing.
public final class VoltCarVehicle
{
  public record Item(@NonNull String id, @NonNull String name, boolean selected)
  {
  }

  /// @param percent the last known level, null without any.
  /// @param stateText where the level comes from and its age, in the phone's words.
  /// @param measured a live value from the car or the simulator, which a typed level would not replace.
  public record Battery(@Nullable Integer percent, @NonNull String stateText, boolean measured)
  {
  }

  public interface Source
  {
    @NonNull
    List<Item> vehicles();

    /// @return false when the vehicle cannot change now, such as during guidance.
    boolean select(@NonNull String id);

    /// Whether the selected vehicle runs on a battery to charge. Without any vehicle, whether a level is known.
    boolean hasBattery();

    /// Whether the selected vehicle needs fuel; a plug-in hybrid has both.
    boolean burnsFuel();

    @NonNull
    Battery battery();

    /// The fuel left and what the route burns, in the phone's words: two lines at most, empty when nothing is known.
    @NonNull
    List<String> fuelLines();

    /// Records a level read on the dashboard, as typed by the driver.
    void enterLevel(int percent);
  }

  @Nullable
  private static volatile Source sSource;

  private VoltCarVehicle() {}

  public static void set(@Nullable Source source)
  {
    sSource = source;
  }

  /// Whether battery levels and charging mean anything for the driver.
  static boolean hasBattery()
  {
    final Source source = sSource;
    return source == null || source.hasBattery();
  }

  static boolean burnsFuel()
  {
    final Source source = sSource;
    return source != null && source.burnsFuel();
  }

  /// False until the driver has said what the car runs on: neither a battery nor a tank is then assumed.
  static boolean isChosen()
  {
    final Source source = sSource;
    return source == null || source.vehicles().stream().anyMatch(Item::selected);
  }

  @Nullable
  static Source get()
  {
    return sSource;
  }
}
