package app.organicmaps.car.screens.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import android.app.Application;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import androidx.car.app.hardware.common.CarValue;
import androidx.car.app.hardware.common.OnCarDataAvailableListener;
import androidx.car.app.hardware.info.CarInfo;
import androidx.car.app.hardware.info.EnergyLevel;
import fr.hexoria.volt.ev.CarReportedEnergy;
import fr.hexoria.volt.ev.CarReportedEnergy.Status;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;

@RunWith(RobolectricTestRunner.class)
public class VoltCarDataProbeTest
{
  private final Application mContext = RuntimeEnvironment.getApplication();
  private final CarInfo mCarInfo = mock(CarInfo.class);
  private final AtomicLong mNow = new AtomicLong(1_000_000);
  private final AtomicInteger mChanges = new AtomicInteger();
  private final AtomicReference<OnCarDataAvailableListener<EnergyLevel>> mListener = new AtomicReference<>();

  @Before
  @SuppressWarnings("unchecked")
  public void setUp()
  {
    doAnswer(invocation -> {
      mListener.set(invocation.getArgument(1));
      return null;
    })
        .when(mCarInfo)
        .addEnergyLevelListener(any(), any(OnCarDataAvailableListener.class));
  }

  private VoltCarDataProbe probe()
  {
    return new VoltCarDataProbe(mContext, () -> mCarInfo, Runnable::run, mNow::get, mChanges::incrementAndGet);
  }

  private void grantPermission()
  {
    Shadows.shadowOf(mContext).grantPermissions(VoltCarDataProbe.PERMISSION_CAR_FUEL);
  }

  private static EnergyLevel energy(CarValue<Float> battery, CarValue<Float> range)
  {
    return new EnergyLevel.Builder().setBatteryPercent(battery).setRangeRemainingMeters(range).build();
  }

  private static CarValue<Float> ok(float v)
  {
    return new CarValue<>(v, 0, CarValue.STATUS_SUCCESS);
  }

  @Test
  public void aBuildWithoutThePermissionHasNoDiagnostic() throws Exception
  {
    declare();
    assertFalse(VoltCarDataProbe.isAvailable(mContext));
    declare(VoltCarDataProbe.PERMISSION_CAR_FUEL);
    assertTrue(VoltCarDataProbe.isAvailable(mContext));
  }

  private void declare(String... permissions) throws Exception
  {
    final PackageInfo info =
        mContext.getPackageManager().getPackageInfo(mContext.getPackageName(), PackageManager.GET_PERMISSIONS);
    info.requestedPermissions = permissions;
    Shadows.shadowOf(mContext.getPackageManager()).installPackage(info);
  }

  @Test
  public void freshValuesAreShownThenAgeOut()
  {
    grantPermission();
    final VoltCarDataProbe probe = probe();
    probe.start();
    assertEquals(Status.WAITING, probe.battery().getStatus());
    mListener.get().onCarDataAvailable(energy(ok(54f), ok(182_000f)));
    assertEquals(Status.OK, probe.battery().getStatus());
    assertEquals(54.0, probe.battery().getValue(), 0.01);
    assertEquals(182.0, probe.range().getValue(), 0.01);
    mNow.addAndGet(CarReportedEnergy.MAX_AGE_MS + 1);
    assertEquals(Status.STALE, probe.battery().getStatus());
    assertNull(probe.battery().getValue());
  }

  @Test
  public void outOfBoundsValuesAreInvalid()
  {
    grantPermission();
    final VoltCarDataProbe probe = probe();
    probe.start();
    mListener.get().onCarDataAvailable(energy(ok(140f), ok(-1f)));
    assertEquals(Status.INVALID, probe.battery().getStatus());
    assertEquals(Status.INVALID, probe.range().getStatus());
  }

  @Test
  public void vehicleNotProvidingAndTemporaryAbsenceDiffer()
  {
    grantPermission();
    final VoltCarDataProbe probe = probe();
    probe.start();
    mListener.get().onCarDataAvailable(energy(new CarValue<>(null, 0, CarValue.STATUS_UNIMPLEMENTED),
                                              new CarValue<>(null, 0, CarValue.STATUS_UNAVAILABLE)));
    assertEquals(Status.NOT_PROVIDED, probe.battery().getStatus());
    assertEquals(Status.UNAVAILABLE, probe.range().getStatus());
  }

  @Test
  public void missingPermissionIsReportedAndNothingRegistered()
  {
    final VoltCarDataProbe probe = probe();
    probe.start();
    assertEquals(Status.PERMISSION_DENIED, probe.battery().getStatus());
    verify(mCarInfo, never()).addEnergyLevelListener(any(), any());
    probe.stop();
    verify(mCarInfo, never()).removeEnergyLevelListener(any());
  }

  @Test
  public void securityExceptionMeansPermissionDenied()
  {
    grantPermission();
    doThrow(new SecurityException()).when(mCarInfo).addEnergyLevelListener(any(), any());
    final VoltCarDataProbe probe = probe();
    probe.start();
    assertEquals(Status.PERMISSION_DENIED, probe.battery().getStatus());
  }

  @Test
  public void hostWithoutCarHardwareIsUnsupported()
  {
    grantPermission();
    final VoltCarDataProbe probe = new VoltCarDataProbe(mContext, () -> {
      throw new IllegalStateException("No car hardware");
    }, Runnable::run, mNow::get, mChanges::incrementAndGet);
    probe.start();
    assertEquals(Status.HOST_UNSUPPORTED, probe.battery().getStatus());
    probe.stop(); // Must not throw.
  }

  @Test
  public void modelFailureDoesNotHideEnergy()
  {
    grantPermission();
    doThrow(new IllegalStateException()).when(mCarInfo).fetchModel(any(), any());
    final VoltCarDataProbe probe = probe();
    probe.start();
    mListener.get().onCarDataAvailable(energy(ok(54f), ok(182_000f)));
    assertEquals(Status.OK, probe.battery().getStatus());
    assertTrue(probe.modelText().length() > 0);
  }

  @Test
  public void failedEnergyRegistrationIsNotRemovedOnStop()
  {
    grantPermission();
    doThrow(new IllegalStateException()).when(mCarInfo).addEnergyLevelListener(any(), any());
    final VoltCarDataProbe probe = probe();
    probe.start();
    probe.stop();
    verify(mCarInfo, never()).removeEnergyLevelListener(any());
  }

  @Test
  public void callbackAfterStopIsIgnored()
  {
    grantPermission();
    final VoltCarDataProbe probe = probe();
    probe.start();
    final OnCarDataAvailableListener<EnergyLevel> listener = mListener.get();
    probe.stop();
    verify(mCarInfo).removeEnergyLevelListener(listener);
    listener.onCarDataAvailable(energy(ok(54f), ok(182_000f)));
    assertEquals(0, mChanges.get());
  }

  @Test
  public void startTwiceRegistersOnce()
  {
    grantPermission();
    final VoltCarDataProbe probe = probe();
    probe.start();
    probe.start();
    verify(mCarInfo).addEnergyLevelListener(any(), any());
  }
}
