package app.organicmaps.car.screens.settings;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.car.app.CarContext;
import androidx.car.app.hardware.CarHardwareManager;
import androidx.car.app.hardware.common.CarValue;
import androidx.car.app.hardware.common.OnCarDataAvailableListener;
import androidx.car.app.hardware.info.CarInfo;
import androidx.car.app.hardware.info.EnergyLevel;
import androidx.car.app.hardware.info.Model;
import androidx.core.content.ContextCompat;
import app.organicmaps.car.R;
import app.organicmaps.car.util.VoltDeclaredPermissions;
import app.organicmaps.sdk.util.log.Logger;
import fr.hexoria.volt.ev.CarReportedEnergy;
import fr.hexoria.volt.ev.CarReportedEnergy.RawStatus;
import fr.hexoria.volt.ev.CarReportedEnergy.Reading;
import fr.hexoria.volt.ev.CarReportedEnergy.Status;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/// Volt diagnostic: what the car itself reports through Android Auto (model, battery, range), shown in Help only.
/// Never fed to VoltVehicle or to the planner until a road test proves it reliable.
final class VoltCarDataProbe
{
  private static final String TAG = VoltCarDataProbe.class.getSimpleName();
  @VisibleForTesting
  static final String PERMISSION_CAR_FUEL = "com.google.android.gms.permission.CAR_FUEL";

  @NonNull
  private final Context mContext;
  @NonNull
  private final Supplier<CarInfo> mCarInfoSupplier;
  @NonNull
  private final Executor mExecutor;
  @NonNull
  private final LongSupplier mClock;
  @NonNull
  private final Runnable mOnChange;
  @NonNull
  private final OnCarDataAvailableListener<EnergyLevel> mEnergyListener;
  @NonNull
  private final OnCarDataAvailableListener<Model> mModelListener;

  @Nullable
  private CarInfo mCarInfo;
  // Callbacks are delivered on the main thread, like start() and stop(): no locking needed.
  private boolean mStarted;
  private boolean mEnergyRegistered;
  @Nullable
  private Status mEnergyFailure;
  @Nullable
  private Status mModelFailure;
  @Nullable
  private Model mModel;
  @Nullable
  private EnergyLevel mEnergy;
  private long mEnergyReceivedAtMs;

  VoltCarDataProbe(@NonNull CarContext carContext, @NonNull Runnable onChange)
  {
    this(carContext,
         ()
             -> carContext.getCarService(CarHardwareManager.class).getCarInfo(),
         ContextCompat.getMainExecutor(carContext), SystemClock::elapsedRealtime, onChange);
  }

  @VisibleForTesting
  VoltCarDataProbe(@NonNull Context context, @NonNull Supplier<CarInfo> carInfoSupplier, @NonNull Executor executor,
                   @NonNull LongSupplier clock, @NonNull Runnable onChange)
  {
    mContext = context;
    mCarInfoSupplier = carInfoSupplier;
    mExecutor = executor;
    mClock = clock;
    mOnChange = onChange;
    mEnergyListener = this::onEnergy;
    mModelListener = this::onModel;
  }

  /// Only in builds that declare the permission (debug): public ones must not ask for a diagnostic's data.
  static boolean isAvailable(@NonNull Context context)
  {
    return VoltDeclaredPermissions.contains(context, PERMISSION_CAR_FUEL);
  }

  void start()
  {
    if (mStarted)
      return;
    mStarted = true;
    try
    {
      mCarInfo = mCarInfoSupplier.get();
    }
    catch (RuntimeException e)
    {
      Logger.w(TAG, "Car hardware unavailable", e);
      mEnergyFailure = mModelFailure = failureOf(e);
      return;
    }
    // Each registration can fail on its own: one failure must not hide the other value.
    try
    {
      mCarInfo.fetchModel(mExecutor, mModelListener);
    }
    catch (RuntimeException e)
    {
      Logger.w(TAG, "Car model unavailable", e);
      mModelFailure = failureOf(e);
    }
    if (ContextCompat.checkSelfPermission(mContext, PERMISSION_CAR_FUEL) != PackageManager.PERMISSION_GRANTED)
    {
      mEnergyFailure = Status.PERMISSION_DENIED;
      return;
    }
    try
    {
      mCarInfo.addEnergyLevelListener(mExecutor, mEnergyListener);
      mEnergyRegistered = true;
    }
    catch (RuntimeException e)
    {
      Logger.w(TAG, "Car energy level unavailable", e);
      mEnergyFailure = failureOf(e);
    }
  }

