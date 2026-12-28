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
import app.organicmaps.sdk.car.R;
import app.organicmaps.sdk.car.renderer.DrawnTrip;
import app.organicmaps.sdk.car.renderer.DrawnTripView;
import app.organicmaps.sdk.car.renderer.TripBadge;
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

/// The trip with the battery on arrival, really drawn. VOLT_BADGES=<folder> in the environment keeps the pictures.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-xhdpi")
public class VoltDrawnTripViewTest
{
  private static final int GREEN = 0xFF35C46A;

  private final DrawnTripView mView = new DrawnTripView(RuntimeEnvironment.getApplication(), null);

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
      new TripBadge(TripBadge.Kind.CHARGING_STOP, 0, "15 %", "Borne, 85 km", GREEN, 0xFFFFFFFF);

  private static DrawnTrip trip(DrawnTrip.Notice notice, boolean dark, TripBadge... batteries)
  {
    return new DrawnTrip(notice, "10:52", "32 min · 24 km", List.of(batteries), dark);
  }

  private Bitmap draw(TripBadge... batteries)
  {
    mView.setTrip(trip(null, true, batteries));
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
  public void theCardIsSmallerWithoutABatteryAndGoneWithoutATrip()
  {
    assertEquals(View.GONE, mView.getVisibility());
    final Bitmap full = draw(arrival(48));
    assertEquals(View.VISIBLE, mView.getVisibility());
    final Bitmap plain = draw();
    assertEquals(0, count(plain, GREEN));
    assertEquals(full.getHeight(), plain.getHeight());
    assertTrue(plain.getWidth() < full.getWidth());
    mView.setTrip(null);
    assertEquals(View.GONE, mView.getVisibility());
  }

  /// The hour is what the driver looks for: the battery is smaller. The whole card leaves the map to be seen.
  @Test
  public void theBatteryIsSmallerThanTheHourOfArrival()
  {
    final Bitmap full = draw(arrival(48));
    final TextView hour = mView.findViewById(R.id.volt_trip_arrival);
    final TextView battery = mView.findViewById(R.id.volt_trip_battery_value);
    assertTrue(battery.getTextSize() < hour.getTextSize());
    final float density = mView.getResources().getDisplayMetrics().density;
    assertTrue(full.getHeight() / density + " dp", full.getHeight() / density <= 80);
    assertTrue(full.getWidth() / density + " dp", full.getWidth() / density <= 320);
  }

  /// The hour is looked for at one place: a second battery is on its right, a notice above.
  @Test
  public void theHourOfArrivalNeverMoves()
  {
    final Bitmap one = draw(arrival(48));
    final int left = hourLeft();
    final int fromBottom = one.getHeight() - hourTop();
    for (DrawnTrip trip : List.of(trip(null, true), trip(null, true, CHARGER, arrival(42)),
                                  trip(new DrawnTrip.Notice("Position perdue", GREEN), true, arrival(48))))
    {
      mView.setTrip(trip);
      final Bitmap other = draw(mView);
      assertEquals(left, hourLeft());
      assertEquals(fromBottom, other.getHeight() - hourTop());
    }
  }

  private int hourLeft()
  {
    return offset().left;
  }

  private int hourTop()
  {
    return offset().top;
  }

  private Rect offset()
  {
    final Rect place = new Rect();
    mView.offsetDescendantRectToMyCoords(mView.findViewById(R.id.volt_trip_arrival), place);
    return place;
  }

  @Test
  public void picturesAreKeptOnDemand() throws IOException
  {
    final String folder = System.getenv("VOLT_BADGES");
    if (folder == null)
      return;
    for (boolean dark : new boolean[] {true, false})
    {
      for (int level : new int[] {48, 12, 3})
        keep(folder, level + "", trip(null, dark, battery(level, dark)));
      final CarTripText stop = new CarTripText.ChargingStop(85L, CarTripText.OriginTag.MEASURED);
      final NextStop next = new NextStop("Lidl", 85.0, null, 15.0, null);
      final List<TripBadge> both = VoltCarTrip.toBadges(RuntimeEnvironment.getApplication(), stop, next, 42.0, dark);
      keep(folder, "borne", new DrawnTrip(null, "12:40", "2 h 20 · 190 km", both, dark));
      keep(folder, "thermique", trip(null, dark));
      keep(folder, "alerte", trip(new DrawnTrip.Notice("Recharge nécessaire", dark ? 0xFFFF7B72 : 0xFFC62828), dark));
    }
  }

  private static TripBadge battery(int level, boolean dark)
  {
    final CarTripText text = new CarTripText.Arrival(level, level < 15, CarTripText.OriginTag.MEASURED);
    return VoltCarTrip.toBadges(RuntimeEnvironment.getApplication(), text, null, null, dark).get(0);
  }

  private void keep(String folder, String name, DrawnTrip trip) throws IOException
  {
    mView.setTrip(trip);
    final File file = new File(folder, (trip.dark() ? "nuit" : "jour") + name + ".png");
    try (FileOutputStream out = new FileOutputStream(file))
    {
      draw(mView).compress(Bitmap.CompressFormat.PNG, 100, out);
    }
  }
}
