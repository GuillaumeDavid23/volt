#include "app/organicmaps/sdk/core/jni_helper.hpp"

#include "app/organicmaps/sdk/Framework.hpp"

#include "indexer/map_style.hpp"

extern "C"
{
JNIEXPORT void Java_app_organicmaps_sdk_MapStyle_nativeSet(JNIEnv *, jclass, jint mapStyle)
{
  auto const val = static_cast<MapStyle>(mapStyle);
  if (val != g_framework->GetMapStyle())
    g_framework->SetMapStyle(val);
}

JNIEXPORT jint Java_app_organicmaps_sdk_MapStyle_nativeGet(JNIEnv *, jclass)
{
  return g_framework->GetMapStyle();
}

JNIEXPORT void Java_app_organicmaps_sdk_MapStyle_nativeMark(JNIEnv *, jclass, jint mapStyle)
{
  auto const val = static_cast<MapStyle>(mapStyle);
  if (val != g_framework->GetMapStyle())
    g_framework->MarkMapStyle(val);
}

JNIEXPORT void Java_app_organicmaps_sdk_MapTheme_nativeSet(JNIEnv *, jclass, jint theme, jboolean isRenderingActive)
{
  auto const val = static_cast<MapTheme>(theme);
  if (val != g_framework->GetMapTheme())
    g_framework->SetMapTheme(val, isRenderingActive);
}

JNIEXPORT jint Java_app_organicmaps_sdk_MapTheme_nativeGet(JNIEnv *, jclass)
{
  return static_cast<jint>(g_framework->GetMapTheme());
}
}
