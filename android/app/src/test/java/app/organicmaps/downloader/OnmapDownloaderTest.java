package app.organicmaps.downloader;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import app.organicmaps.MwmActivity;
import app.organicmaps.R;
import app.organicmaps.sdk.downloader.CountryItem;
import app.organicmaps.sdk.downloader.MapManager;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.util.Config;
import app.organicmaps.util.UiUtils;
import app.organicmaps.widget.WheelProgressView;
import fr.hexoria.volt.app.VoltAppStartTest;
import java.lang.reflect.Field;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 34, application = VoltAppStartTest.NoCoreApplication.class)
public class OnmapDownloaderTest
{
  @Test
  public void aFailedMapSaysWhy() throws Exception
  {
    MwmActivity activity = mock(MwmActivity.class);
    when(activity.getString(R.string.volt_offline_region_map_missing)).thenReturn("Waiting for the network");
    View frame = mock(View.class);
    View controls = mock(View.class);
    TextView size = mock(TextView.class);
    Button button = mock(Button.class);
    when(frame.findViewById(R.id.downloader_title)).thenReturn(mock(TextView.class));
    when(frame.findViewById(R.id.downloader_size)).thenReturn(size);
    when(frame.findViewById(R.id.downloader_controls_frame)).thenReturn(controls);
    when(controls.findViewById(R.id.wheel_downloader_progress)).thenReturn(mock(WheelProgressView.class));
    when(controls.findViewById(R.id.downloader_button)).thenReturn(button);
    CountryItem country = new CountryItem("France_Nice");
    country.topmostParentId = "France";
    country.status = CountryItem.STATUS_FAILED;
    country.errorCode = CountryItem.ERROR_NO_INTERNET;

    try (var countries = mockStatic(CountryItem.class); var routing = mockStatic(RoutingController.class);
         var text = mockStatic(TextUtils.class); var insets = mockStatic(ViewCompat.class);
         var visibility = mockStatic(UiUtils.class); var config = mockStatic(Config.class))
    {
      countries.when(() -> CountryItem.fill(country.id)).thenReturn(country);
      countries.when(() -> CountryItem.isRoot(country.topmostParentId)).thenReturn(true);
      routing.when(RoutingController::get).thenReturn(mock(RoutingController.class));
      OnmapDownloader downloader = new OnmapDownloader(activity, frame);
      Field field = OnmapDownloader.class.getDeclaredField("mCountryChangedListener");
      field.setAccessible(true);
      ((MapManager.CurrentCountryChangedListener) field.get(downloader)).onCurrentCountryChanged(country.id);
      verify(size).setText("Waiting for the network");
      verify(button).setText(R.string.downloader_retry);
    }
  }

