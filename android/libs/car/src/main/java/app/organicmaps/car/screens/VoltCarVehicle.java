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

    @NonNull
    Battery battery();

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

  @Nullable
  static Source get()
  {
    return sSource;
  }
}
