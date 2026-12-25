package app.organicmaps.routing;

import static android.Manifest.permission.ACCESS_FINE_LOCATION;
import static android.Manifest.permission.POST_NOTIFICATIONS;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static app.organicmaps.sdk.util.Constants.Vendor.XIAOMI;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.location.Location;
import android.os.Build;
import android.os.IBinder;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresPermission;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationChannelCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.location.LocationHelper;
import app.organicmaps.sdk.location.LocationListener;
import app.organicmaps.sdk.location.LocationUtils;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.routing.RoutingInfo;
import app.organicmaps.sdk.sound.MediaPlayerWrapper;
import app.organicmaps.sdk.sound.TtsPlayer;
import app.organicmaps.sdk.util.Assert;
import app.organicmaps.sdk.util.Config;
import app.organicmaps.sdk.util.Distance;
import app.organicmaps.sdk.util.Graphics;
import app.organicmaps.sdk.util.log.Logger;
import app.organicmaps.sdk.wear.WearBridge;
import app.organicmaps.wear.protocol.WearDistance;
import app.organicmaps.wear.protocol.WearDistanceUnit;
import app.organicmaps.wear.protocol.WearNavigationDetails;

public class NavigationService extends Service implements LocationListener
{
  private static final String TAG = NavigationService.class.getSimpleName();
  private static final String STOP_NAVIGATION = "STOP_NAVIGATION";
  // Volt: notification actions handled by this service.
  public static final String ACTION_STOP_NAVIGATION = STOP_NAVIGATION;
  public static final String ACTION_TOGGLE_VOICE = "fr.hexoria.volt.TOGGLE_VOICE";

  public static final String CHANNEL_ID = "NAVIGATION";
  private static final int NOTIFICATION_ID = 12345678;

  private static OrganicMaps sOrganicMaps;
  @Nullable
  private static NotificationCompat.Extender sCarNotificationExtender;
  @Nullable
  private static PendingIntent sOpenAppPendingIntent;
  @Nullable
  private static NotificationRenderer sNotificationRenderer;

  /**
   * Volt: builds the navigation notification instead of the legacy builder below.
   * Implemented in the app module (fr.hexoria.volt.app.notification), see docs/volt/NOTIFICATIONS.md.
   */
  public interface NotificationRenderer
  {
    @NonNull
    Notification buildInitial(@NonNull Context context, @Nullable NotificationCompat.Extender carExtender);

    /**
     * @param force true after a user action, to show its effect even if nothing else changed.
     * @return null when the shown notification is still up to date.
     */
    @Nullable
    Notification buildUpdate(@NonNull Context context, @NonNull RoutingInfo info,
                             @Nullable NotificationCompat.Extender carExtender, boolean force);

    /** Every position while navigating, whether notifications are allowed or not. */
    default void onNavigationUpdate(@NonNull Context context, @NonNull RoutingInfo info) {}

    /** No position any more: the shown manoeuvre and arrival are no longer current. */
    @Nullable
    default Notification buildPositionLost(@NonNull Context context, @Nullable NotificationCompat.Extender carExtender)
    {
      return null;
    }

    void reset();

    /** The router reported the end of the route, just before navigation is cancelled. */
    default void onRouteFinished(@NonNull Context context) {}
  }

  @SuppressWarnings("NotNullFieldNotInitialized")
  @NonNull
  private MediaPlayerWrapper mPlayer;

  // Destroyed in onDestroy(). Uses application context to avoid leaking Activity.
  @Nullable
  private static NotificationCompat.Builder mNotificationBuilder;

  // Cached turn direction bitmap to avoid re-creating on every location update.
  private int mLastTurnResId;
  @Nullable
  private Bitmap mLastTurnBitmap;

  public static void setOrganicMaps(@NonNull OrganicMaps organicMaps)
  {
    sOrganicMaps = organicMaps;
  }

  public static void setCarNotificationExtender(@Nullable NotificationCompat.Extender carNotificationExtender)
  {
    sCarNotificationExtender = carNotificationExtender;
  }

  public static void setOpenAppPendingIntent(@NonNull PendingIntent openAppPendingIntent)
  {
    sOpenAppPendingIntent = openAppPendingIntent;
  }