  @Test
  public void viewportAndStatusRefreshKeepTheSameMapOnlyProgressAsCallbacks() throws Exception
  {
    MwmActivity activity = mock(MwmActivity.class);
    View frame = mock(View.class);
    View controls = mock(View.class);
    WheelProgressView wheel = mock(WheelProgressView.class);
    when(frame.findViewById(R.id.downloader_parent)).thenReturn(mock(TextView.class));
    when(frame.findViewById(R.id.downloader_title)).thenReturn(mock(TextView.class));
    when(frame.findViewById(R.id.downloader_size)).thenReturn(mock(TextView.class));
    when(frame.findViewById(R.id.downloader_controls_frame)).thenReturn(controls);
    when(controls.findViewById(R.id.wheel_downloader_progress)).thenReturn(wheel);
    when(controls.findViewById(R.id.downloader_button)).thenReturn(mock(Button.class));

    CountryItem country = spy(new CountryItem("France_Nice"));
    country.name = "Nice";
    country.topmostParentId = "France";
    country.status = CountryItem.STATUS_PROGRESS;
    country.updateProgress(new MapManager.Progress(50, 100, 0, 100));
    doAnswer(invocation -> {
      country.updateProgress(new MapManager.Progress(50, 100, 0, 100));
      return null;
    })
        .when(country)
        .update();

    try (var maps = mockStatic(MapManager.class); var countries = mockStatic(CountryItem.class);
         var routing = mockStatic(RoutingController.class); var text = mockStatic(TextUtils.class);
         var insets = mockStatic(ViewCompat.class); var visibility = mockStatic(UiUtils.class))
    {
      countries.when(() -> CountryItem.fill(country.id)).thenReturn(country);
      countries.when(() -> CountryItem.isRoot(country.topmostParentId)).thenReturn(true);
      routing.when(RoutingController::get).thenReturn(mock(RoutingController.class));
      maps.when(() -> MapManager.getOverallProgressBytes(any(String[].class))).thenReturn(new long[] {50, 100});

      OnmapDownloader downloader = new OnmapDownloader(activity, frame);
      Field field = OnmapDownloader.class.getDeclaredField("mCountryChangedListener");
      field.setAccessible(true);
      var viewport = (MapManager.CurrentCountryChangedListener) field.get(downloader);
      field = OnmapDownloader.class.getDeclaredField("mStorageCallback");
      field.setAccessible(true);
      var storage = (MapManager.StorageCallback) field.get(downloader);

      viewport.onCurrentCountryChanged(country.id);
      storage.onStatusChanged(List.of(
          new MapManager.StorageCallbackData(country.id, CountryItem.STATUS_PROGRESS, CountryItem.ERROR_NONE, true)));
      storage.onProgress(country.id, new MapManager.Progress(50, 100, 80, 100));

      verify(wheel, times(3)).setProgress(48);
      assertEquals(50, country.downloadedBytes);
      assertEquals(100, country.bytesToDownload);
      country.present = true;
      storage.onStatusChanged(List.of(
          new MapManager.StorageCallbackData(country.id, CountryItem.STATUS_PROGRESS, CountryItem.ERROR_NONE, true)));
      maps.verify(() -> MapManager.getOverallProgressBytes(any(String[].class)), times(2));
    }
  }

  @Test
  public void aDownloadAsksForItsNotificationOnceAndNeverWhileDriving() throws Exception
  {
    Field asked = OnmapDownloader.class.getDeclaredField("sNotificationsAsked");
    asked.setAccessible(true);
    asked.set(null, false);
    MwmActivity activity = mock(MwmActivity.class);
    View frame = mock(View.class);
    View controls = mock(View.class);
    when(frame.findViewById(R.id.downloader_controls_frame)).thenReturn(controls);
    when(controls.findViewById(R.id.wheel_downloader_progress)).thenReturn(mock(WheelProgressView.class));
    when(controls.findViewById(R.id.downloader_button)).thenReturn(mock(Button.class));
    RoutingController guidance = mock(RoutingController.class);

    try (var routing = mockStatic(RoutingController.class); var insets = mockStatic(ViewCompat.class))
    {
      routing.when(RoutingController::get).thenReturn(guidance);
      OnmapDownloader downloader = new OnmapDownloader(activity, frame);
      Field field = OnmapDownloader.class.getDeclaredField("mStorageCallback");
      field.setAccessible(true);
      var storage = (MapManager.StorageCallback) field.get(downloader);
      var started = List.of(
          new MapManager.StorageCallbackData("France_Nice", CountryItem.STATUS_PROGRESS, CountryItem.ERROR_NONE, true));

      storage.onStatusChanged(List.of(
          new MapManager.StorageCallbackData("France_Nice", CountryItem.STATUS_DONE, CountryItem.ERROR_NONE, true)));
      when(guidance.isNavigating()).thenReturn(true);
      storage.onStatusChanged(started);
      verify(activity, never()).requestPostNotificationsPermission();

      when(guidance.isNavigating()).thenReturn(false);
      storage.onStatusChanged(started);
      storage.onStatusChanged(started);
      verify(activity, times(1)).requestPostNotificationsPermission();
    }
    finally
    {
      asked.set(null, false);
    }
  }
}
