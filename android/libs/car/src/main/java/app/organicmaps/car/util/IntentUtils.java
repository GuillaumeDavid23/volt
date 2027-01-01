package app.organicmaps.car.util;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;
import androidx.car.app.notification.CarPendingIntent;
import app.organicmaps.api.Const;
import app.organicmaps.car.CarAppServiceBase;
import app.organicmaps.car.R;
import app.organicmaps.car.screens.ErrorScreen;
import app.organicmaps.car.screens.NavigationScreen;
import app.organicmaps.car.screens.search.SearchScreen;
import app.organicmaps.intent.GoogleAssistantIntentHandler;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.Map;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.api.ParsedSearchRequest;
import app.organicmaps.sdk.api.RequestType;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.display.DisplayManager;
import app.organicmaps.sdk.display.DisplayType;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.util.log.Logger;
import java.util.Objects;

public final class IntentUtils
{
  private static final String TAG = IntentUtils.class.getSimpleName();

  private static final int SEARCH_IN_VIEWPORT_ZOOM = 16;

  private static final CarGoogleAssistantIntentProcessor ASSISTANT_PROCESSOR = new CarGoogleAssistantIntentProcessor();

  public static void processIntent(@NonNull CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                                   @NonNull Renderer surfaceRenderer, @NonNull DisplayManager displayManager,
                                   @NonNull Intent intent)
  {
    // Volt: before anything else, a place asked during guidance must never end it unasked.
    if (asksForPlace(intent) && RoutingController.get().isNavigating())
    {
      processPlaceDuringNavigation(carContext, organicMapsContext, surfaceRenderer, intent);
      return;
    }

    if (ASSISTANT_PROCESSOR.processIntent(carContext, organicMapsContext, surfaceRenderer, intent))
      return;

    final String action = intent.getAction();
    if (CarContext.ACTION_NAVIGATE.equals(action) || asksForPlace(intent))
      IntentUtils.processNavigationIntent(carContext, organicMapsContext, surfaceRenderer, intent);
    else if (isGeo(intent, "geo.action")) // Volt: Google asks to tell the driver what is not supported.
      CarToast.makeText(carContext, R.string.volt_car_voice_action_unsupported, CarToast.LENGTH_LONG).show();
    else if (Intent.ACTION_VIEW.equals(action))
      processViewIntent(carContext, displayManager, intent);
  }

  private static boolean isGeo(@NonNull Intent intent, @NonNull String wanted)
  {
    final String scheme = intent.getData() == null ? null : intent.getData().getScheme();
    return wanted.equals(scheme) || (wanted + ".offline").equals(scheme);
  }

  /// Volt: "navigate to" has the car's own action, "find" the common one.
  private static boolean asksForPlace(@NonNull Intent intent)
  {
    return isGeo(intent, "geo")
 && (CarContext.ACTION_NAVIGATE.equals(intent.getAction()) || Intent.ACTION_VIEW.equals(intent.getAction()));
  }

  private static void processPlaceDuringNavigation(@NonNull CarContext carContext,
                                                   @NonNull OrganicMaps organicMapsContext,
                                                   @NonNull Renderer surfaceRenderer, @NonNull Intent intent)
  {
    if (Objects.requireNonNull(intent.getDataString()).contains("intent=add_a_stop"))
    {
      CarToast.makeText(carContext, R.string.volt_car_voice_stop_unsupported, CarToast.LENGTH_LONG).show();
      return;
    }
    final ScreenManager screenManager = carContext.getCarService(ScreenManager.class);
    // Only the last destination said is asked about.
    if (screenManager.getTop() instanceof ErrorScreen)
      screenManager.pop();
    screenManager.push(new ErrorScreen.Builder(carContext, organicMapsContext)
                           .setTitle(R.string.volt_car_new_destination_title)
                           .setErrorMessage(R.string.volt_car_new_destination_message)
                           .setPositiveButton(R.string.volt_aa_stop_continue, null)
                           .setNegativeButton(R.string.volt_car_new_destination_change,
                                              // Once the question is closed, as the end of the guidance pops screens.
                                              () -> new Handler(Looper.getMainLooper()).post(() -> {
                                                if (RoutingController.get().isNavigating())
                                                  RoutingController.get().cancel();
                                                processNavigationIntent(carContext, organicMapsContext, surfaceRenderer,
                                                                        intent);
                                              }))
                           .build());
  }

  private static final class CarGoogleAssistantIntentProcessor extends GoogleAssistantIntentHandler
  {
    boolean processIntent(@NonNull CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                          @NonNull Renderer surfaceRenderer, @NonNull Intent intent)
    {
      return handleIntent(intent, new CarSearchHandler(carContext, organicMapsContext, surfaceRenderer));
    }
  }