  void stop()
  {
    mStarted = false;
    if (mCarInfo != null && mEnergyRegistered)
    {
      try
      {
        mCarInfo.removeEnergyLevelListener(mEnergyListener);
      }
      catch (RuntimeException e)
      {
        Logger.w(TAG, "Failed to remove the energy listener", e);
      }
    }
    mEnergyRegistered = false;
    mCarInfo = null;
  }

  private void onEnergy(@NonNull EnergyLevel energy)
  {
    // The host may deliver a value queued before removeEnergyLevelListener().
    if (!mStarted)
      return;
    mEnergy = energy;
    mEnergyReceivedAtMs = mClock.getAsLong();
    mOnChange.run();
  }

  private void onModel(@NonNull Model model)
  {
    if (!mStarted)
      return;
    mModel = model;
    mOnChange.run();
  }

  @VisibleForTesting
  @NonNull
  Reading battery()
  {
    if (mEnergyFailure != null)
      return new Reading(mEnergyFailure, null);
    final CarValue<Float> value = mEnergy == null ? null : mEnergy.getBatteryPercent();
    return CarReportedEnergy.batteryPercent(rawStatus(value), value == null ? null : value.getValue(),
                                            receivedAt(value), mClock.getAsLong());
  }

  @VisibleForTesting
  @NonNull
  Reading range()
  {
    if (mEnergyFailure != null)
      return new Reading(mEnergyFailure, null);
    final CarValue<Float> value = mEnergy == null ? null : mEnergy.getRangeRemainingMeters();
    return CarReportedEnergy.rangeKm(rawStatus(value), value == null ? null : value.getValue(), receivedAt(value),
                                     mClock.getAsLong());
  }

  @NonNull
  String modelText()
  {
    if (mModelFailure != null)
      return statusText(mModelFailure);
    if (mModel == null)
      return statusText(Status.WAITING);
    final String text = String
                            .join(" ", valueOrEmpty(mModel.getManufacturer()), valueOrEmpty(mModel.getName()),
                                  valueOrEmpty(mModel.getYear()))
                            .trim();
    return text.isEmpty() ? statusText(Status.NOT_PROVIDED) : text;
  }

  /// Compact on purpose: a list row has room for about one short line on small car screens.
  @NonNull
  String energyText()
  {
    final Reading battery = battery();
    final Reading range = range();
    final String batteryText = battery.getStatus() == Status.OK
                                 ? String.format(Locale.getDefault(), "%.0f %%", battery.getValue())
                                 : statusText(battery.getStatus());
    final String rangeText = range.getStatus() == Status.OK
                               ? String.format(Locale.getDefault(), "%.0f km", range.getValue())
                               : statusText(range.getStatus());
    return mContext.getString(R.string.volt_car_data_battery, batteryText) + " · "
  + mContext.getString(R.string.volt_car_data_range, rangeText);
  }

  /// The receipt time stands in for the value's own timestamp: CarValue timestamps are not guaranteed on every
  /// host, and a value that stops coming must still age out.
  @Nullable
  private Long receivedAt(@Nullable CarValue<?> value)
  {
    return value == null ? null : mEnergyReceivedAtMs;
  }

  @NonNull
  private static RawStatus rawStatus(@Nullable CarValue<?> value)
  {
    if (value == null)
      return RawStatus.UNKNOWN;
    return switch (value.getStatus())
    {
      case CarValue.STATUS_SUCCESS -> RawStatus.SUCCESS;
      case CarValue.STATUS_UNIMPLEMENTED -> RawStatus.UNIMPLEMENTED;
      case CarValue.STATUS_UNAVAILABLE -> RawStatus.UNAVAILABLE;
      default -> RawStatus.UNKNOWN;
    };
  }

  @NonNull
  private static Status failureOf(@NonNull RuntimeException e)
  {
    return e instanceof SecurityException ? Status.PERMISSION_DENIED : Status.HOST_UNSUPPORTED;
  }

  @NonNull
  private static String valueOrEmpty(@Nullable CarValue<?> value)
  {
    return value != null && value.getStatus() == CarValue.STATUS_SUCCESS && value.getValue() != null
      ? String.valueOf(value.getValue())
      : "";
  }

  @NonNull
  private String statusText(@NonNull Status status)
  {
    return mContext.getString(switch (status)
    {
      case WAITING -> R.string.volt_car_data_waiting;
      case NOT_PROVIDED -> R.string.volt_car_data_not_provided;
      case UNAVAILABLE -> R.string.volt_car_data_unavailable;
      case STALE -> R.string.volt_car_data_stale;
      case INVALID -> R.string.volt_car_data_invalid;
      case PERMISSION_DENIED -> R.string.volt_car_data_permission_denied;
      case HOST_UNSUPPORTED -> R.string.volt_car_data_not_supported;
      case OK -> throw new IllegalArgumentException("OK has a value, not a status text");
    });
  }
}