  @Nullable
  public static PendingIntent getOpenAppPendingIntent()
  {
    return sOpenAppPendingIntent;
  }

  public static void setNotificationRenderer(@Nullable NotificationRenderer renderer)
  {
    sNotificationRenderer = renderer;
  }

  /** Pending intent delivering {@code action} to this service, for notification buttons. */
  @NonNull
  public static PendingIntent getActionPendingIntent(@NonNull Context context, @NonNull String action)
  {
    final int FLAG_IMMUTABLE = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ? 0 : PendingIntent.FLAG_IMMUTABLE;
    final Context appContext = context.getApplicationContext();
    final Intent intent = new Intent(appContext, NavigationService.class).setAction(action);
    return PendingIntent.getService(appContext, action.hashCode(), intent,
                                    PendingIntent.FLAG_UPDATE_CURRENT | FLAG_IMMUTABLE);
  }

  /**
   * Starts the foreground service that keeps navigation running in the background.
   *
   * @param context Context to start service from.
   */
  @RequiresPermission(value = ACCESS_FINE_LOCATION)
  public static void startForegroundService(@NonNull Context context)
  {
    Logger.i(TAG);
    ContextCompat.startForegroundService(context, new Intent(context, NavigationService.class));
  }

  /**
   * Stops the navigation foreground service.
   *
   * @param context Context to stop service from.
   */
  public static void stopService(@NonNull Context context)
  {
    Logger.i(TAG);
    context.stopService(new Intent(context, NavigationService.class));
  }

  /**
   * Creates notification channel for navigation.
   *
   * @param context Context to create channel from.
   */
  public static void createNotificationChannel(@NonNull Context context)
  {
    Logger.i(TAG);

    final NotificationManagerCompat notificationManager = NotificationManagerCompat.from(context);
    final NotificationChannelCompat channel =
        new NotificationChannelCompat.Builder(CHANNEL_ID,
                                              NotificationManagerCompat.IMPORTANCE_LOW)
            .setName(context.getString(R.string.navigation_channel_name))
            .setLightsEnabled(false) // less annoying
            .setVibrationEnabled(false) // less annoying
            .build();
    notificationManager.createNotificationChannel(channel);
  }

  /**
   * See {@link android.app.Notification.Builder#setColorized(boolean) }
   */
  private static boolean isColorizedSupported()
  {
    // Nice colorized notifications should be supported on API=26 and later.
    // Nonetheless, even on API=32, Xiaomi uses their own legacy implementation that displays white-on-white instead.
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !XIAOMI.equalsIgnoreCase(Build.MANUFACTURER);
  }

  @NonNull
  public static NotificationCompat.Builder getNotificationBuilder(@NonNull Context context)
  {
    if (mNotificationBuilder != null)
      return mNotificationBuilder;

    final int FLAG_IMMUTABLE = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ? 0 : PendingIntent.FLAG_IMMUTABLE;

    final Context appContext = context.getApplicationContext();
    final Intent exitIntent = new Intent(appContext, NavigationService.class);
    exitIntent.setAction(STOP_NAVIGATION);
    final PendingIntent exitPendingIntent =
        PendingIntent.getService(appContext, 0, exitIntent, PendingIntent.FLAG_UPDATE_CURRENT | FLAG_IMMUTABLE);

    mNotificationBuilder = new NotificationCompat.Builder(appContext, CHANNEL_ID)
                               .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
                               .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                               .setOngoing(true)
                               .setShowWhen(false)
                               .setOnlyAlertOnce(true)
                               .setSmallIcon(app.organicmaps.branding.R.drawable.ic_volt_notification)
                               .addAction(0, context.getString(R.string.navigation_stop_button), exitPendingIntent)
                               .setColorized(isColorizedSupported())
                               .setColor(ContextCompat.getColor(context, R.color.notification));

    if (Build.VERSION.SDK_INT >= 24)
      mNotificationBuilder.setPriority(NotificationManager.IMPORTANCE_LOW);

    if (sOpenAppPendingIntent != null)
      mNotificationBuilder.setContentIntent(sOpenAppPendingIntent);

    return mNotificationBuilder;
  }

