package app.organicmaps.downloader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mockStatic;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.widget.TextView;
import app.organicmaps.R;
import app.organicmaps.sdk.downloader.CountryItem;
import app.organicmaps.sdk.downloader.MapManager;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

/** Volt: a map the server refuses is told at once, as a refusal; a lost connection still waits for the retries. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class MapManagerHelperTest
{
  private static MapManager.StorageCallbackData failure(int error)
  {
    return new MapManager.StorageCallbackData("France_Picardy_Somme", CountryItem.STATUS_FAILED, error, true);
  }

  @Test
  public void refusedMapIsToldWithoutWaitingForTheRetries()
  {
    Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
    activity.setTheme(R.style.MwmTheme);
    try (var maps = mockStatic(MapManager.class))
    {
      maps.when(MapManager::isAutoRetryFailed).thenReturn(false);

      MapManagerHelper.showError(activity, failure(CountryItem.ERROR_NO_INTERNET), null);
      assertNull(ShadowDialog.getLatestDialog());

      MapManagerHelper.showError(activity, failure(CountryItem.ERROR_ACCESS_DENIED), null);
      Dialog dialog = ShadowDialog.getLatestDialog();
      assertNotNull(dialog);
      assertEquals(activity.getString(ErrorCodeHelper.getErrorCodeStrRes(CountryItem.ERROR_ACCESS_DENIED)),
                   ((TextView) dialog.findViewById(android.R.id.message)).getText().toString());
      dialog.dismiss();
    }
  }

  /** The download went on by itself: « Download failed » does not stay over the finished map. */
  @Test
  public void theErrorOfAMapThatComesAgainIsClosed()
  {
    Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
    activity.setTheme(R.style.MwmTheme);
    MapManagerHelper.showErrorDialog(activity, failure(CountryItem.ERROR_UNKNOWN), null);
    Dialog dialog = ShadowDialog.getLatestDialog();
    MapManagerHelper.closeError("France_Picardy_Oise");
    assertTrue(dialog.isShowing());
    MapManagerHelper.closeError("France_Picardy_Somme");
    assertFalse(dialog.isShowing());
  }

  @Test
  public void unwritableMapIsToldAtOnceAndNotAsAConnectionError()
  {
    Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
    activity.setTheme(R.style.MwmTheme);
    try (var maps = mockStatic(MapManager.class))
    {
      maps.when(MapManager::isAutoRetryFailed).thenReturn(false);
      MapManagerHelper.showError(activity, failure(CountryItem.ERROR_UNKNOWN), null);
      Dialog dialog = ShadowDialog.getLatestDialog();
      assertNotNull(dialog);
      String text = ((TextView) dialog.findViewById(android.R.id.message)).getText().toString();
      assertEquals(activity.getString(app.organicmaps.downloader.R.string.volt_maps_write_failed), text);
      assertNotEquals(activity.getString(app.organicmaps.downloader.R.string.common_check_internet_connection_dialog),
                      text);
      dialog.dismiss();
    }
  }
}
