package app.organicmaps.settings;

import android.os.Bundle;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.XmlRes;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceScreen;
import androidx.recyclerview.widget.RecyclerView;
import app.organicmaps.R;
import app.organicmaps.util.WindowInsetUtils.ScrollableContentInsetsListener;
import fr.hexoria.volt.app.ui.VoltSettingsCards;

abstract class BaseXmlSettingsFragment extends PreferenceFragmentCompat
{
  protected abstract @XmlRes int getXmlResources();

  @NonNull
  public <T extends Preference> T getPreference(@NonNull CharSequence key)
  {
    final T pref = findPreference(key);
    if (pref == null)
      throw new RuntimeException("Can't get preference by key: " + key);
    return pref;
  }
  // Whole XML tree, so callbacks can bind keys that live on another (nested) screen than the shown one.
  @Nullable
  private PreferenceScreen mTree;

  @Override
  public void onCreatePreferences(Bundle bundle, String root)
  {
    mTree = getPreferenceManager().inflateFromResource(requireContext(), getXmlResources(), null);
    setPreferenceScreen(root == null ? mTree : mTree.findPreference(root));
  }

  @Nullable
  @Override
  public <T extends Preference> T findPreference(@NonNull CharSequence key)
  {
    return mTree != null ? mTree.findPreference(key) : super.findPreference(key);
  }

  @Override
  public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState)
  {
    super.onViewCreated(view, savedInstanceState);
    view.setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.bg_window));
    RecyclerView recyclerView = getListView();
    VoltSettingsCards.install(this);
    ViewCompat.setOnApplyWindowInsetsListener(recyclerView, new ScrollableContentInsetsListener(recyclerView));
  }

  protected SettingsActivity getSettingsActivity()
  {
    return (SettingsActivity) requireActivity();
  }
}
