package app.organicmaps.car.screens;

import android.graphics.Rect;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.Map;
import app.organicmaps.sdk.bookmarks.data.MapObject;
import app.organicmaps.sdk.car.renderer.MapViewListener;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.location.LocationState;
import app.organicmaps.sdk.routing.RoutingController;
import fr.hexoria.volt.ev.nav.PlanningCamera;
import fr.hexoria.volt.ev.nav.RouteOverview;
import java.util.List;

/// Volt: the car shows the whole trip beside its card while it is prepared, charging stops included, as the phone does
/// ({@link PlanningCamera} decides). The engine frames no route with stops, nor again when the host moves its cards.
final class VoltCarPlanningCamera implements MapViewListener
{
  /// Index of the number of routes in nativeGetRouteRect().
  private static final int ROUTES = 4;
  private static final double BASELINE_DPI = 160;
  /// The speed at the bottom right of the free part, with its margins (car_layout.xml): the trip often starts there.
  private static final int SPEED_DP = 78;

  @NonNull
  private final Renderer mRenderer;
  @NonNull
  private final PlanningCamera mCamera = new PlanningCamera();
  @Nullable
  private Rect mFree;
  private int mWidth;
  private int mHeight;

  VoltCarPlanningCamera(@NonNull Renderer renderer)
  {
    mRenderer = renderer;
  }

  void open()
  {
    mRenderer.addMapViewListener(this);
    // Built on the phone, or before this screen.
    onRoute();
  }

  void close()
  {
    mRenderer.removeMapViewListener(this);
  }

  void onRoute()
  {
    final RoutingController routing = RoutingController.get();
    if (!routing.isPlanning() || !routing.isBuilt())
      return;
    final double[] line = Framework.nativeGetRouteRect();
    final MapObject end = routing.getEndPoint();
    if (line == null || end == null)
      return;
    show(mCamera.onRoute(List.of(end.getLat(), end.getLon()),
                         new RouteOverview.Bounds(line[0], line[1], line[2], line[3]), line[ROUTES] > 1));
  }

  /// The trip is given up: the map would stay on a whole region without a route.
  void backToTheCar()
  {
    mCamera.end();
    if (Map.isEngineCreated() && LocationState.getMode() == LocationState.NOT_FOLLOW)
      LocationState.nativeSwitchToNextMode();
  }

  @Override
  public void onMapView(@NonNull Rect free, int width, int height, int dpi)
  {
    final boolean sameMap = width == mWidth && height == mHeight;
    // The host hides its buttons at rest and shows them at a touch: the trip does not move for more room.
    if (sameMap && mFree != null && !free.equals(mFree) && free.contains(mFree))
      return;
    mFree = free;
    mWidth = width;
    mHeight = height;
    mCamera.onNewView();
    final double density = dpi / BASELINE_DPI;
    final int speed = (int) (SPEED_DP * density);
    show(mCamera.onArea(new RouteOverview.Area(
        width, height, new RouteOverview.Box(free.left, free.top, free.right, free.bottom), List.of(),
        List.of(new RouteOverview.Box(free.right - speed, free.bottom - speed, free.right, free.bottom)), density)));
  }

  @Override
  public void onMapMoved()
  {
    mCamera.onMovedByDriver();
  }

  private static void show(@Nullable RouteOverview.Bounds box)
  {
    if (box != null)
      Framework.nativeShowLatLonRect(box.getMinLat(), box.getMinLon(), box.getMaxLat(), box.getMaxLon());
  }
}