  @Override
  public void onCreate()
  {
    Logger.i(TAG);
    Assert.always(sOrganicMaps != null, "OrganicMaps instance must be set before starting NavigationService");

    mPlayer = new MediaPlayerWrapper(getApplicationContext());
  }

  @Override
  public void onDestroy()
  {
    Logger.i(TAG);

    mNotificationBuilder = null;
    if (sNotificationRenderer != null)
      sNotificationRenderer.reset();
    WearBridge.invalidateDetails();
    sOrganicMaps.getLocationHelper().removeListener(this);
    TtsPlayer.INSTANCE.stop();

    // The notification is cancelled automatically by the system.

    mPlayer.release();
  }

  @Override
  public void onLowMemory()
  {
    Logger.d(TAG);
  }

  @Override
  public int onStartCommand(@NonNull Intent intent, int flags, int startId)
  {
    final String action = intent.getAction();
    if (action != null && action.equals(STOP_NAVIGATION))
    {
      RoutingController.get().cancel();
      stopSelf();
      return START_NOT_STICKY;
    }
    if (ACTION_TOGGLE_VOICE.equals(action))
    {
      // The button only exists while navigating; a stale tap must not leave a started service behind.
      if (!sOrganicMaps.arePlatformAndCoreInitialized() || !RoutingController.get().isNavigating())
      {
        stopSelf();
        return START_NOT_STICKY;
      }
      toggleVoice();
      return START_NOT_STICKY;
    }

    if (!sOrganicMaps.arePlatformAndCoreInitialized())
    {
      // Unattended route restoration can fail without a UI to handle route-building errors.
      // https://github.com/organicmaps/organicmaps/issues/6233
      Logger.w(TAG, "Application is not initialized");
      stopSelf();
      return START_NOT_STICKY;
    }

    if (!LocationUtils.checkFineLocationPermission(this))
    {
      // Permission may change before Android delivers a pending start command.
      Logger.w(TAG, "Permission ACCESS_FINE_LOCATION is not granted, skipping NavigationService");
      stopSelf();
      return START_NOT_STICKY;
    }

    Logger.i(TAG, "Starting Navigation Foreground service");

    try
    {
      final Notification notification = sNotificationRenderer != null
                                          ? sNotificationRenderer.buildInitial(this, sCarNotificationExtender)
                                          : getNotificationBuilder(this).build();
      ServiceCompat.startForeground(this, NavigationService.NOTIFICATION_ID, notification,
                                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
    }
    catch (SecurityException e)
    {
      // Android 14+ throws if the app is not eligible for while-in-use location (e.g. started from background).
      Logger.e(TAG, "Failed to start foreground service, stopping the service", e);
      stopSelf();
      return START_NOT_STICKY;
    }

    final LocationHelper locationHelper = sOrganicMaps.getLocationHelper();

    // Subscribe to location updates. This call is idempotent.
    locationHelper.addListener(this);

    // Restart the location with more frequent refresh interval for navigation.
    locationHelper.restartWithNewMode();

    return START_NOT_STICKY;
  }

  @Nullable
  @Override
  public IBinder onBind(Intent intent)
  {
    return null;
  }

  @Nullable
  private static WearDistance toWearDistance(@NonNull Distance distance)
  {
    if (!distance.isValid() || distance.mDistanceStr.isEmpty())
      return null;

    final WearDistanceUnit unit = switch (distance.mUnits)
    {
      case Meters -> WearDistanceUnit.METERS;
      case Kilometers -> WearDistanceUnit.KILOMETERS;
      case Feet -> WearDistanceUnit.FEET;
      case Miles -> WearDistanceUnit.MILES;
    };

    return new WearDistance(distance.mDistanceStr, unit);
  }

  @Override
  public void onLocationUpdateTimeout()
  {
    onPositionLost();
  }

  @Override
  public void onLocationDisabled()
  {
    onPositionLost();
  }

  @Override
  public void onLocationResolutionRequired(@NonNull PendingIntent pendingIntent)
  {
    WearBridge.invalidateDetails();
  }

  @Override
  public void onLocationUpdated(@NonNull Location location)
  {
    // Ignore callbacks after navigation ends.
    final RoutingController routingController = RoutingController.get();
    if (!routingController.isNavigating())
    {
      WearBridge.invalidateDetails();
      return;
    }

    // Voice the turn notification first.
    final String[] turnNotifications = Framework.nativeGenerateNotifications(Config.TTS.getAnnounceStreets());
    if (turnNotifications != null)
      TtsPlayer.INSTANCE.playTurnNotifications(turnNotifications);

    // TODO: consider to create callback mechanism to transfer 'ROUTE_IS_FINISHED' event from
    // the core to the platform code (https://github.com/organicmaps/organicmaps/issues/3589),
    // because calling the native method 'nativeIsRouteFinished'
    // too often can result in poor UI performance.
    // This check should be done after playTurnNotifications() to play the last turn notification.
    if (Framework.nativeIsRouteFinished())
    {
      if (sNotificationRenderer != null)
        sNotificationRenderer.onRouteFinished(this);
      routingController.cancel();
      stopSelf();
      return;
    }

    final RoutingInfo routingInfo = Framework.nativeGetRouteFollowingInfo();
    if (routingInfo == null)
    {
      WearBridge.invalidateDetails();
      return;
    }

    WearBridge.publishDetails(new WearNavigationDetails(toWearDistance(routingInfo.distToTurn), routingInfo.nextStreet,
                                                        toWearDistance(routingInfo.distToTarget),
                                                        routingInfo.totalTimeInSeconds));

    if (routingInfo.shouldPlayWarningSignal())
      mPlayer.playback(R.raw.speed_cams_beep);

    // Volt: driving alerts must not depend on the notification permission.
    if (sNotificationRenderer != null)
      sNotificationRenderer.onNavigationUpdate(this, routingInfo);

    // Don't spend time on updating RemoteView if notifications are not allowed.
    if (!canNotify())
      return;

    if (sNotificationRenderer != null)
    {
      postRendered(routingInfo, false);
      return;
    }

    final NotificationCompat.Builder notificationBuilder = getNotificationBuilder(this)
                                                               .setContentTitle(routingInfo.distToTurn.toString(this))
                                                               .setContentText(routingInfo.nextStreet);

    final int turnResId = routingInfo.carDirection.getTurnRes(routingInfo.exitNum);
    if (turnResId != mLastTurnResId || mLastTurnBitmap == null)
    {
      final Drawable drawable = AppCompatResources.getDrawable(this, turnResId);
      if (drawable != null)
      {
        mLastTurnBitmap = isColorizedSupported()
                            ? Graphics.drawableToBitmap(drawable)
                            : Graphics.drawableToBitmapWithTint(
                                  drawable, ContextCompat.getColor(this, app.organicmaps.branding.R.color.base_accent));
        mLastTurnResId = turnResId;
      }
    }
    if (mLastTurnBitmap != null)
      notificationBuilder.setLargeIcon(mLastTurnBitmap);

    if (sCarNotificationExtender != null)
      notificationBuilder.extend(sCarNotificationExtender);

    // The notification object must be re-created for every update.
    NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notificationBuilder.build());
  }

  // Volt: voice instructions on/off from the notification.
  private void toggleVoice()
  {
    final boolean enable = !TtsPlayer.isEnabled();
    TtsPlayer.setEnabled(enable);
    if (!enable)
      TtsPlayer.INSTANCE.stop();
    final RoutingInfo routingInfo = Framework.nativeGetRouteFollowingInfo();
    if (routingInfo != null)
      postRendered(routingInfo, true);
  }

  private boolean canNotify()
  {
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
 || ActivityCompat.checkSelfPermission(this, POST_NOTIFICATIONS) == PERMISSION_GRANTED;
  }

  private void onPositionLost()
  {
    WearBridge.invalidateDetails();
    if (sNotificationRenderer == null || !canNotify() || !RoutingController.get().isNavigating())
      return;
    final Notification notification = sNotificationRenderer.buildPositionLost(this, sCarNotificationExtender);
    if (notification != null)
      NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification);
  }

  private void postRendered(@NonNull RoutingInfo routingInfo, boolean force)
  {
    if (sNotificationRenderer == null || !canNotify())
      return;
    final Notification notification =
        sNotificationRenderer.buildUpdate(this, routingInfo, sCarNotificationExtender, force);
    if (notification != null)
      NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification);
  }
}
