package app.organicmaps.car.screens.search;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

public class VoltCarVoiceTest
{
  @Test
  public void theOfflineRecognizerIsUsedOnlyForALanguageItHas()
  {
    assertTrue(VoltCarVoice.speaks(List.of("en-US", "fr-FR"), "fr-FR"));
    assertTrue(VoltCarVoice.speaks(List.of("fr_CA"), "fr-FR"));
    assertFalse(VoltCarVoice.speaks(List.of("en-US", "frr"), "fr-FR"));
    assertFalse(VoltCarVoice.speaks(List.of(), "fr-FR"));
  }
}
