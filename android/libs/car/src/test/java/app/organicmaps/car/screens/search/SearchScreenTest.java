package app.organicmaps.car.screens.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import androidx.car.app.HandshakeInfo;
import androidx.car.app.model.Row;
import androidx.car.app.model.SearchTemplate;
import androidx.car.app.testing.ScreenController;
import androidx.car.app.testing.TestCarContext;
import androidx.car.app.versioning.CarAppApiLevels;
import androidx.lifecycle.Lifecycle;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.location.LocationHelper;
import app.organicmaps.sdk.search.SearchEngine;
import app.organicmaps.sdk.search.SearchRecents;
import app.organicmaps.sdk.search.SearchResult;
import app.organicmaps.sdk.util.log.Logger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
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

/// The Android Auto host is played by calls to the search callback, in the orders a dictation can produce.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {SearchScreenTest.Engine.class, SearchScreenTest.Recents.class, SearchScreenTest.Core.class,
                   SearchScreenTest.Sdk.class})
public class SearchScreenTest
{
  private static final List<String> sSearches = new ArrayList<>();
  private static long sTimestamp;

  private MockedStatic<Logger> mLogger;
  private SearchScreen mScreen;
  private ScreenController mController;

  @Before
  public void openSearch()
  {
    sSearches.clear();
    mLogger = mockStatic(Logger.class);
    open("");
  }

  @After
  public void close()
  {
    mController.moveToState(Lifecycle.State.DESTROYED);
    mLogger.close();
  }

