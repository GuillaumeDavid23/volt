package app.organicmaps.car.screens.search;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import androidx.annotation.NonNull;
import androidx.car.app.HandshakeInfo;
import androidx.car.app.OnDoneCallback;
import androidx.car.app.model.CarText;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.navigation.model.MapController;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.car.app.testing.ScreenController;
import androidx.car.app.testing.TestCarContext;
import androidx.car.app.versioning.CarAppApiLevels;
import androidx.lifecycle.Lifecycle;
import app.organicmaps.car.screens.VoltCarChargers;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.location.LocationHelper;
import app.organicmaps.sdk.search.Popularity;
import app.organicmaps.sdk.search.SearchEngine;
import app.organicmaps.sdk.search.SearchRecents;
import app.organicmaps.sdk.search.SearchResult;
import app.organicmaps.sdk.util.Distance;
import app.organicmaps.sdk.util.log.Logger;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLooper;

/// Volt 6.1: a category shows the engine's list, not its first partial or empty answer.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {SearchOnMapScreenTest.Engine.class, SearchScreenTest.Core.class, SearchScreenTest.Sdk.class})
public class SearchOnMapScreenTest
{
  private static long sTimestamp;
  private static int sSelected;

  private MockedStatic<Logger> mLogger;
  private MockedStatic<UiHelpers> mHelpers;
  private SearchOnMapScreen mScreen;
  private ScreenController mController;

  @Before
  public void open()
  {
    mLogger = mockStatic(Logger.class);
    mHelpers = mockStatic(UiHelpers.class);
    mHelpers.when(() -> UiHelpers.createMapController(any(), any(), any()))
        .thenReturn(new MapController.Builder().build());
    final TestCarContext context = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());
    context.updateHandshakeInfo(new HandshakeInfo("test", CarAppApiLevels.getLatest()));
    final OrganicMaps sdk = mock(OrganicMaps.class);
    when(sdk.getLocationHelper()).thenReturn(mock(LocationHelper.class));
    mScreen = new SearchOnMapScreen.Builder(context, sdk, mock(Renderer.class)).setCategory("charging").build();
    mController = new ScreenController(mScreen);
    mController.moveToState(Lifecycle.State.RESUMED);
  }

  @After
  public void close()
  {
    mController.moveToState(Lifecycle.State.DESTROYED);
    VoltCarChargers.set(null);
    mHelpers.close();
    mLogger.close();
  }

  @Test
  public void aFirstEmptyAnswerIsNotNothingFound()
  {
    answer(sTimestamp);
    assertEquals(null, rows());
    answer(sTimestamp, "A", "B");
    mScreen.onResultsEnd(sTimestamp);
    assertEquals(List.of("A", "B"), rows());
  }

  @Test
  public void theLastListIsShownOnce()
  {
    answer(sTimestamp, "A");
    answer(sTimestamp, "B", "A");
    assertEquals(null, rows());
    mScreen.onResultsEnd(sTimestamp);
    assertEquals(List.of("B", "A"), rows());
    answer(sTimestamp, "C");
    ShadowLooper.idleMainLooper(SearchOnMapScreen.MAX_WAIT_MS, TimeUnit.MILLISECONDS);
    assertEquals(List.of("B", "A"), rows());
  }

  @Test
  public void aLongSearchShowsWhatItAlreadyHas()
  {
    answer(sTimestamp, "A");
    answer(sTimestamp, "A", "B");
    ShadowLooper.idleMainLooper(SearchOnMapScreen.MAX_WAIT_MS, TimeUnit.MILLISECONDS);
    assertEquals(List.of("A", "B"), rows());
  }

  @Test
  public void anotherSearchNeverFillsThisList()
  {
    answer(sTimestamp - 1, "Old");
    mScreen.onResultsEnd(sTimestamp - 1);
    assertEquals(null, rows());
  }

  @Test
  public void nothingFoundIsSaidAtTheEnd()
  {
    mScreen.onResultsEnd(sTimestamp);
    assertEquals(List.of(), rows());
  }

  /// Volt: the driver hides the slow chargers. The engine still opens the touched one, not another at its row.
  @Test
  public void aHiddenChargerNeverShiftsTheOneTheDriverOpens()
  {
    final SearchResult slow = charger("Slow");
    final SearchResult back = charger("Slow but alone");
    VoltCarChargers.set(new VoltCarChargers.Source() {
      @NonNull
      @Override
      public SearchResult[] visible(@NonNull SearchResult[] results)
      {
        return Arrays.stream(results).filter(result -> result != slow).toArray(SearchResult[] ::new);
      }

      @Override
      public String slowNote(@NonNull SearchResult result)
      {
        return result == back ? "no faster one" : null;
      }
    });
    mScreen.onResultsUpdate(new SearchResult[] {slow, charger("Fast"), back}, sTimestamp);
    mScreen.onResultsEnd(sTimestamp);
    assertEquals(List.of("Fast", "Slow but alone"), rows());
    assertEquals("Charging station", lastText(0));
    assertEquals("no faster one", lastText(1));
    try (MockedStatic<SearchRecents> recents = mockStatic(SearchRecents.class))
    {
      Objects.requireNonNull(row(1).getOnClickDelegate()).sendClick(new OnDoneCallback() {});
      ShadowLooper.idleMainLooper();
    }
    assertEquals(2, sSelected);
  }

  private Row row(int index)
  {
    final MapWithContentTemplate template = (MapWithContentTemplate) mScreen.onGetTemplate();
    return (Row) ((ListTemplate) template.getContentTemplate()).getSingleList().getItems().get(index);
  }

  private String lastText(int index)
  {
    final List<CarText> texts = row(index).getTexts();
    return texts.get(texts.size() - 1).toString();
  }

  private static SearchResult charger(String name)
  {
    final SearchResult.Description description =
        new SearchResult.Description("", "", Distance.EMPTY, "Charging station", 0, 0, 0, false);
    return new SearchResult(name, description, 50, 2, new int[] {}, new int[] {}, Popularity.defaultInstance());
  }

  /// @return the titles shown, or null while loading.
  private List<String> rows()
  {
    final MapWithContentTemplate template = (MapWithContentTemplate) mScreen.onGetTemplate();
    final ItemList list = ((ListTemplate) template.getContentTemplate()).getSingleList();
    return list == null ? null : list.getItems().stream().map(row -> ((Row) row).getTitle().toString()).toList();
  }

  private void answer(long timestamp, String... names)
  {
    final SearchResult[] results = new SearchResult[names.length];
    for (int i = 0; i < names.length; ++i)
      results[i] = new SearchResult(names[i], names[i], 0, 0, new int[] {}, new int[] {});
    mScreen.onResultsUpdate(results, timestamp);
  }

  @Implements(SearchEngine.class)
  public static class Engine
  {
    @Implementation
    protected static boolean nativeRunInteractiveSearch(byte[] query, boolean isCategory, String language,
                                                        long timestamp, boolean isMapAndTable, boolean hasLocation,
                                                        double lat, double lon)
    {
      sTimestamp = timestamp;
      return true;
    }

    @Implementation
    protected static boolean nativeSelectShownResult(int index, String name, double lat, double lon)
    {
      sSelected = index;
      return true;
    }

    @Implementation
    protected static void nativeCancelAllSearches()
    {}
  }
}
