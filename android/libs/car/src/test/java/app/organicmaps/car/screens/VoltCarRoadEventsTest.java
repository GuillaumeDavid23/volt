package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import androidx.car.app.AppManager;
import androidx.car.app.HandshakeInfo;
import androidx.car.app.model.Alert;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.navigation.model.MapController;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.car.app.testing.TestCarContext;
import androidx.car.app.versioning.CarAppApiLevels;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.renderer.Renderer;
import fr.hexoria.volt.ev.traffic.GeoPoint;
import fr.hexoria.volt.ev.traffic.RoadEvent;
import fr.hexoria.volt.ev.traffic.RoadEventAhead;
import fr.hexoria.volt.ev.traffic.RoadEventShown;
import fr.hexoria.volt.ev.traffic.RoadEventsBoard;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = VoltCarVehicleScreenTest.Sdk.class)
public class VoltCarRoadEventsTest
{
  private static final class English implements VoltCarRoadEvents.Words
  {
    @Override
    public String title(RoadEventAhead ahead)
    {
      return ahead.getEvent().getId();
    }

    @Override
    public String state(RoadEventAhead ahead)
    {
      return ahead.getShown().name();
    }

    @Override
    public String attribution(RoadEventAhead ahead)
    {
      return "By " + ahead.getEvent().getProducer();
    }
  }

  private final TestCarContext mContext = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());

  private static RoadEventAhead ahead(String id, RoadEventShown shown)
  {
    final RoadEvent event =
        new RoadEvent(id, 1, "C", "DIR Nord", "accident", "", false, RoadEvent.Certainty.CERTAIN,
                      RoadEvent.Status.ACTIVE, null, null, "", "A16", "", null, List.of(new GeoPoint(50, 2)), null, "");
    return new RoadEventAhead(event, shown, 5000, null);
  }

  @After
  public void clear()
  {
    VoltCarRoadEvents.setWords(null);
    RoadEventsBoard.publish(List.of());
  }

  @Test
  public void aConfirmedAccidentIsShownOnceWithItsSource()
  {
    final AppManager host = mock(AppManager.class);
    mContext.overrideCarService(AppManager.class, host);
    RoadEventsBoard.publish(
        List.of(ahead("doubt", RoadEventShown.UNCONFIRMED), ahead("sure", RoadEventShown.CONFIRMED)));
    VoltCarRoadEvents.maybeAlert(mContext);
    verify(host, never()).showAlert(any());

    VoltCarRoadEvents.setWords(new English());
    VoltCarRoadEvents.maybeAlert(mContext);
    VoltCarRoadEvents.maybeAlert(mContext);
    final ArgumentCaptor<Alert> alert = ArgumentCaptor.forClass(Alert.class);
    verify(host, times(1)).showAlert(alert.capture());
    assertEquals("sure", alert.getValue().getTitle().toString());
    assertEquals("CONFIRMED\nBy DIR Nord", alert.getValue().getSubtitle().toString());
  }

  @Test
  public void theListKeepsTheHostLimitAndSaysWhoReportedEachEvent()
  {
    VoltCarRoadEvents.setWords(new English());
    assertEquals(0, rows().getItems().size());
    RoadEventsBoard.publish(IntStream.range(0, 40).mapToObj(i -> ahead("e" + i, RoadEventShown.STALE)).toList());
    final ItemList rows = rows();
    assertEquals(6, rows.getItems().size());
    final Row first = (Row) rows.getItems().get(0);
    assertEquals("e0", first.getTitle().toString());
    assertEquals("STALE", first.getTexts().get(0).toString());
    assertEquals("By DIR Nord", first.getTexts().get(1).toString());
    assertNull(first.getOnClickDelegate());
  }

  private ItemList rows()
  {
    mContext.updateHandshakeInfo(new HandshakeInfo("test", CarAppApiLevels.getLatest()));
    try (MockedStatic<UiHelpers> helpers = mockStatic(UiHelpers.class))
    {
      helpers.when(() -> UiHelpers.createMapController(any(), any(), any()))
          .thenReturn(new MapController.Builder().build());
      final VoltCarRoadEvents screen = new VoltCarRoadEvents(mContext, mock(OrganicMaps.class), mock(Renderer.class));
      final MapWithContentTemplate template = (MapWithContentTemplate) screen.onGetTemplate();
      return ((ListTemplate) template.getContentTemplate()).getSingleList();
    }
  }
}
