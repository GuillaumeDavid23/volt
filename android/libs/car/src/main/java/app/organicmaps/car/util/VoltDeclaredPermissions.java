package app.organicmaps.car.util;

import android.content.Context;
import android.content.pm.PackageManager;
import androidx.annotation.NonNull;
import java.util.List;

/// Volt: the diagnostics of the car's Help screen exist only in builds that declare their permission (debug).
public final class VoltDeclaredPermissions
{
  private VoltDeclaredPermissions() {}

  public static boolean contains(@NonNull Context context, @NonNull String permission)
  {
    try
    {
      final String[] permissions = context.getPackageManager()
                                       .getPackageInfo(context.getPackageName(), PackageManager.GET_PERMISSIONS)
                                       .requestedPermissions;
      return permissions != null && List.of(permissions).contains(permission);
    }
    catch (PackageManager.NameNotFoundException e)
    {
      return false;
    }
  }
}
