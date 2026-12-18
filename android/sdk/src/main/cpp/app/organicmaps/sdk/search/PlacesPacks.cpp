// VoltNav: JNI of the offline Places packs (libs/search/volt/places.hpp). Conversions only.
#include "app/organicmaps/sdk/core/jni_helper.hpp"

#include "search/volt/places.hpp"

#include <string>
#include <vector>

namespace
{
// Fields separated by U+001F: region, places count, generation date, attribution, file path.
std::string Describe(search::volt::Pack const & p)
{
  char constexpr kSep = '\x1f';
  return p.GetRegion() + kSep + std::to_string(p.GetPlacesCount()) + kSep + p.GetGenerated() + kSep +
         p.GetAttribution() + kSep + p.GetPath();
}
}  // namespace

extern "C"
{
JNIEXPORT jint Java_app_organicmaps_sdk_search_PlacesPacks_nativeLoadDirectory(JNIEnv * env, jclass, jstring dir)
{
  return static_cast<jint>(search::volt::PlacesIndex::Instance().LoadDirectory(jni::ToNativeString(env, dir)));
}

JNIEXPORT void Java_app_organicmaps_sdk_search_PlacesPacks_nativeClear(JNIEnv *, jclass)
{
  search::volt::PlacesIndex::Instance().Clear();
}

JNIEXPORT jobjectArray Java_app_organicmaps_sdk_search_PlacesPacks_nativeGetPacks(JNIEnv * env, jclass)
{
  std::vector<std::string> res;
  for (auto const & p : search::volt::PlacesIndex::Instance().GetPacks())
    res.push_back(Describe(*p));
  return jni::ToJavaStringArray(env, res);
}

JNIEXPORT jstring Java_app_organicmaps_sdk_search_PlacesPacks_nativeInspect(JNIEnv * env, jclass, jstring path)
{
  auto const pack = search::volt::Pack::Open(jni::ToNativeString(env, path));
  return pack ? jni::ToJavaString(env, Describe(*pack)) : nullptr;
}
}
