package app.organicmaps.car.screens.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import androidx.car.app.HandshakeInfo;
import androidx.car.app.OnDoneCallback;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.navigation.model.MapController;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.car.app.testing.TestCarContext;
import androidx.car.app.versioning.CarAppApiLevels;
import app.organicmaps.car.R;
import app.organicmaps.car.screens.VoltCarAvoids;
import app.organicmaps.car.screens.VoltCarVehicleScreenTest;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.Router;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.routing.RoutingOptions;
import app.organicmaps.sdk.settings.RoadType;
import app.organicmaps.sdk.util.log.Logger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

/// The car's route options: the phone's, within the rows the host accepts.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = VoltCarVehicleScreenTest.Sdk.class)
public class DrivingOptionsScreenTest
{
  private static final int LIMIT = 6;

  private final TestCarContext mContext = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());
  private final List<MockedStatic<?>> mStatics = new ArrayList<>();
  private final Set<String> mAvoided = new HashSet<>();
  private MockedStatic<RoutingOptions> mRoads;

  @Before
  public void setUp()
  {
    mStatics.add(mockStatic(Logger.class));
    final MockedStatic<UiHelpers> helpers = mockStatic(UiHelpers.class);
    mStatics.add(helpers);
    helpers.when(() -> UiHelpers.createMapController(any(), any(), any()))
        .thenReturn(new MapController.Builder().build());
    mRoads = mockStatic(RoutingOptions.class);
    mStatics.add(mRoads);
    mContext.updateHandshakeInfo(new HandshakeInfo("test", CarAppApiLevels.getLatest()));
    final ConstraintManager constraints = mock(ConstraintManager.class);
    when(constraints.getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)).thenReturn(LIMIT);
    mContext.overrideCarService(ConstraintManager.class, constraints);
    VoltCarAvoids.set(new VoltCarAvoids.Source() {
      @Override
      public List<VoltCarAvoids.Item> items()
      {
        return List.of(item("Small roads"), item("Paris"), item("Big cities"));
      }

      private VoltCarAvoids.Item item(String id)
      {
        return new VoltCarAvoids.Item(id, id, mAvoided.contains(id));
      }

      @Override
      public void set(String id, boolean on)
      {
        if (on)
          mAvoided.add(id);
        else
          mAvoided.remove(id);
      }
    });
  }

  @After
  public void tearDown()
  {
    VoltCarAvoids.set(null);
    mStatics.forEach(MockedStatic::close);
  }

  @Test
  public void theRarestOptionGivesItsRowUnlessItIsOn()
  {
    assertEquals(List.of(text(R.string.avoid_tolls), text(R.string.avoid_motorways), "Small roads", "Paris",
                         "Big cities", text(R.string.avoid_ferry)),
                 titles(open()));
    mRoads.when(() -> RoutingOptions.hasOption(Router.Vehicle, RoadType.Dirty)).thenReturn(true);
    assertEquals(List.of(text(R.string.avoid_tolls), text(R.string.avoid_motorways), "Small roads", "Paris",
                         "Big cities", text(R.string.avoid_unpaved)),
                 titles(open()));
  }

  @Test
  public void aChoiceOfTheCarIsThePhonesAndTheRowsStay()
  {
    final DrivingOptionsScreen screen = open();
    final List<String> before = titles(screen);
    final Row paris = rows(screen).get(3);
    assertFalse(Objects.requireNonNull(paris.getToggle()).isChecked());
    paris.getToggle().getOnCheckedChangeDelegate().sendCheckedChange(true, new OnDoneCallback() {});
    ShadowLooper.idleMainLooper();
    assertEquals(Set.of("Paris"), mAvoided);
    assertTrue(Objects.requireNonNull(rows(screen).get(3).getToggle()).isChecked());
    assertEquals(before, titles(screen));
  }

  @Test
  public void withoutTheAppOnlyTheRoadTypesAreOffered()
  {
    VoltCarAvoids.set(null);
    assertEquals(4, rows(open()).size());
  }

  private DrivingOptionsScreen open()
  {
    return new DrivingOptionsScreen(mContext, mock(OrganicMaps.class), mock(Renderer.class));
  }

  private String text(int id)
  {
    return mContext.getString(id);
  }

  private static List<Row> rows(DrivingOptionsScreen screen)
  {
    final MapWithContentTemplate template = (MapWithContentTemplate) screen.onGetTemplate();
    return Objects.requireNonNull(((ListTemplate) template.getContentTemplate()).getSingleList())
        .getItems()
        .stream()
        .map(Row.class ::cast)
        .toList();
  }

  private static List<String> titles(DrivingOptionsScreen screen)
  {
    return rows(screen).stream().map(row -> Objects.requireNonNull(row.getTitle()).toString()).toList();
  }
}
