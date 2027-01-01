package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import app.organicmaps.car.util.LevelTile;
import app.organicmaps.sdk.car.R;
import app.organicmaps.sdk.car.renderer.TripBadge;
import app.organicmaps.sdk.car.renderer.TripBadgesView;
import fr.hexoria.volt.ev.CarTripText;
import fr.hexoria.volt.ev.nav.NextStop;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/// The batteries beside the trip card, really drawn. VOLT_BADGES=<folder> in the environment keeps the pictures.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-xhdpi")
public class VoltTripBadgesViewTest
{
  private static final int GREEN = 0xFF35C46A;

  private final TripBadgesView mView = new TripBadgesView(RuntimeEnvironment.getApplication(), null);

  @Before
  public void setUp()
  {
    mView.setLayoutParams(
        new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
  }

  private static TripBadge arrival(int level)
  {
    return new TripBadge(TripBadge.Kind.ARRIVAL, level, level + " %", "À l'arrivée", GREEN, 0xFFFFFFFF);
  }

  private static final TripBadge CHARGER =
      new TripBadge(TripBadge.Kind.CHARGING_STOP, 0, "15 %", "Borne dans 85 km", GREEN, 0xFFFFFFFF);

  private Bitmap draw(TripBadge... badges)
  {
    mView.setBadges(List.of(badges));
    return draw(mView);
  }

  private static Bitmap draw(View view)
  {
    view.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
    view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
    final Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
    view.draw(new Canvas(bitmap));
    return bitmap;
  }

  private static int count(Bitmap bitmap, int color)
  {
    int count = 0;
    for (int x = 0; x < bitmap.getWidth(); ++x)
      for (int y = 0; y < bitmap.getHeight(); ++y)
        if (bitmap.getPixel(x, y) == color)
          ++count;
    return count;
  }

  @Test
  public void theGaugeFollowsTheLevel()
  {
    final int low = count(draw(arrival(8)), GREEN);
    final int half = count(draw(arrival(48)), GREEN);
    final int full = count(draw(arrival(100)), GREEN);
    assertTrue(low + " " + half + " " + full, 0 < low && low < half && half < full);
    // A level above 100 % stays inside the gauge.
    assertEquals(full, count(draw(arrival(130)), GREEN));
  }

  @Test
  public void nothingIsDrawnWithoutABattery()
  {
    assertEquals(View.GONE, mView.getVisibility());
    draw(arrival(48));
    assertEquals(View.VISIBLE, mView.getVisibility());
    mView.setBadges(List.of());
    assertEquals(View.GONE, mView.getVisibility());
  }

  /// As high as the host's trip card in every case, and never wider than the room CardsPlace asks for, speed sign and
  /// gaps included.
  @Test
  public void theCardKeepsItsHeightAndLeavesRoomForTheSpeed()
  {
    final TripBadge far =
        new TripBadge(TripBadge.Kind.CHARGING_STOP, 0, "SIM 15 %", "Borne dans 385 km", GREEN, 0xFFFFFFFF);
    final float density = mView.getResources().getDisplayMetrics().density;
    for (TripBadge[] badges : new TripBadge[][] {{arrival(48)}, {CHARGER, arrival(42)}, {far, arrival(100)}})
    {
      final Bitmap card = draw(badges);
      assertEquals(88, card.getHeight() / density, 0.5);
      assertTrue(card.getWidth() / density + " dp", card.getWidth() / density <= 430 - 74 - 12);
    }
  }

  @Test
  public void picturesAreKeptOnDemand() throws IOException
  {
    final String folder = System.getenv("VOLT_BADGES");
    if (folder == null)
      return;
    for (int level : new int[] {48, 12, 3})
      keep(folder, level + "", new CarTripText.Arrival(level, level < 15, CarTripText.OriginTag.MEASURED), null);
    keep(folder, "borne", new CarTripText.ChargingStop(85L, CarTripText.OriginTag.MEASURED),
         new NextStop("Lidl", 85.0, null, 15.0, null));
    for (int level : new int[] {100, 57, 12, 3})
    {
      try (FileOutputStream out = new FileOutputStream(new File(folder, "tuile-" + level + ".png")))
      {
        LevelTile.draw(level).compress(Bitmap.CompressFormat.PNG, 100, out);
      }
    }
  }

  private void keep(String folder, String name, CarTripText text, NextStop next) throws IOException
  {
    mView.setBadges(VoltCarTrip.toBadges(RuntimeEnvironment.getApplication(), text, next, 42.0));
    try (FileOutputStream out = new FileOutputStream(new File(folder, "pastille-" + name + ".png")))
    {
      draw(mView).compress(Bitmap.CompressFormat.PNG, 100, out);
    }
  }
}
