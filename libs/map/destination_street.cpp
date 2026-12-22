#include "map/destination_street.hpp"

#include "search/reverse_geocoder.hpp"

#include "indexer/data_source.hpp"
#include "indexer/feature.hpp"
#include "indexer/scales.hpp"
#include "indexer/search_string_utils.hpp"

#include "geometry/mercator.hpp"

#include "base/stl_helpers.hpp"
#include "base/string_utils.hpp"

#include <algorithm>
#include <memory>

namespace destination_street
{
namespace
{
// Longer than the visible part of the street at the zoom of an arrival.
double constexpr kRadiusM = 300.0;

bool IsHouseNumber(std::string_view token)
{
  // Five digits are a postcode.
  size_t constexpr kMaxDigits = 4;
  size_t const digits = std::min(token.find_first_not_of("0123456789"), token.size());
  // "12", "12b", "12-14", "12/3".
  return digits > 0 && digits <= kMaxDigits && token.size() <= digits + 5 &&
         (token.size() <= digits + 1 || token[digits] == '-' || token[digits] == '/');
}

bool IsNumberSuffix(std::string_view token)
{
  return token.size() == 1 || strings::EqualAsciiNoCase(token, "bis") || strings::EqualAsciiNoCase(token, "ter") ||
         strings::EqualAsciiNoCase(token, "quater");
}
}  // namespace

std::string GetStreetOfAddress(std::string_view text)
{
  std::string result;
  strings::Tokenize(text, ",\n", [&result](std::string_view part)
  {
    auto const tokens = strings::Tokenize<std::string>(part, " ");
    if (!result.empty() || tokens.size() < 2)
      return;

    size_t first = 0;
    size_t last = tokens.size();
    if (IsHouseNumber(tokens.front()))
    {
      ++first;
      if (tokens.size() > 2 && IsNumberSuffix(tokens[1]))
        ++first;
    }
    else if (IsHouseNumber(tokens.back()))
      --last;
    else
      return;

    result = strings::JoinStrings(tokens.begin() + first, tokens.begin() + last, " ");
  });
  return result;
}

std::vector<FeatureID> FindHouseNumbers(DataSource const & dataSource, m2::PointD const & destination,
                                        std::string_view address)
{
  auto const streetName = GetStreetOfAddress(address);
  if (streetName.empty())
    return {};

  search::ReverseGeocoder const geocoder(dataSource);
  std::vector<FeatureID> result;
  std::vector<std::shared_ptr<MwmInfo>> infos;
  dataSource.GetMwmsInfo(infos);
  for (auto const & info : infos)
  {
    if (info->GetType() != MwmInfo::COUNTRY || !info->m_bordersRect.IsPointInside(destination))
      continue;

    MwmSet::MwmId const mwmId(info);
    auto const streets = geocoder.GetNearbyStreets(mwmId, destination);
    // A street is made of several features, and a house refers to one of them.
    std::vector<FeatureID> streetIds;
    for (bool const ignoreStreetSynonyms : {false, true})
    {
      auto const key = search::GetStreetNameAsKey(streetName, ignoreStreetSynonyms);
      for (auto const & street : streets)
        if (!key.empty() && search::GetStreetNameAsKey(street.GetDefaultName(), ignoreStreetSynonyms) == key)
          streetIds.push_back(street.m_id);
      // "Rue de l'Abbaye" must not bring the numbers of "Place de l'Abbaye" when both exist.
      if (!streetIds.empty())
        break;
    }
    if (streetIds.empty())
      continue;

    dataSource.ForEachInRect([&](FeatureType & ft)
    {
      FeatureID streetId;
      if (ft.GetID().m_mwmId == mwmId && !ft.GetHouseNumber().empty() &&
          geocoder.GetOriginalStreetByHouse(ft, streetId) && base::IsExist(streetIds, streetId))
        result.push_back(ft.GetID());
    }, mercator::RectByCenterXYAndSizeInMeters(destination, kRadiusM), scales::GetUpperScale());
  }

  base::SortUnique(result);
  return result;
}
}  // namespace destination_street
