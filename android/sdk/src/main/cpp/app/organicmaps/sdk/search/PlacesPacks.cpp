// VoltNav: JNI of the offline Places and address packs (libs/search/volt). Conversions only.
#include "app/organicmaps/sdk/core/jni_helper.hpp"

#include "search/volt/addresses.hpp"
#include "search/volt/national_index.hpp"
#include "search/volt/places.hpp"

#include <string>
#include <vector>

namespace
{
char constexpr kSep = '\x1f';

// Fields separated by U+001F: region, count, date, attribution, file path, kind.
std::string Describe(search::volt::Pack const & p)
{
  return p.GetRegion() + kSep + std::to_string(p.GetPlacesCount()) + kSep + p.GetGenerated() + kSep +
         p.GetAttribution() + kSep + p.GetPath() + kSep + p.GetKind();
}

// The date of an address pack is the date of its source batch, the one the user can compare with the BAN.
std::string Describe(search::volt::AddressPack const & p)
{
  return p.GetRegion() + kSep + std::to_string(p.GetAddressesCount()) + kSep + p.GetSourceDate() + kSep +
         p.GetAttribution() + kSep + p.GetPath() + kSep + "addresses";
}
}  // namespace

extern "C"
{
JNIEXPORT jint Java_app_organicmaps_sdk_search_PlacesPacks_nativeLoadDirectory(JNIEnv * env, jclass, jstring dir)
{
  auto const path = jni::ToNativeString(env, dir);
  return static_cast<jint>(search::volt::PlacesIndex::Instance().LoadDirectory(path) +
                           search::volt::AddressIndex::Instance().LoadDirectory(path) +
                           search::volt::NationalIndex::Instance().LoadDirectory(path));
}

JNIEXPORT jboolean Java_app_organicmaps_sdk_search_PlacesPacks_nativeLoadNationalIndex(JNIEnv * env, jclass,
                                                                                       jstring path)
{
  return search::volt::NationalIndex::Instance().Add(jni::ToNativeString(env, path)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void Java_app_organicmaps_sdk_search_PlacesPacks_nativeClear(JNIEnv *, jclass)
{
  search::volt::PlacesIndex::Instance().Clear();
  search::volt::AddressIndex::Instance().Clear();
  search::volt::NationalIndex::Instance().Clear();
}

JNIEXPORT jobjectArray Java_app_organicmaps_sdk_search_PlacesPacks_nativeGetPacks(JNIEnv * env, jclass)
{
  std::vector<std::string> res;
  for (auto const & p : search::volt::PlacesIndex::Instance().GetPacks())
    res.push_back(Describe(*p));
  for (auto const & p : search::volt::AddressIndex::Instance().GetPacks())
    res.push_back(Describe(*p));
  return jni::ToJavaStringArray(env, res);
}

JNIEXPORT jstring Java_app_organicmaps_sdk_search_PlacesPacks_nativeInspect(JNIEnv * env, jclass, jstring path)
{
  auto const file = jni::ToNativeString(env, path);
  if (auto const addresses = search::volt::AddressPack::Open(file))
    return jni::ToJavaString(env, Describe(*addresses));
  if (auto const index = search::volt::NationalIndex::Inspect(file))
    return jni::ToJavaString(env, index->m_country + kSep + std::to_string(index->m_names) + kSep + index->m_generated +
                                      kSep + index->m_attribution + kSep + file + kSep + "places-index");
  auto const pack = search::volt::Pack::Open(file);
  return pack ? jni::ToJavaString(env, Describe(*pack)) : nullptr;
}

JNIEXPORT jobjectArray Java_app_organicmaps_sdk_search_PlacesPacks_nativeAreasEndingQuery(JNIEnv * env, jclass,
                                                                                          jstring query, jint max)
{
  auto const tokens = search::volt::SplitTokens(search::volt::FoldForSearch(jni::ToNativeString(env, query)));
  std::vector<std::string> res;
  for (auto const & a : search::volt::NationalIndex::Instance().AreasEndingQuery(tokens, static_cast<size_t>(max)))
    res.push_back(a.m_name + kSep + a.m_dep + kSep + std::to_string(a.m_center.m_lat) + kSep +
                  std::to_string(a.m_center.m_lon));
  return jni::ToJavaStringArray(env, res);
}
}
