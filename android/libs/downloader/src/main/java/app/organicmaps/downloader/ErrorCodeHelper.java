package app.organicmaps.downloader;

import androidx.annotation.StringRes;
import app.organicmaps.sdk.downloader.CountryItem;

public final class ErrorCodeHelper
{
  @StringRes
  public static int getErrorCodeStrRes(final int errorCode)
  {
    return switch (errorCode)
    {
      case CountryItem.ERROR_NO_INTERNET -> R.string.common_check_internet_connection_dialog;
      case CountryItem.ERROR_OOM -> R.string.downloader_no_space_title;
      case CountryItem.ERROR_ACCESS_DENIED -> R.string.volt_maps_access_denied;
      // Storage reports a map file it cannot create as unknown, never as a connection error.
      case CountryItem.ERROR_UNKNOWN -> R.string.volt_maps_write_failed;
      default -> throw new IllegalArgumentException("Given error can not be displayed: " + errorCode);
    };
  }
}
