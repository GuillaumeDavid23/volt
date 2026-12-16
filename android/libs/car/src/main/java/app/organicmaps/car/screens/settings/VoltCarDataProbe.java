package app.organicmaps.car.screens.settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.CarContext;
import androidx.car.app.hardware.CarHardwareManager;
import androidx.car.app.hardware.common.CarValue;
import androidx.car.app.hardware.common.OnCarDataAvailableListener;
import androidx.car.app.hardware.info.CarInfo;
import androidx.car.app.hardware.info.EnergyLevel;
import androidx.car.app.hardware.info.Model;
import androidx.core.content.ContextCompat;
import app.organicmaps.car.R;
import app.organicmaps.sdk.util.log.Logger;
import java.util.Locale;

/// Volt diagnostic: what the car itself reports through Android Auto (model, battery, range).
/// Shown in Help only. Never fed to VoltVehicle or to the planner until a road test proves it reliable.
final class VoltCarDataProbe
{
  private static final String TAG = VoltCarDataProbe.class.getSimpleName();

  @NonNull
  private final CarContext mCarContext;
  @NonNull
  private final Runnable mOnChange;
  @Nullable
  private CarInfo mCarInfo;
  @Nullable
  private Model mModel;
  @Nullable
  private EnergyLevel mEnergy;
  @Nullable
  private String mError;

  @NonNull
  private final OnCarDataAvailableListener<EnergyLevel> mEnergyListener;

  VoltCarDataProbe(@NonNull CarContext carContext, @NonNull Runnable onChange)
  {
    mCarContext = carContext;
    mOnChange = onChange;
    mEnergyListener = data ->
    {
      mEnergy = data;
      mOnChange.run();
    };
  }

  void start()
  {
    try
    {
      mCarInfo = mCarContext.getCarService(CarHardwareManager.class).getCarInfo();
      mCarInfo.fetchModel(ContextCompat.getMainExecutor(mCarContext), model -> {
        mModel = model;
        mOnChange.run();
      });
      mCarInfo.addEnergyLevelListener(ContextCompat.getMainExecutor(mCarContext), mEnergyListener);
    }
    catch (RuntimeException e)
    {
      // Hosts without car hardware support, or a missing permission, throw here.
      Logger.w(TAG, "Car data unavailable", e);
      mCarInfo = null;
      mError = e.getClass().getSimpleName();
    }
  }

  void stop()
  {
    if (mCarInfo == null)
      return;
    try
    {
      mCarInfo.removeEnergyLevelListener(mEnergyListener);
    }
    catch (RuntimeException e)
    {
      Logger.w(TAG, "Failed to remove the energy listener", e);
    }
    mCarInfo = null;
  }

  @NonNull
  String modelText()
  {
    if (mModel == null)
      return statusText(null);
    final String text = String
                            .join(" ", valueOrEmpty(mModel.getManufacturer()), valueOrEmpty(mModel.getName()),
                                  valueOrEmpty(mModel.getYear()))
                            .trim();
    return text.isEmpty() ? statusText(mModel.getName()) : text;
  }

  @NonNull
  String energyText()
  {
    if (mEnergy == null)
      return statusText(null);
    final CarValue<Float> battery = mEnergy.getBatteryPercent();
    final CarValue<Float> range = mEnergy.getRangeRemainingMeters();
    final String batteryText =
        isSuccess(battery) ? mCarContext.getString(R.string.volt_car_data_battery,
                                                   String.format(Locale.getDefault(), "%.0f %%", battery.getValue()))
                           : mCarContext.getString(R.string.volt_car_data_battery, statusText(battery));
    final String rangeText =
        isSuccess(range)
            ? mCarContext.getString(R.string.volt_car_data_range,
                                    String.format(Locale.getDefault(), "%.0f km", range.getValue() / 1000f))
            : mCarContext.getString(R.string.volt_car_data_range, statusText(range));
    return batteryText + " · " + rangeText;
  }

  private static boolean isSuccess(@Nullable CarValue<?> value)
  {
    return value != null && value.getStatus() == CarValue.STATUS_SUCCESS && value.getValue() != null;
  }

  @NonNull
  private static String valueOrEmpty(@Nullable CarValue<?> value)
  {
    return isSuccess(value) ? String.valueOf(value.getValue()) : "";
  }

  @NonNull
  private String statusText(@Nullable CarValue<?> value)
  {
    if (mError != null)
      return mCarContext.getString(R.string.volt_car_data_not_supported, mError);
    if (value == null)
      return mCarContext.getString(R.string.volt_car_data_waiting);
    return switch (value.getStatus())
    {
      case CarValue.STATUS_UNIMPLEMENTED -> mCarContext.getString(R.string.volt_car_data_not_provided);
      case CarValue.STATUS_UNAVAILABLE -> mCarContext.getString(R.string.volt_car_data_unavailable);
      default -> mCarContext.getString(R.string.volt_car_data_unknown);
    };
  }
}
