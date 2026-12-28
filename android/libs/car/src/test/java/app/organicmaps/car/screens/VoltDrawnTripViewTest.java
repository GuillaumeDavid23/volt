package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import app.organicmaps.sdk.car.R;
import app.organicmaps.sdk.car.renderer.DrawnTrip;
import app.organicmaps.sdk.car.renderer.DrawnTripView;
import app.organicmaps.sdk.car.renderer.TripBadge;
import fr.hexoria.volt.ev.CarTripText;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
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
    return new TripBadge(TripBadge.Kind.ARRIVAL, level, level + " %", GREEN, 0xFFFFFFFF);
  }

  private static DrawnTrip trip(TripBadge battery, boolean dark)
  {
    return new DrawnTrip("10:52", "32 min · 24 km", battery, "À l'arrivée", dark);
  }

  private Bitmap draw(TripBadge battery)
  {
    mView.setTrip(trip(battery, true));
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
    final Bitmap plain = draw((TripBadge) null);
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
    assertTrue(full.getHeight() / density + " dp", full.getHeight() / density <= 72);
    assertTrue(full.getWidth() / density + " dp", full.getWidth() / density <= 300);
  }

  @Test
  public void picturesAreKeptOnDemand() throws IOException
  {
    final String folder = System.getenv("VOLT_BADGES");
    if (folder == null)
      return;
    for (boolean dark : new boolean[] {true, false})
      for (int level : new int[] {48, 12, 3})
      {
        final CarTripText text = new CarTripText.Arrival(level, level < 15, CarTripText.OriginTag.MEASURED);
        final TripBadge badge = VoltCarTrip.toBadge(RuntimeEnvironment.getApplication(), text, dark);
        mView.setTrip(trip(badge, dark));
        final String name = (dark ? "nuit" : "jour") + level + ".png";
        try (FileOutputStream out = new FileOutputStream(new File(folder, name)))
        {
          draw(mView).compress(Bitmap.CompressFormat.PNG, 100, out);
        }
      }
  }
}
