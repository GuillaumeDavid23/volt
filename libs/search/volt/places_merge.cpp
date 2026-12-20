#include "search/volt/places_merge.hpp"

#include "geometry/distance_on_sphere.hpp"
#include "geometry/mercator.hpp"

#include <algorithm>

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
  size_t added = 0;
  for (auto const & a : addresses)
  {
    if (added >= kMaxAddressesInResults)
      break;
    if (!a.m_numberFound || a.m_coverage < kMinAddressCoverage)
      continue;
    bool const known = std::any_of(results.begin(), results.end(), [&a](Result const & r)
    {
      return r.HasPoint() && !r.IsSuggest() &&
             ms::DistanceOnEarth(mercator::ToLatLon(r.GetFeatureCenter()), a.m_latLon) <= kSameAddressDistanceM;
    });
    if (known)
      continue;
    results.InsertResultAt(added, MakeResult(a));
    ++added;
  }
}
}  // namespace volt
}  // namespace search
