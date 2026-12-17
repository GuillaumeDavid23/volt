package app.organicmaps.widget.menu;

import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.res.Resources;
import android.view.View;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import app.organicmaps.R;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.Test;

public class NavMenuTest
{
  @Test
  // Volt: a rounded whole hour shows « 1 h 00 », like the trip panel (Alpha 4 campaign 1: « 9 h » next to « 9 h 01 »).
  public void roundedWholeHourShowsTwoDigitMinutes() throws Exception
  {
    NavMenu menu = mock(NavMenu.class, CALLS_REAL_METHODS);
    AppCompatActivity activity = mock(AppCompatActivity.class);
    Resources resources = mock(Resources.class);
    when(activity.getResources()).thenReturn(resources);
    when(resources.getString(R.string.minute)).thenReturn("min");
    when(resources.getString(R.string.hour)).thenReturn("h");
    setField(menu, "mActivity", activity);
    TextView hours = mock(TextView.class);
    TextView hourUnits = mock(TextView.class);
    TextView minutes = mock(TextView.class);
    TextView minuteUnits = mock(TextView.class);
    setField(menu, "mTimeHourValue", hours);
    setField(menu, "mTimeHourUnits", hourUnits);
    setField(menu, "mTimeMinuteValue", minutes);
    setField(menu, "mTimeMinuteUnits", minuteUnits);
    Method update = NavMenu.class.getDeclaredMethod("updateTimeLeft", int.class);
    update.setAccessible(true);

    update.invoke(menu, 3570);
    verify(hours).setText("1");
    verify(hours).setVisibility(View.VISIBLE);
    verify(hourUnits).setVisibility(View.VISIBLE);
    verify(minutes).setText("00");
    verify(minutes).setVisibility(View.VISIBLE);
    verify(minuteUnits).setVisibility(View.VISIBLE);
  }

  private static void setField(NavMenu menu, String name, Object value) throws Exception
  {
    Field field = NavMenu.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(menu, value);
  }
}