  private record CarSearchHandler(CarContext mCarContext, OrganicMaps mOrganicMapsContext, Renderer mSurfaceRenderer)
      implements GoogleAssistantIntentHandler.SearchHandler
  {
    private CarSearchHandler(@NonNull CarContext mCarContext, @NonNull OrganicMaps mOrganicMapsContext,
                             @NonNull Renderer mSurfaceRenderer)
    {
      this.mCarContext = mCarContext;
      this.mOrganicMapsContext = mOrganicMapsContext;
      this.mSurfaceRenderer = mSurfaceRenderer;
    }

    @Override
    public void handleSearch(@NonNull String query, boolean searchOnMap)
    {
      final ScreenManager screenManager = mCarContext.getCarService(ScreenManager.class);
      final SearchScreen.Builder builder = new SearchScreen.Builder(mCarContext, mOrganicMapsContext, mSurfaceRenderer);
      builder.setQuery(query);

      screenManager.popToRoot();
      screenManager.push(builder.build());
    }
  }

  @NonNull
  public static PendingIntent createSearchIntent(@NonNull CarContext context, @NonNull String query)
  {
    final String uri = "geo:0,0?q=" + query.replace(" ", "+");
    final ComponentName component = new ComponentName(context, CarAppServiceBase.getCarServiceClass());
    final Intent intent = new Intent().setComponent(component).setData(Uri.parse(uri));
    return CarPendingIntent.getCarApp(context, 0, intent, 0);
  }

  // https://developer.android.com/reference/androidx/car/app/CarContext#startCarApp(android.content.Intent)
  private static void processNavigationIntent(@NonNull CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                                              @NonNull Renderer surfaceRenderer, @NonNull Intent intent)
  {
    // Volt: during navigation the driver was asked first, see processPlaceDuringNavigation().
    if (RoutingController.get().isNavigating())
      return;

    final Uri uri = intent.getData();
    if (uri == null)
      return;

    final ScreenManager screenManager = carContext.getCarService(ScreenManager.class);
    switch (Framework.nativeParseAndSetApiUrl(uri.toString()))
    {
    case RequestType.INCORRECT: return;
    case RequestType.MAP:
      screenManager.popToRoot();
      Map.executeMapApiRequest();
      return;
    case RequestType.SEARCH:
      screenManager.popToRoot();
      final ParsedSearchRequest request = Framework.nativeGetParsedSearchRequest();
      final double[] latlon = Framework.nativeGetParsedCenterLatLon();
      if (latlon != null)
      {
        Framework.nativeStopLocationFollow();
        Framework.nativeSetViewportCenter(latlon[0], latlon[1], SEARCH_IN_VIEWPORT_ZOOM);
        // We need to update viewport for search api manually because of drape engine
        // will not notify subscribers when search activity is shown.
        if (!request.mIsSearchOnMap)
          Framework.nativeSetSearchViewport(latlon[0], latlon[1], SEARCH_IN_VIEWPORT_ZOOM);
      }
      final SearchScreen.Builder builder = new SearchScreen.Builder(carContext, organicMapsContext, surfaceRenderer);
      builder.setQuery(request.mQuery);
      if (request.mLocale != null)
        builder.setLocale(request.mLocale);

      screenManager.popToRoot();
      screenManager.push(builder.build());
      return;
    case RequestType.ROUTE: Logger.w(TAG, "Route API is not supported by Android Auto: " + uri); return;
    case RequestType.CROSSHAIR: Logger.w(TAG, "Crosshair API is not supported by Android Auto: " + uri); return;
    case RequestType.MENU: Logger.w(TAG, "Menu API is not supported by Android Auto: " + uri); return;
    case RequestType.SETTINGS: Logger.w(TAG, "Settings API is not supported by Android Auto: " + uri); return;
    case RequestType.OAUTH2: Logger.w(TAG, "OAuth2 API is not supported by Android Auto: " + uri);
    }
  }

  private static void processViewIntent(@NonNull CarContext carContext, @NonNull DisplayManager displayManager,
                                        @NonNull Intent intent)
  {
    final Uri uri = intent.getData();
    if (uri != null && Const.API_SCHEME.equals(uri.getScheme())
        && CarAppServiceBase.API_CAR_HOST.equals(uri.getSchemeSpecificPart())
        && CarAppServiceBase.ACTION_SHOW_NAVIGATION_SCREEN.equals(uri.getFragment()))
    {
      final ScreenManager screenManager = carContext.getCarService(ScreenManager.class);
      final Screen top = screenManager.getTop();
      if (!displayManager.isCarDisplayUsed())
        displayManager.changeDisplay(DisplayType.Car);
      if (!(top instanceof NavigationScreen))
        screenManager.popTo(NavigationScreen.MARKER);
    }
  }

  private IntentUtils() {}
}
