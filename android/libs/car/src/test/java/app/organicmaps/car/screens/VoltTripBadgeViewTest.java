package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import app.organicmaps.sdk.car.renderer.TripBadge;
import app.organicmaps.sdk.car.renderer.TripBadgeView;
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

/// The battery with its flag, really drawn. VOLT_BADGES=<folder> in the environment keeps the pictures.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-xhdpi")
public class VoltTripBadgeViewTest
{
  private static final int GREEN = 0xFF35C46A;

  private final TripBadgeView mView = new TripBadgeView(RuntimeEnvironment.getApplication(), null);

  @Before
  public void setUp()
  {
    mView.setLayoutParams(
        new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
  }

  private static TripBadge arrival(int level)
  {
    return new TripBadge(TripBadge.Kind.ARRIVAL, level, level + " %", GREEN, 0xFFFFFFFF, true);
  }

  private Bitmap draw(TripBadge badge)
  {
    mView.setBadge(badge);
    mView.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
    mView.layout(0, 0, mView.getMeasuredWidth(), mView.getMeasuredHeight());
    final Bitmap bitmap = Bitmap.createBitmap(mView.getWidth(), mView.getHeight(), Bitmap.Config.ARGB_8888);
    mView.draw(new Canvas(bitmap));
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
  public void theBatteryFillsWithTheLevel()
  {
    final int low = count(draw(arrival(8)), GREEN);
    final int half = count(draw(arrival(48)), GREEN);
    final int full = count(draw(arrival(100)), GREEN);
    assertTrue(low + " " + half + " " + full, 0 < low && low < half && half < full);
    // A level above 100 % stays inside the battery.
    assertEquals(full, count(draw(arrival(130)), GREEN));
  }

  @Test
  public void nothingToSayIsNothingDrawn()
  {
    assertEquals(View.GONE, mView.getVisibility());
    mView.setBadge(arrival(48));
    assertEquals(View.VISIBLE, mView.getVisibility());
    assertEquals("48 %", mView.getText().toString());
    mView.setBadge(null);
    assertEquals(View.GONE, mView.getVisibility());
  }

  @Test
  public void picturesAreKeptOnDemand() throws IOException
  {
    final String folder = System.getenv("VOLT_BADGES");
    int index = 0;
    for (TripBadge badge :
         new TripBadge[] {arrival(48), new TripBadge(TripBadge.Kind.ARRIVAL, 8, "8 %", 0xFFFFC83D, 0xFFFFC83D, true),
                          new TripBadge(TripBadge.Kind.CHARGING_STOP, 0, "85 km", GREEN, 0xFFFFFFFF, true),
                          new TripBadge(TripBadge.Kind.ARRIVAL, 48, "48 %", 0xFF14803C, 0xFF12181F, false)})
    {
      final Bitmap bitmap = draw(badge);
      assertTrue(bitmap.getWidth() > bitmap.getHeight());
      if (folder == null)
        continue;
      try (FileOutputStream out = new FileOutputStream(new File(folder, "badge" + index++ + ".png")))
      {
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
      }
    }
  }
}
