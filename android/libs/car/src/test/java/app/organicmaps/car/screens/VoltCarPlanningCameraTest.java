package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.graphics.Rect;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.Map;
import app.organicmaps.sdk.bookmarks.data.MapObject;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.location.LocationState;
import app.organicmaps.sdk.routing.RoutingController;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/// Volt 6.2: while a trip is prepared, the car shows all of it in the part of the map that its cards leave free.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {VoltCarPlanningCameraTest.Core.class, VoltCarPlanningCameraTest.Position.class,
                   VoltCarPlanningCameraTest.Engine.class})
public class VoltCarPlanningCameraTest
{
  private static final int WIDTH = 1024;
  private static final int HEIGHT = 504;
  private static final int DPI = 160;
  /// Beside the trip's card, on the small screen of the emulated car: with the buttons, then at rest.
  private static final Rect WITH_BUTTONS = new Rect(504, 164, 936, 492);
  private static final Rect AT_REST = new Rect(504, 88, 1012, 492);
  /// South, west, north and east of a route between two towns, then the number of routes.
  private static final double[] LINE = {49.89, 1.83, 50.11, 2.30, 1};

  private final RoutingController mRouting = mock(RoutingController.class);
  private final Renderer mRenderer = mock(Renderer.class);
  private final VoltCarPlanningCamera mCamera = new VoltCarPlanningCamera(mRenderer);
  private MockedStatic<RoutingController> mStatic;

  @Before
  public void plan()
  {
    Core.sLine = LINE;
    Core.sShown.clear();
    Position.sMode = LocationState.FOLLOW;
    Position.sSwitches = 0;
    mStatic = mockStatic(RoutingController.class);
    mStatic.when(RoutingController::get).thenReturn(mRouting);
    when(mRouting.isPlanning()).thenReturn(true);
    when(mRouting.isBuilt()).thenReturn(true);
    goTo(50.1);
  }

  @After
  public void close()
  {
    mStatic.close();
  }

  private void goTo(double lat)
  {
    when(mRouting.getEndPoint()).thenReturn(MapObject.createMapObject(MapObject.POI, "Finish", "", lat, 1.83));
  }

  private void look(Rect free)
  {
    mCamera.onMapView(free, WIDTH, HEIGHT, DPI);
  }

  @Test
  public void theWholeRouteIsBesideTheCard()
  {
    look(WITH_BUTTONS);
    mCamera.onRoute();
    assertEquals(1, Core.sShown.size());
    final double[] box = Core.sShown.get(0);
    final double perPixel = (box[3] - box[1]) / WIDTH;
    assertTrue((LINE[1] - box[1]) / perPixel >= WITH_BUTTONS.left);
    assertTrue((LINE[3] - box[1]) / perPixel <= WITH_BUTTONS.right);
    assertTrue(box[0] < LINE[0] && box[2] > LINE[2]);
  }

  /// The departure was under the speed in the simulated car.
  @Test
  public void theSpeedDoesNotHideTheDeparture()
  {
    look(WITH_BUTTONS);
    mCamera.onRoute();
    final double[] box = Core.sShown.get(0);
    final double right = (LINE[3] - box[1]) / (box[3] - box[1]) * WIDTH;
    final double bottom = (box[2] - LINE[0]) / (box[2] - box[0]) * HEIGHT;
    final double speed = 74 * DPI / 160.0;
    assertTrue(right < WITH_BUTTONS.right - speed || bottom < WITH_BUTTONS.bottom - speed);
  }

  @Test
  public void aTripBuiltBeforeTheScreenOrTheMapIsShownOnceTheMapIsThere()
  {
    mCamera.open();
    verify(mRenderer).addMapViewListener(mCamera);
    assertEquals(0, Core.sShown.size());
    look(WITH_BUTTONS);
    assertEquals(1, Core.sShown.size());
  }

  @Test
  public void theTripDoesNotMoveWhenTheHostHidesItsButtons()
  {
    look(WITH_BUTTONS);
    mCamera.onRoute();
    look(AT_REST);
    look(WITH_BUTTONS);
    assertEquals(1, Core.sShown.stream().map(box -> box[0]).distinct().count());
  }

  @Test
  public void aCardThatTakesMoreRoomFramesTheTripAgain()
  {
    look(new Rect(12, 88, 1012, 492));
    mCamera.onRoute();
    look(WITH_BUTTONS);
    assertEquals(2, Core.sShown.stream().map(box -> box[1]).distinct().count());
  }

  @Test
  public void aMapMovedByTheDriverIsKeptUntilAnotherTrip()
  {
    look(WITH_BUTTONS);
    mCamera.onRoute();
    mCamera.onMapMoved();
    // A stop added, a card that moves.
    mCamera.onRoute();
    look(new Rect(600, 164, 936, 492));
    assertEquals(1, Core.sShown.size());
    goTo(51);
    mCamera.onRoute();
    assertEquals(2, Core.sShown.size());
  }

  @Test
  public void nothingIsShownDuringTheGuidanceNorWithoutARoute()
  {
    look(WITH_BUTTONS);
    when(mRouting.isPlanning()).thenReturn(false);
    mCamera.onRoute();
    when(mRouting.isPlanning()).thenReturn(true);
    Core.sLine = null;
    mCamera.onRoute();
    assertEquals(0, Core.sShown.size());
  }

  @Test
  public void aTripGivenUpBringsTheMapBackToTheCar()
  {
    look(WITH_BUTTONS);
    mCamera.onRoute();
    mCamera.backToTheCar();
    // Already on the car: one more change of mode would turn the map.
    assertEquals(0, Position.sSwitches);
    Position.sMode = LocationState.NOT_FOLLOW;
    mCamera.backToTheCar();
    assertEquals(1, Position.sSwitches);
    look(new Rect(600, 164, 936, 492));
    assertEquals(1, Core.sShown.size());
  }

  @Implements(Framework.class)
  public static class Core
  {
    static double[] sLine;
    static final List<double[]> sShown = new ArrayList<>();

    @Implementation
    protected static double[] nativeGetRouteRect()
    {
      return sLine;
    }

    @Implementation
    protected static void nativeShowLatLonRect(double minLat, double minLon, double maxLat, double maxLon)
    {
      sShown.add(new double[] {minLat, minLon, maxLat, maxLon});
    }
  }

  @Implements(LocationState.class)
  public static class Position
  {
    static int sMode;
    static int sSwitches;

    @Implementation
    protected static int getMode()
    {
      return sMode;
    }

    @Implementation
    protected static void nativeSwitchToNextMode()
    {
      ++sSwitches;
    }
  }

  @Implements(Map.class)
  public static class Engine
  {
    @Implementation
    protected static boolean isEngineCreated()
    {
      return true;
    }
  }
}
