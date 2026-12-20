#include "search/volt/places_merge.hpp"

#include "search/volt/national_index.hpp"

#include "indexer/ftypes_matcher.hpp"

#include "opening_hours/opening_hours.hpp"

#include "geometry/distance_on_sphere.hpp"
#include "geometry/mercator.hpp"

#include "base/string_utils.hpp"

#include <algorithm>
#include <cctype>
#include <ctime>
#include <limits>
#include <optional>
#include <string>
#include <string_view>
#include <utility>

namespace search
{
namespace volt
{
namespace
{
// A shop's map point is often its building, the pack's its entrance or its car park: 250 m for the same name.
double constexpr kDuplicateDistanceM = 250.0;
double constexpr kInsertMargin = 0.05;
// Above any pack place: suggestions, addresses and towns named as asked.
double constexpr kPinnedScore = 2.0;
double constexpr kTownNameScore = 0.85;

// Minutes to a transition, capped as the map's results do: the list only tells apart the next hour.
uint16_t MinutesUntil(time_t now, time_t transition)
{
  if (transition <= now)
    return 0;
  auto const minutes = (transition - now) / 60;
  return static_cast<uint16_t>(std::min<time_t>(minutes, std::numeric_limits<uint16_t>::max()));
}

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
  // "Category • to be checked": a pack place is never shown as verified unless SIRENE confirms it. The sources are on
  // its card, not in the list (one line per result).
  std::string desc = p.m_label;
  if (!sp.m_unverifiedLabel.empty())
    desc += (desc.empty() ? "" : " • ") + sp.m_unverifiedLabel;
  r.SetVoltPlaceDescription(std::move(desc));
  r.SetVoltPlaceCategory(std::string(p.m_label));
  // Open or closed only from real hours (OpenStreetMap layer); none, nothing is shown. Device time zone: the packs
  // cover the region the device is in.
  if (!sp.m_openingHours.empty())
  {
    if (osmoh::OpeningHours const oh{sp.m_openingHours}; oh.IsValid())
    {
      time_t const now = time(nullptr);
      auto const info = oh.GetInfo(now);
      if (info.state != osmoh::RuleState::Unknown)
        r.SetOpeningState(info.state == osmoh::RuleState::Open ? osm::Yes : osm::No,
                          MinutesUntil(now, info.nextTimeOpen), MinutesUntil(now, info.nextTimeClosed));
    }
  }
  return r;
}

double ScoreNativeResult(Result const & result, std::vector<std::string> const & queryTokens,
                         std::optional<m2::PointD> const & pivot)
{
  // The type counts as a name, as a pack place's category does: "boulangerie" finds the bakery "Au Bon Pain" as well
  // as the pack's "Boulangerie La Pépite", and distance then orders them. The address names the town.
  auto nameTokens = Tokens(result.GetString());
  for (auto const & t : Tokens(result.GetLocalizedFeatureType()))
    nameTokens.push_back(t);
  auto const townTokens = Tokens(result.GetAddress());
  // A town named as asked stays above the pack: "Amiens" is the city, not the « Hôtel d'Amiens » 2 km away. Its name
  // starts with a typed word, whole or of 3 letters at least: "bk" names neither « Shegaon Bk » nor « Bkrashislung ».
  auto const ownTokens = Tokens(result.GetString());
  bool const startsAsTyped =
      !ownTokens.empty() && std::any_of(queryTokens.begin(), queryTokens.end(), [&](auto const & q)
  { return q == ownTokens.front() || (q.size() >= 3 && TokenScore({q}, {ownTokens.front()}) >= kTownNameScore); });
  if (startsAsTyped && TokenScore(queryTokens, nameTokens) >= kTownNameScore &&
      ftypes::IsLocalityChecker::Instance().GetType(result.GetFeatureType()) != ftypes::LocalityType::None)
    return kPinnedScore;
  double score = PlaceTextScore(queryTokens, nameTokens, townTokens, {});
  // Found by the engine with no word in common: matched by its type ("banque" → Crédit Agricole). As good a match as
  // a pack place whose category is the word; distance orders them.
  if (score == 0)
    score = 1.0;
  std::vector<std::vector<std::string>> townParts;
  for (auto const & part : strings::Tokenize(result.GetAddress(), ","))
    townParts.push_back(Tokens(std::string(part)));
  score *= TownFit(queryTokens, townParts);
  if (pivot && result.HasPoint())
  {
    double const d = ms::DistanceOnEarth(mercator::ToLatLon(*pivot), mercator::ToLatLon(result.GetFeatureCenter()));
    score /= 1.0 + d / 1000.0 / kDistanceHalfScoreKm;
  }
  return score;
}

void PromoteTownsNamedAsTyped(std::string const & query, Results & results)
{
  // Only a commune of the national index: « Manhattan », « Izmir » are the kebab nearby, not the far city.
  auto const queryTokens = Tokens(query);
  auto const & index = NationalIndex::Instance();
  if (queryTokens.empty() || index.IsEmpty() || !index.IsAreaName(strings::JoinStrings(queryTokens, " ")))
    return;
  std::vector<size_t> towns;
  for (size_t i = 0; i < results.GetCount(); ++i)
  {
    auto const & r = results[i];
    if (r.GetResultType() == Result::Type::Feature &&
        ftypes::IsLocalityChecker::Instance().GetType(r.GetFeatureType()) != ftypes::LocalityType::None &&
        Tokens(r.GetString()) == queryTokens)
      towns.push_back(i);
  }
  // Moved last first, each one shifted by the towns already moved in front of it: the engine's order is kept.
  for (size_t k = towns.size(); k > 0; --k)
    results.MoveResultToFront(towns[k - 1] + (towns.size() - k));
}

void MergePlaces(std::string const & query, std::vector<ScoredPlace> const & places,
                 std::optional<m2::PointD> const & pivot, Results & results)
{
  if (places.empty())
    return;
  auto const queryTokens = Tokens(query);

  std::vector<double> nativeScores;
  nativeScores.reserve(results.GetCount());
  std::vector<bool> namedTown;
  for (auto const & r : results)
  {
    bool const feature = r.GetResultType() == Result::Type::Feature;
    nativeScores.push_back(feature ? ScoreNativeResult(r, queryTokens, pivot) : kPinnedScore);
    namedTown.push_back(feature && nativeScores.back() == kPinnedScore);
  }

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
    // Never above a town named as typed, wherever the engine put it: "Eu" is the town before « Europcar ».
    for (size_t i = pos; i < nativeScores.size(); ++i)
      if (namedTown[i])
        pos = i + 1;
    // A place scoring lower than everything goes after the native results, still sorted by its own score.
    results.InsertResultAt(pos, MakeResult(sp));
    nativeScores.insert(nativeScores.begin() + pos, sp.m_score);
    namedTown.insert(namedTown.begin() + pos, false);
    ++added;
  }
}

namespace
{
// A house number folded for comparison: "12 bis", "12bis" and "12B" are the same, "12" and "12 c" are not.
std::string FoldHouseNumber(std::string_view n)
{
  std::string out;
  for (char c : n)
    if (c != ' ')
      out += static_cast<char>(std::tolower(static_cast<unsigned char>(c)));
  for (auto const & [word, letter] : {std::pair<std::string_view, char>{"quater", 'q'}, {"bis", 'b'}, {"ter", 't'}})
    if (auto const at = out.find(word); at != std::string::npos)
      out.replace(at, word.size(), 1, letter);
  return out;
}

// The house number of a native result: the map names an unnamed address "street, number" or "number, street"
// (ReverseGeocoder::FormatStreetHN). Empty when the name carries none.
std::string NativeHouseNumber(std::string const & name)
{
  auto const parts = strings::Tokenize(name, ",");
  if (parts.size() < 2)
    return {};
  for (auto p : {parts.front(), parts.back()})
  {
    strings::Trim(p);
    if (!p.empty() && strings::IsASCIIDigit(p.front()))
      return FoldHouseNumber(p);
  }
  return {};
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
  // A native result is the same address only if it carries the same house number, suffix included: a street or a
  // town next to the address is not, nor the plain 12 next to the 12 C asked for.
  auto const sameNative = [&results](AddressMatch const & a) -> std::optional<size_t>
  {
    auto const number = FoldHouseNumber(a.m_numberText);
    for (size_t i = 0; i < results.GetCount(); ++i)
    {
      auto const & r = results[i];
      if (r.HasPoint() && !r.IsSuggest() && NativeHouseNumber(r.GetString()) == number &&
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
