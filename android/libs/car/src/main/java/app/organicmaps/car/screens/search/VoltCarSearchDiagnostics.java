package app.organicmaps.car.screens.search;

import android.content.Context;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;
import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.HostInfo;
import app.organicmaps.car.R;
import app.organicmaps.sdk.util.log.DiagnosticSink;
import app.organicmaps.sdk.util.log.Logger;
import fr.hexoria.volt.ev.search.CarSearchTrace;

/// Volt: follows a car search from the Android Auto host to the results, without the searched text. The steps go to
/// the local diagnostics file, the outcome to the car's Help screen, so a failed dictation can be read on the spot.
public final class VoltCarSearchDiagnostics
{
  private static final String TAG = VoltCarSearchDiagnostics.class.getSimpleName();

  static final CarSearchTrace TRACE = new CarSearchTrace(SystemClock::elapsedRealtime, line -> {
    Logger.i(TAG, line);
    DiagnosticSink.event(line);
    return kotlin.Unit.INSTANCE;
  });

  private VoltCarSearchDiagnostics() {}

  static void opened(@NonNull CarContext context, boolean withQuery)
  {
    final HostInfo host = context.getHostInfo();
    TRACE.opened(withQuery,
                 (host == null ? "unknown" : host.getPackageName()) + ", installed by " + installSource(context));
  }

  @NonNull
  public static String lastSearchText(@NonNull Context context)
  {
    return context.getString(switch (TRACE.getVerdict()) {
      case NEVER_OPENED -> R.string.volt_car_search_diag_never;
      case NO_TEXT -> R.string.volt_car_search_diag_no_text;
      case NO_ANSWER -> R.string.volt_car_search_diag_no_answer;
      case NOTHING_FOUND -> R.string.volt_car_search_diag_nothing_found;
      case RESULTS -> R.string.volt_car_search_diag_results;
    });
  }

  /// The package that installed VoltNav, and the one that asked for it when they differ: an installer may declare
  /// another one, such as Google Play.
  @NonNull
  public static String installSource(@NonNull Context context)
  {
    final PackageManager packages = context.getPackageManager();
    try
    {
      if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R)
        return String.valueOf(packages.getInstallerPackageName(context.getPackageName()));
      final InstallSourceInfo info = packages.getInstallSourceInfo(context.getPackageName());
      final String declared = String.valueOf(info.getInstallingPackageName());
      final String actual = String.valueOf(info.getInitiatingPackageName());
      return declared.equals(actual) ? declared : declared + " (" + actual + ")";
    }
    catch (PackageManager.NameNotFoundException e)
    {
      return "?";
    }
  }
}
