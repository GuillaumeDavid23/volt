package app.organicmaps.search;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import android.app.Application;
import android.widget.FrameLayout;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import java.lang.reflect.Field;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InOrder;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

// Regression: pressing the keyboard Search key ("Amiens") collapsed the sheet to its peek height, leaving only
// the search bar on screen, so the results looked gone.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class SearchFragmentControllerSubmitTest
{
  private BottomSheetBehavior<FrameLayout> mBehavior;
  private SearchFragmentController mController;

  @Before
  @SuppressWarnings("unchecked")
  public void setUp() throws Exception
  {
    mBehavior = mock(BottomSheetBehavior.class);
    mController = new SearchFragmentController();
    Field field = SearchFragmentController.class.getDeclaredField("mBottomSheetBehavior");
    field.setAccessible(true);
    field.set(mController, mBehavior);
  }

  @Test
  public void submittingAQueryKeepsTheResultsListVisible()
  {
    mController.onQuerySubmitted();

    verify(mBehavior).setState(BottomSheetBehavior.STATE_HALF_EXPANDED);
    verify(mBehavior, never()).setState(BottomSheetBehavior.STATE_COLLAPSED);
    verify(mBehavior, never()).setState(BottomSheetBehavior.STATE_HIDDEN);
  }

  @Test
  public void submittingAQueryKeepsTheSheetNonHideable()
  {
    mController.onQuerySubmitted();

    // setState() must come before setHideable(false), see SearchFragmentController.showSearchSheet().
    InOrder order = inOrder(mBehavior);
    order.verify(mBehavior).setState(BottomSheetBehavior.STATE_HALF_EXPANDED);
    order.verify(mBehavior).setHideable(false);
  }
}
