package app.organicmaps.car.screens;

import android.os.SystemClock;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.AppManager;
import androidx.car.app.CarContext;
import androidx.car.app.model.Alert;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.CarText;
import androidx.core.graphics.drawable.IconCompat;
import app.organicmaps.car.R;
import app.organicmaps.car.util.VoltCarIcons;
import fr.hexoria.volt.ev.radar.SpeedAssistBoard;
import fr.hexoria.volt.ev.radar.SpeedAssistState;
import java.util.Locale;

/// Danger zones on the Android Auto navigation screen (France only, never a camera position): an alert when a
/// zone starts, and the remaining length next to the arrival time while crossing it. State comes from the phone's
/// speed assistant through [SpeedAssistBoard]; voice is already spoken by the phone.
final class VoltCarSpeedAssist
{
  private static final int ALERT_ID = 0x7a0e;
  private static final long ALERT_DURATION_MS = 8_000;
  private static final double METERS_PER_KM = 1000.0;

  private int mShownEntries = SpeedAssistBoard.getZoneEntries();

  /// Shows the entry alert once per zone. Call on every trip update.
  void maybeAlert(@NonNull CarContext context)
  {
    final SpeedAssistState state = SpeedAssistBoard.current(SystemClock.elapsedRealtime());
    final int entries = SpeedAssistBoard.getZoneEntries();
    if (entries == mShownEntries)
      return;
    mShownEntries = entries;
    if (state.getZone() == null)
      return;
    final String length = distance(state.getZone().getLengthM());
    final Alert alert =
        new Alert.Builder(ALERT_ID, CarText.create(context.getString(R.string.volt_car_danger_zone)), ALERT_DURATION_MS)
            .setSubtitle(CarText.create(context.getString(R.string.volt_car_danger_zone_length, length)))
            .setIcon(new CarIcon.Builder(IconCompat.createWithResource(context, R.drawable.ic_volt_warning))
                         .setTint(CarColor.YELLOW)
                         .build())
            .build();
    context.getCarService(AppManager.class).showAlert(alert);
  }

  /// @return the text shown next to the arrival time while crossing a zone, or null outside zones.
  @Nullable
  static VoltCarTripLine tripLine(@NonNull CarContext context)
  {
    final SpeedAssistState state = SpeedAssistBoard.current(SystemClock.elapsedRealtime());
    final Double remaining = state.getZoneRemainingM();
    if (remaining == null)
      return null;
    final String d = distance(remaining);
    return VoltCarTripLine.of(VoltCarIcons.tinted(context, R.drawable.ic_volt_warning, CarColor.YELLOW),
                              CarColor.YELLOW, context.getString(R.string.volt_car_danger_zone_remaining, d),
                              context.getString(R.string.volt_car_danger_zone));
  }

  // Zones exist only in France: metric units.
  @NonNull
  private static String distance(double meters)
  {
    if (meters >= METERS_PER_KM)
    {
      final String km = String.format(Locale.getDefault(), "%.1f", meters / METERS_PER_KM);
      return km.replaceAll("[.,]0$", "") + " km";
    }
    return Math.max(50, Math.round(meters / 50.0) * 50) + " m";
  }
}
