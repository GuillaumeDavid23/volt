#include "search/volt/places_merge.hpp"

#include "geometry/distance_on_sphere.hpp"
#include "geometry/mercator.hpp"

#include "base/string_utils.hpp"

#include <algorithm>
#include <optional>

namespace search
{
namespace volt
{
namespace
{
double constexpr kDuplicateDistanceM = 100.0;
double constexpr kInsertMargin = 0.05;

std::vector<std::string> Tokens(std::string const & s)
{
  return SplitTokens(FoldForSearch(s));
}
}  // namespace

Result MakeResult(ScoredPlace const & sp)
{
  auto const & p = sp.m_place;
  Result r(mercator::FromLatLon(p.m_latLon), p.m_name);
  r.SetType(Result::Type::VoltPlace);
  std::string address = p.m_address;
  if (!p.m_city.empty())
    address += (address.empty() ? "" : ", ") + p.m_city;
  r.SetAddress(std::move(address));
  // "Category • sources • to be checked": a pack place is never shown as verified unless SIRENE confirms it.
  std::string desc = p.m_label;
  for (auto const * part : {&p.m_sources, &sp.m_unverifiedLabel})
    if (!part->empty())
      desc += (desc.empty() ? "" : " • ") + *part;
  r.SetVoltPlaceDescription(std::move(desc));
  return r;
}

double ScoreNativeResult(Result const & result, std::vector<std::string> const & queryTokens,
                         std::optional<m2::PointD> const & pivot)
{
  auto const nameTokens = Tokens(result.GetString());
  auto allTokens = nameTokens;
  for (auto const & t : Tokens(result.GetAddress() + " " + result.GetLocalizedFeatureType()))
    allTokens.push_back(t);
  double score = 0.6 * TokenScore(queryTokens, allTokens) + 0.4 * TokenScore(queryTokens, nameTokens);
  if (pivot && result.HasPoint())
  {
    double const d = ms::DistanceOnEarth(mercator::ToLatLon(*pivot), mercator::ToLatLon(result.GetFeatureCenter()));
    score /= 1.0 + d / 1000.0 / kDistanceHalfScoreKm;
  }
  return score;
}

void MergePlaces(std::string const & query, std::vector<ScoredPlace> const & places,
                 std::optional<m2::PointD> const & pivot, Results & results)
{
  if (places.empty())
    return;
  auto const queryTokens = Tokens(query);

  std::vector<double> nativeScores;
  nativeScores.reserve(results.GetCount());
  for (auto const & r : results)
    nativeScores.push_back(r.GetResultType() == Result::Type::Feature ? ScoreNativeResult(r, queryTokens, pivot) : 2.0);

  size_t added = 0;
  for (auto const & sp : places)
  {
    if (added >= kMaxPlacesInResults || sp.m_textScore < kMinPlaceTextScore)
      continue;
    auto const name = FoldForSearch(sp.m_place.m_name);
    bool const duplicate = std::any_of(results.begin(), results.end(), [&](Result const & r)
    {
      if (!r.HasPoint() || r.IsSuggest())
        return false;
      if (ms::DistanceOnEarth(mercator::ToLatLon(r.GetFeatureCenter()), sp.m_place.m_latLon) > kDuplicateDistanceM)
        return false;
      return NamesMatch(FoldForSearch(r.GetString()), name);
    });
    if (duplicate)
      continue;

    // Insert before the first native feature result that scores clearly lower; keep the native order.
    size_t pos = nativeScores.size();
    for (size_t i = 0; i < nativeScores.size(); ++i)
    {
      if (sp.m_score > nativeScores[i] + kInsertMargin)
      {
        pos = i;
        break;
      }
    }
    // A place scoring lower than everything goes after the native results, still sorted by its own score.
    results.InsertResultAt(pos, MakeResult(sp));
    nativeScores.insert(nativeScores.begin() + pos, sp.m_score);
    ++added;
  }
}

namespace
{
// The map names an unnamed address "street, number" or "number, street" (ReverseGeocoder::FormatStreetHN).
bool HasHouseNumber(std::string const & name)
{
  auto const parts = strings::Tokenize(name, ",");
  auto const startsWithDigit = [](std::string_view p)
  {
    strings::Trim(p);
    return !p.empty() && strings::IsASCIIDigit(p.front());
  };
  return parts.size() >= 2 && (startsWithDigit(parts.front()) || startsWithDigit(parts.back()));
}
}  // namespace

Result MakeResult(AddressMatch const & a)
{
  Result r(mercator::FromLatLon(a.m_latLon), a.m_numberText + " " + a.m_street);
  r.SetType(Result::Type::VoltPlace);
  std::string address = a.m_city;
  if (!a.m_postcode.empty())
    address = std::string(strings::Tokenize(a.m_postcode, " ").front()) + " " + address;
  r.SetAddress(std::move(address));
  r.SetVoltPlaceDescription(std::string(a.m_label));
  return r;
}

void MergeAddresses(std::vector<AddressMatch> const & addresses, Results & results)
{
  if (addresses.empty())
    return;
  double const bestScore =
      std::max_element(addresses.begin(), addresses.end(), [](AddressMatch const & a, AddressMatch const & b) {
    return a.m_score < b.m_score;
  })->m_score;
  // A native result is the same address only if it carries a house number: a street or a town next to the
  // address is not.
  auto const sameNative = [&results](AddressMatch const & a) -> std::optional<size_t>
  {
    for (size_t i = 0; i < results.GetCount(); ++i)
    {
      auto const & r = results[i];
      if (r.HasPoint() && !r.IsSuggest() && HasHouseNumber(r.GetString()) &&
          ms::DistanceOnEarth(mercator::ToLatLon(r.GetFeatureCenter()), a.m_latLon) <= kSameAddressDistanceM)
        return i;
    }
    return {};
  };
  size_t added = 0;
  bool first = true;
  for (auto const & a : addresses)
  {
    if (added >= kMaxAddressesInResults)
      break;
    if (!a.m_numberFound || a.m_coverage < kMinAddressCoverage || a.m_score < bestScore - kMaxAddressScoreGap)
      continue;
    if (auto const i = sameNative(a))
    {
      // The map has the best address too, maybe below a town or a street: brought to the top.
      if (first && *i > added)
        results.MoveResultToFront(*i);
      first = false;
      ++added;
      continue;
    }
    results.InsertResultAt(added, MakeResult(a));
    first = false;
    ++added;
  }
}
}  // namespace volt
}  // namespace search