  private void open(String query)
  {
    final TestCarContext context = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());
    context.updateHandshakeInfo(new HandshakeInfo("test", CarAppApiLevels.getLatest()));
    final OrganicMaps sdk = mock(OrganicMaps.class);
    when(sdk.getLocationHelper()).thenReturn(mock(LocationHelper.class));
    mScreen = new SearchScreen.Builder(context, sdk, mock(Renderer.class)).setQuery(query).build();
    mController = new ScreenController(mScreen);
    mController.moveToState(Lifecycle.State.RESUMED);
    mController.reset();
  }

  @Test
  public void aDictatedTextIsSearchedAndShown()
  {
    mScreen.onSearchSubmitted("Abbeville");
    assertEquals(List.of("Abbeville"), sSearches);
    answer("Abbeville");
    assertEquals("Abbeville", template().getInitialSearchText());
    assertEquals("Abbeville", firstRow());
  }

  @Test
  public void aTextReceivedWhileTheDictationHidesTheScreenIsSearchedOnReturn()
  {
    mController.moveToState(Lifecycle.State.CREATED);
    mScreen.onSearchSubmitted("Abbeville");
    assertEquals(List.of(), sSearches);
    mController.moveToState(Lifecycle.State.RESUMED);
    assertEquals(List.of("Abbeville"), sSearches);
    answer("Abbeville");
    assertEquals("Abbeville", firstRow());
  }

  @Test
  public void aSearchCutByTheScreenBeingHiddenStartsAgain()
  {
    mScreen.onSearchSubmitted("Abbeville");
    mController.moveToState(Lifecycle.State.CREATED);
    mController.moveToState(Lifecycle.State.RESUMED);
    assertEquals(List.of("Abbeville", "Abbeville"), sSearches);
  }

  @Test
  public void theHostEmptyingItsFieldAfterADictationKeepsTheSearch()
  {
    mScreen.onSearchSubmitted("Abbeville");
    mScreen.onSearchTextChanged("");
    answer("Abbeville");
    assertEquals("Abbeville", template().getInitialSearchText());
    assertEquals("Abbeville", firstRow());
  }

  @Test
  public void noTemplateIsSentWhileTheDriverIsStillSpeaking()
  {
    mScreen.onSearchTextChanged("gare");
    answer("Gare 1");
    mScreen.onSearchTextChanged("gare d'Amiens");
    answer("Gare d'Amiens");
    assertEquals(0, redraws());
    ShadowLooper.idleMainLooper(1100, TimeUnit.MILLISECONDS);
    assertEquals(1, redraws());
    assertEquals("Gare d'Amiens", firstRow());
  }

  /// The order Android Auto really used on the DHU, logged by another project (kalinjul/PowerTrip, pull request 231).
  @Test
  public void aDictationSubmittedBeforeItsEndSearchesTheFinalText()
  {
    mScreen.onSearchTextChanged("gare");
    mScreen.onSearchTextChanged("");
    mScreen.onSearchTextChanged("gare de");
    mScreen.onSearchSubmitted("gare de");
    mScreen.onSearchTextChanged("");
    mScreen.onSearchTextChanged("gare de Lille");
    mScreen.onSearchTextChanged("");
    answer("Gare de Lille");
    ShadowLooper.idleMainLooper(1100, TimeUnit.MILLISECONDS);
    assertEquals("gare de Lille", sSearches.get(sSearches.size() - 1));
    assertEquals("Gare de Lille", firstRow());
    assertEquals("gare de Lille", template().getSearchHint());
  }

  @Test
  public void aSpokenOrderSearchesItsPlaceAndStaysShown()
  {
    mScreen.onSearchSubmitted("Emmène-moi à Abbeville");
    assertEquals(List.of("Abbeville"), sSearches);
    assertEquals("Emmène-moi à Abbeville", template().getInitialSearchText());
  }

  /// One microphone only: the one of Android Auto.
  @Test
  public void theSearchHasNoMicrophoneOfItsOwn()
  {
    assertNull(template().getActionStrip());
    mScreen.onSearchSubmitted("Abbeville");
    answer("Abbeville");
    assertEquals(1, template().getActionStrip().getActions().size());
  }

  @Test
  public void partialThenFinalTextRunsOneSearch()
  {
    mScreen.onSearchTextChanged("Abbeville");
    mScreen.onSearchSubmitted("Abbeville");
    assertEquals(List.of("Abbeville"), sSearches);
    assertTrue(redraws() > 0);
  }

  @Test
  public void answersToAnOlderTextAreDropped()
  {
    mScreen.onSearchSubmitted("Amiens");
    final long older = sTimestamp;
    mScreen.onSearchSubmitted("Abbeville");
    mScreen.onResultsUpdate(new SearchResult[] {result("Amiens")}, older);
    answer("Abbeville");
    assertEquals("Abbeville", firstRow());
  }

  @Test
  public void clearingTheTextNeverSendsAnEmptyLoadingTemplate()
  {
    mScreen.onSearchTextChanged("a");
    mScreen.onSearchTextChanged("");
    assertFalse(template().isLoading());
    mScreen.onSearchTextChanged("b");
    assertFalse(template().isLoading());
  }

  @Test
  public void aSearchWithoutAnswerStopsLoading()
  {
    mController.moveToState(Lifecycle.State.DESTROYED);
    open("Abbeville");
    assertTrue(template().isLoading());
    mScreen.onResultsEnd(sTimestamp);
    assertFalse(template().isLoading());
  }

  private SearchTemplate template()
  {
    return (SearchTemplate) mScreen.onGetTemplate();
  }

  private String firstRow()
  {
    return ((Row) template().getItemList().getItems().get(0)).getTitle().toString();
  }

  private int redraws()
  {
    return mController.getTemplatesReturned().size();
  }

  private void answer(String name)
  {
    mScreen.onResultsUpdate(new SearchResult[] {result(name)}, sTimestamp);
  }

  /// A suggestion row: a place row needs the native formatting.
  private static SearchResult result(String name)
  {
    return new SearchResult(name, name, 0, 0, new int[] {}, new int[] {});
  }

  @Implements(SearchEngine.class)
  public static class Engine
  {
    @Implementation
    protected static boolean nativeRunSearch(byte[] query, boolean isCategory, String language, long timestamp,
                                             boolean hasLocation, double lat, double lon)
    {
      sSearches.add(new String(query, StandardCharsets.UTF_8));
      sTimestamp = timestamp;
      return true;
    }

    @Implementation
    protected static void nativeCancelAllSearches()
    {}
  }

  @Implements(SearchRecents.class)
  public static class Recents
  {
    @Implementation
    protected static void refresh()
    {}
  }

  @Implements(Framework.class)
  public static class Core
  {
    @Implementation
    protected static void nativeClearApiPoints()
    {}
  }

  @Implements(OrganicMaps.class)
  public static class Sdk
  {
    @Implementation
    protected static void __staticInitializer__()
    {}
  }
}
