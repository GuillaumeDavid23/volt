#include "search/volt/places_merge.hpp"

#include "search/volt/national_index.hpp"

#include "indexer/classificator.hpp"
#include "indexer/ftypes_matcher.hpp"

#include "opening_hours/opening_hours.hpp"

#include "geometry/distance_on_sphere.hpp"
#include "geometry/mercator.hpp"

#include "base/string_utils.hpp"

#include <algorithm>
#include <cctype>
#include <ctime>
#include <limits>
#include <numeric>
#include <optional>
#include <set>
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

double constexpr kTypedCommuneSameKm = 20.0;
// A typed town farther than NationalIndex::kNearTownKm goes first only from this population on.
int64_t constexpr kFarTownFirstPopulation = 50000;
// Two rows of one name this close are one place mapped twice (a station and its building).
double constexpr kSamePlaceTwiceM = 300.0;

std::vector<std::string> Tokens(std::string const & s)
{
  return SplitTokens(FoldForSearch(s));
}

// Words of 3 letters or more two names have in common.
size_t SharedWords(std::string const & a, std::string const & b)
{
  auto const ta = Tokens(FoldForSearch(a));
  auto const tb = Tokens(FoldForSearch(b));
  return static_cast<size_t>(std::count_if(ta.begin(), ta.end(), [&](std::string const & t)
  { return t.size() >= 3 && std::find(tb.begin(), tb.end(), t) != tb.end(); }));
}

// A park is hundreds of metres wide, and its pack points are anywhere in it or next to it.
double constexpr kSameParkM = 1000.0;
// Named exactly the same in the same town: a badly placed point of it.
double constexpr kSameParkInTownM = 3000.0;

// The words that name a park, without its kind, its town and the articles: « Rennes Jardin du Thabor » is "thabor".
std::vector<std::string> ParkWords(std::string const & name, std::string const & city)
{
  static std::set<std::string> const kKinds = {"parc",    "jardin", "jardins",   "square", "park", "garden",
                                               "gardens", "public", "botanique", "des",    "les",  "the"};
  auto const town = Tokens(city);
  auto words = Tokens(name);
  std::erase_if(words, [&](std::string const & w)
  { return w.size() < 3 || kKinds.contains(w) || std::find(town.begin(), town.end(), w) != town.end(); });
  std::sort(words.begin(), words.end());
  return words;
}

// |place| is another point of the map's park |r|.
bool IsSamePark(Result const & r, Place const & place)
{
  if (r.GetResultType() != Result::Type::Feature)
    return false;
  static uint32_t const kPark = classif().GetTypeByPath({"leisure", "park"});
  static uint32_t const kGarden = classif().GetTypeByPath({"leisure", "garden"});
  if (auto const type = ftype::Trunc(r.GetFeatureType(), 2); type != kPark && type != kGarden)
    return false;
  auto const words = ParkWords(r.GetString(), place.m_city);
  if (words.empty() || words != ParkWords(place.m_name, place.m_city))
    return false;
  double const distance = ms::DistanceOnEarth(mercator::ToLatLon(r.GetFeatureCenter()), place.m_latLon);
  if (distance <= kSameParkM)
    return true;
  auto const address = strings::Tokenize(r.GetAddress(), ",");
  return distance <= kSameParkInTownM && Tokens(r.GetString()) == Tokens(place.m_name) && !place.m_city.empty() &&
         !address.empty() && Tokens(std::string(address.front())) == Tokens(place.m_city);
}
}  // namespace

Result MakeResult(ScoredPlace const & sp)
{
  auto const & p = sp.m_place;
  Result r(mercator::FromLatLon(p.m_latLon), p.m_name);
  r.SetType(Result::Type::VoltPlace);
  std::string address = p.m_address;
  // The pack's address often ends with its town already ("38200 Vienne"): the town is not repeated.
  if (!p.m_city.empty() && !FoldForSearch(address).ends_with(FoldForSearch(p.m_city)))
    address += (address.empty() ? "" : ", ") + p.m_city;
  r.SetAddress(std::move(address));
  // "Category • to be checked": a pack place is never shown as verified unless SIRENE confirms it. The sources are on
  // its card, not in the list (one line per result).
  auto const & category = p.m_displayLabel.empty() ? p.m_label : p.m_displayLabel;
  std::string desc = category;
  if (!sp.m_unverifiedLabel.empty())
  {
    // The pack's own text in its language, else ours.
    auto const lang = AppLanguage();
    auto const translated = Translate(UiText::Unverified, lang);
    std::string const unverified =
        lang == sp.m_packLanguage || translated.empty() ? sp.m_unverifiedLabel : std::string(translated);
    desc += (desc.empty() ? "" : " • ") + unverified;
  }
  r.SetVoltPlaceDescription(std::move(desc));
  r.SetVoltPlaceCategory(std::string(category));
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
                         std::optional<m2::PointD> const & pivot, std::optional<TownReading> const & town,
                         std::vector<uint32_t> const & categoryTypes, double typeOnlyFactor)
{
  // The type counts as a name, as a pack place's category does: "boulangerie" finds the bakery "Au Bon Pain" as well
  // as the pack's "Boulangerie La Pépite", and distance then orders them. The address names the town.
  auto nameTokens = Tokens(result.GetString());
  for (auto const & t : Tokens(result.GetLocalizedFeatureType()))
    nameTokens.push_back(t);
  auto const townTokens = Tokens(result.GetAddress());
  // Of a category typed ("gare" → railway station): its words name it, whatever the type's translation, as a pack
  // place's category does. The station « Vienne » is the "gare" of "gare vienne".
  bool const ofCategory = result.GetResultType() == Result::Type::Feature &&
                          std::any_of(categoryTypes.begin(), categoryTypes.end(), [&](uint32_t t)
  { return ftype::Trunc(result.GetFeatureType(), ftype::GetLevel(t)) == t; });
  if (ofCategory)
  {
    for (auto const & q : town && !town->m_rest.empty() ? town->m_rest : queryTokens)
      if (std::find(townTokens.begin(), townTokens.end(), q) == townTokens.end())
        nameTokens.push_back(q);
  }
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
    score = typeOnlyFactor;
  std::vector<std::vector<std::string>> townParts;
  for (auto const & part : strings::Tokenize(result.GetAddress(), ","))
    townParts.push_back(Tokens(std::string(part)));
  score *= TownFit(queryTokens, townParts);
  if (pivot && result.HasPoint())
  {
    double const d = ms::DistanceOnEarth(mercator::ToLatLon(*pivot), mercator::ToLatLon(result.GetFeatureCenter()));
    score /= 1.0 + d / 1000.0 / kDistanceHalfScoreKm;
  }
  // The query read as its rest around the commune it names, as for the pack places (PlacesIndex::Search): "gare
  // angers" is the station of Angers wherever the user is.
  if (town && !town->m_rest.empty() && result.HasPoint())
  {
    auto const at = mercator::ToLatLon(result.GetFeatureCenter());
    double nearest = std::numeric_limits<double>::max();
    for (auto const & c : town->m_centers)
      nearest = std::min(nearest, ms::DistanceOnEarth(at, c));
    // Only for a name that matches what is asked: « Rue de Misery » is in the town, not a gendarmerie, and
    // « Eurotunnel » only looks like "euromaster".
    if (double const text = PlaceTextScore(town->m_rest, nameTokens, townTokens, {});
        text >= kMinPlaceTextScore && nearest <= kTownReadingRadiusKm * 1000)
    {
      // Of the category asked, as the packs' places of that category around the town are (SearchGeneric): the
      // station of Vienne is not below the packs' stations of the suburbs.
      double const halfKm = ofCategory ? kDistanceHalfScoreKm : kTownReadingHalfScoreKm;
      score = std::max(score, text / (1.0 + nearest / 1000.0 / halfKm));
    }
  }
  return score;
}

// A town's name without the other name the maps add: « Le Havre (Havre-de-Grâce) » is « Le Havre ».
std::string WithoutAltName(std::string const & name)
{
  auto const at = name.find(" (");
  return at != std::string::npos && name.ends_with(")") ? name.substr(0, at) : name;
}

std::string WithoutPostcodeOfTown(std::string const & query)
{
  // "le havre 76600" is the town: the postcode of its département only says which one.
  auto const tokens = Tokens(query);
  auto const isPostcode = [](std::string const & t)
  { return t.size() == 5 && std::all_of(t.begin(), t.end(), [](char c) { return c >= '0' && c <= '9'; }); };
  if (tokens.size() < 2 || std::count_if(tokens.begin(), tokens.end(), isPostcode) != 1)
    return query;
  std::vector<std::string> rest;
  std::string code;
  for (auto const & t : tokens)
    (isPostcode(t) ? code : rest.emplace_back()) = t;
  auto const & index = NationalIndex::Instance();
  auto const name = strings::JoinStrings(rest, " ");
  if (index.IsEmpty() || !index.IsAreaName(name))
    return query;
  for (auto const & a : index.CommunesStartingWith(name, 50))
    if (Tokens(a.m_name) == rest && !a.m_dep.empty() && code.starts_with(a.m_dep))
      return name;
  return query;
}

void PromoteTownsNamedAsTyped(std::string const & query, Results & results, std::optional<m2::PointD> const & pivot)
{
  // Only a commune of the national index: « Manhattan », « Izmir » are the kebab nearby, not the far city.
  auto const queryTokens = Tokens(query);
  auto const & index = NationalIndex::Instance();
  if (queryTokens.empty() || index.IsEmpty() || !index.IsAreaName(strings::JoinStrings(queryTokens, " ")))
    return;
  std::optional<ms::LatLon> const user = pivot ? std::optional<ms::LatLon>(mercator::ToLatLon(*pivot)) : std::nullopt;
  auto const distanceM = [&](Result const & r)
  { return ms::DistanceOnEarth(*user, mercator::ToLatLon(r.GetFeatureCenter())); };
  // A hamlet away from the user is not what a name typed near its namesake street means: "saint gilles" near « Rue
  // Saint-Gilles » is not the hamlet 110 km away. A commune of that name ("gap", "dax") still goes first.
  auto const farAndSmall = [&](Result const & r)
  {
    if (!user || !r.HasPoint() || distanceM(r) <= kTypedCommuneSameKm * 1000)
      return false;
    auto const at = mercator::ToLatLon(r.GetFeatureCenter());
    auto const communes = index.CommunesStartingWith(strings::JoinStrings(queryTokens, " "), 50);
    return std::none_of(communes.begin(), communes.end(), [&](NamedArea const & a)
    { return Tokens(a.m_name) == queryTokens && ms::DistanceOnEarth(at, a.m_center) <= kTypedCommuneSameKm * 1000; });
  };
  std::vector<size_t> towns;
  std::vector<size_t> others;
  std::vector<bool> farSmall(results.GetCount(), false);
  for (size_t i = 0; i < results.GetCount(); ++i)
  {
    auto const & r = results[i];
    bool const town = r.GetResultType() == Result::Type::Feature &&
                      ftypes::IsLocalityChecker::Instance().GetType(r.GetFeatureType()) != ftypes::LocalityType::None &&
                      Tokens(WithoutAltName(r.GetString())) == queryTokens;
    farSmall[i] = town && farAndSmall(r);
    (town && !farSmall[i] ? towns : others).push_back(i);
  }
  if (towns.empty() && std::find(farSmall.begin(), farSmall.end(), true) == farSmall.end())
    return;
  // The towns first, in the engine's order.
  std::vector<size_t> order = towns;
  order.insert(order.end(), others.begin(), others.end());
  // A far small one comes after the places near the user named with every word typed, at most fourth.
  auto const nearNamed = [&](size_t i)
  {
    auto const & r = results[i];
    if (farSmall[i] || !r.HasPoint() || r.IsSuggest() || distanceM(r) > NationalIndex::kNearTownKm * 1000)
      return false;
    auto const t = Tokens(r.GetString());
    return std::all_of(queryTokens.begin(), queryTokens.end(),
                       [&](std::string const & w) { return std::find(t.begin(), t.end(), w) != t.end(); });
  };
  for (size_t p = 0; p < std::min<size_t>(3, order.size()); ++p)
  {
    if (!farSmall[order[p]])
      continue;
    for (size_t q = p; q < 3 && q + 1 < order.size() && nearNamed(order[q + 1]); ++q)
      std::swap(order[q], order[q + 1]);
  }
  results.Reorder(order);
}

Result CommuneResult(NamedArea const & a)
{
  Result r(mercator::FromLatLon(a.m_center), std::string(a.m_name));
  r.SetType(Result::Type::VoltPlace);
  r.SetAddress(a.m_dep.empty() ? std::string() : "(" + a.m_dep + ")");
  auto label = std::string(Translate(UiText::Commune, AppLanguage()));
  if (label.empty())
    label = Translate(UiText::Commune, "fr");
  r.SetVoltPlaceDescription(std::string(label));
  r.SetVoltPlaceCategory(std::move(label));
  return r;
}

void AddTypedCommunes(std::string const & query, std::optional<m2::PointD> const & pivot, Results & results)
{
  auto const & index = NationalIndex::Instance();
  auto const queryTokens = Tokens(query);
  if (queryTokens.empty() || index.IsEmpty())
    return;
  auto const folded = strings::JoinStrings(queryTokens, " ");
  bool const whole = index.IsAreaName(folded);
  if (!whole && folded.size() < 3)
    return;
  auto candidates = index.CommunesStartingWith(folded, 50);
  // Far small homonyms are not what is meant: « Montreuil (85) » or « La Grange (25) » from the Somme.
  if (pivot)
  {
    auto const user = mercator::ToLatLon(*pivot);
    std::erase_if(candidates, [&](NamedArea const & a)
    {
      return a.m_population < NationalIndex::kFarTownPopulation &&
             ms::DistanceOnEarth(user, a.m_center) > NationalIndex::kNearTownKm * 1000;
    });
  }
  // A whole name first, then the most populated, those near the user before the far ones.
  auto const weight = [&](NamedArea const & a)
  {
    double w = static_cast<double>(std::max<int64_t>(a.m_population, 1));
    if (pivot)
      w /= 1.0 + ms::DistanceOnEarth(mercator::ToLatLon(*pivot), a.m_center) / 1000.0 / kDistanceHalfScoreKm;
    return w + (Tokens(a.m_name) == queryTokens ? 1e12 : 0.0);
  };
  std::stable_sort(candidates.begin(), candidates.end(),
                   [&](auto const & a, auto const & b) { return weight(a) > weight(b); });
  size_t added = 0;
  for (auto const & a : candidates)
  {
    if (added >= kMaxTypedCommunes)
      break;
    auto const nameTokens = Tokens(a.m_name);
    // By its displayed name: « Paris 18e Arrondissement » is also indexed as "paris", but is not the Paris typed.
    bool const exact = nameTokens == queryTokens;
    if (whole && !exact)
      continue;  // "Eu": the town, not « Eu-… » nor « Eurville ».
    if (!exact && !strings::JoinStrings(nameTokens, " ").starts_with(folded))
      continue;
    // Known as a town of the maps (« Le Havre (Havre-de-Grâce) » too), or a commune already there: not its station
    // « Le Havre », which leaves "le havre 76600" without the town.
    bool const known = std::any_of(results.begin(), results.end(), [&](Result const & r)
    {
      if (!r.HasPoint())
        return false;
      auto const t = Tokens(r.GetString());
      bool const town = r.GetResultType() != Result::Type::Feature ||
                        ftypes::IsLocalityChecker::Instance().GetType(r.GetFeatureType()) != ftypes::LocalityType::None;
      if (!town || t.size() < nameTokens.size() || !std::equal(nameTokens.begin(), nameTokens.end(), t.begin()))
        return false;
      return ms::DistanceOnEarth(mercator::ToLatLon(r.GetFeatureCenter()), a.m_center) <= kTypedCommuneSameKm * 1000;
    });
    if (known)
      continue;
    Result r = CommuneResult(a);
    // A whole name goes first, after a town of the maps that starts with it: "st valery" keeps
    // « Saint-Valery-sur-Somme » above the smaller « Saint-Valery » of the Oise.
    size_t pos = std::min<size_t>(3, results.GetCount());
    if (exact)
    {
      pos = 0;
      for (size_t i = 0; i < std::min<size_t>(3, results.GetCount()); ++i)
      {
        auto const & r = results[i];
        if (r.GetResultType() != Result::Type::Feature ||
            ftypes::IsLocalityChecker::Instance().GetType(r.GetFeatureType()) == ftypes::LocalityType::None)
          continue;
        auto const t = Tokens(r.GetString());
        if (t.size() > queryTokens.size() && std::equal(queryTokens.begin(), queryTokens.end(), t.begin()))
          pos = i + 1;
      }
      // A town far away that is not a big city comes after the places near the user named with every word typed:
      // "saint gilles" in a town with its « Rue Saint-Gilles » 400 m away is that street before the town of the Gard
      // 700 km away, still offered fourth. "paris" or "lille" stay first from anywhere.
      if (pivot && a.m_population < kFarTownFirstPopulation &&
          ms::DistanceOnEarth(mercator::ToLatLon(*pivot), a.m_center) > NationalIndex::kNearTownKm * 1000)
      {
        auto const user = mercator::ToLatLon(*pivot);
        while (pos < std::min<size_t>(3, results.GetCount()))
        {
          auto const & r = results[pos];
          if (!r.HasPoint() || r.IsSuggest() ||
              ms::DistanceOnEarth(user, mercator::ToLatLon(r.GetFeatureCenter())) > NationalIndex::kNearTownKm * 1000)
            break;
          auto const t = Tokens(r.GetString());
          if (!std::all_of(queryTokens.begin(), queryTokens.end(),
                           [&](std::string const & w) { return std::find(t.begin(), t.end(), w) != t.end(); }))
            break;
          ++pos;
        }
      }
    }
    results.InsertResultAt(pos, std::move(r));
    ++added;
  }
}

void KeepFarCommunesAfterNearNames(std::string const & query, std::optional<m2::PointD> const & pivot,
                                   Results & results)
{
  // After the packs merged: "saint gilles" in a town with its bar « Le Saint Gilles » 1 km away is that bar before
  // the town of the Gard 700 km away, as AddTypedCommunes does for the map's rows.
  auto const & index = NationalIndex::Instance();
  auto const queryTokens = Tokens(query);
  if (!pivot || queryTokens.empty() || index.IsEmpty())
    return;
  auto const user = mercator::ToLatLon(*pivot);
  auto const distanceM = [&](Result const & r)
  { return ms::DistanceOnEarth(user, mercator::ToLatLon(r.GetFeatureCenter())); };
  auto const farSmall = [&](Result const & r)
  {
    if (r.GetResultType() != Result::Type::VoltPlace || !r.HasPoint() ||
        distanceM(r) <= NationalIndex::kNearTownKm * 1000)
      return false;
    auto const nameTokens = Tokens(r.GetString());
    auto const center = mercator::ToLatLon(r.GetFeatureCenter());
    for (auto const & a : index.CommunesStartingWith(strings::JoinStrings(nameTokens, " "), 10))
      if (Tokens(a.m_name) == nameTokens && ms::DistanceOnEarth(a.m_center, center) < 1000)
        return a.m_population < kFarTownFirstPopulation;
    return false;
  };
  auto const nearNamed = [&](Result const & r)
  {
    if (!r.HasPoint() || r.IsSuggest() || distanceM(r) > NationalIndex::kNearTownKm * 1000)
      return false;
    auto const t = Tokens(r.GetString());
    return std::all_of(queryTokens.begin(), queryTokens.end(),
                       [&](std::string const & w) { return std::find(t.begin(), t.end(), w) != t.end(); });
  };
  size_t constexpr kRows = 5;
  std::vector<size_t> order(results.GetCount());
  std::iota(order.begin(), order.end(), 0);
  for (size_t p = std::min(kRows, order.size()); p-- > 0;)
  {
    if (!farSmall(results[order[p]]))
      continue;
    for (size_t q = p; q + 1 < std::min(kRows + 1, order.size()) && nearNamed(results[order[q + 1]]); ++q)
      std::swap(order[q], order[q + 1]);
  }
  results.Reorder(order);
}

void MergePlaces(std::string const & query, std::vector<ScoredPlace> const & places,
                 std::optional<m2::PointD> const & pivot, Results & results, bool category,
                 std::vector<uint32_t> const & categoryTypes)
{
  if (places.empty())
    return;
  auto const queryTokens = Tokens(query);
  auto town = NationalIndex::Instance().ReadTown(
      queryTokens, pivot ? std::optional<ms::LatLon>(mercator::ToLatLon(*pivot)) : std::nullopt,
      PlacesIndex::Instance().GetRegions());
  // A corrected town is a guess: a name holding the word as typed says it was no typing error ("boulangerie basset"
  // is « Basset Frères », not a bakery in La Bassée).
  if (town && !town->m_typed.empty())
  {
    auto const named = [&](std::string const & name)
    {
      auto const tokens = Tokens(name);
      return std::find(tokens.begin(), tokens.end(), town->m_typed) != tokens.end();
    };
    if (std::any_of(results.begin(), results.end(), [&](Result const & r) { return named(r.GetString()); }) ||
        std::any_of(places.begin(), places.end(), [&](ScoredPlace const & p) { return named(p.m_place.m_name); }))
      town.reset();
  }

  // The engine's types of the category only when the packs read the query as that category too ("gare vienne"), not
  // for a brand of its categories ("totalenergies").
  bool const categoryAsked =
      std::any_of(places.begin(), places.end(), [](ScoredPlace const & p) { return p.m_categoryAsked; });
  auto const & typesAsked = categoryAsked ? categoryTypes : std::vector<uint32_t>{};
  // A brand the engine reads as a category ("totalenergies" → charging stations) and the packs as no category: the
  // places it names before the others of the category.
  bool const brandAsked =
      category &&
      std::none_of(places.begin(), places.end(), [](ScoredPlace const & p) { return p.m_ofCategoryWord; }) &&
      std::any_of(places.begin(), places.end(), [&](ScoredPlace const & p)
  {
    auto const t = Tokens(p.m_place.m_name);
    return std::all_of(queryTokens.begin(), queryTokens.end(),
                       [&](std::string const & w) { return std::find(t.begin(), t.end(), w) != t.end(); });
  });
  double const typeOnlyFactor = brandAsked ? kWeakCategoryFactor : 1.0;
  std::vector<double> nativeScores;
  nativeScores.reserve(results.GetCount());
  std::vector<bool> namedTown;
  for (auto const & r : results)
  {
    bool const feature = r.GetResultType() == Result::Type::Feature;
    nativeScores.push_back(feature ? ScoreNativeResult(r, queryTokens, pivot, town, typesAsked, typeOnlyFactor)
                                   : kPinnedScore);
    namedTown.push_back(feature && nativeScores.back() == kPinnedScore);
  }
  // A query naming a commune: the engine's results in that commune, or naming it, before the others, each group in
  // the engine's order ("carrefour roye": the store in Roye before « Rue du Carrefour » 60 km away; "carrefour
  // montreuil" keeps « Carrefour Market Montreuil » although Montreuil is also a town near Paris).
  if (town && !town->m_rest.empty())
  {
    auto const inTown = [&](Result const & r)
    {
      if (r.GetResultType() != Result::Type::Feature)
        return true;
      auto const nameTokens = Tokens(r.GetString());
      auto const townTokens = Tokens(town->m_town);
      // Named after the town, unless a street: « Rue d'Yvrencheux » is in Gapennes.
      if (std::search(nameTokens.begin(), nameTokens.end(), townTokens.begin(), townTokens.end()) != nameTokens.end() &&
          !ftypes::IsStreetOrSquareChecker::Instance()(r.GetFeatureType()))
        return true;
      // Near the town, for a name that matches what is asked: not the hippodrome for "maorie d'yonval".
      if (!r.HasPoint() || PlaceTextScore(town->m_rest, nameTokens, {}, {}) < kMinPlaceTextScore)
        return false;
      auto const at = mercator::ToLatLon(r.GetFeatureCenter());
      return std::any_of(town->m_centers.begin(), town->m_centers.end(), [&](ms::LatLon const & c)
      { return ms::DistanceOnEarth(at, c) <= kTownReadingRadiusKm * 1000; });
    };
    // The town itself comes after what is asked in it: "kfc abeville" is the restaurant, then Abbeville.
    auto const group = [&](Result const & r)
    {
      if (!inTown(r))
        return 2;
      bool const locality =
          r.GetResultType() == Result::Type::Feature &&
          ftypes::IsLocalityChecker::Instance().GetType(r.GetFeatureType()) != ftypes::LocalityType::None;
      if (locality)
        return 1;
      // Those the map puts in the town itself first: the station of Vienne before the halt of Estressin.
      auto const address = strings::Tokenize(r.GetAddress(), ",");
      bool const ofTheTown = r.GetResultType() == Result::Type::Feature && !address.empty() &&
                             Tokens(std::string(address.front())) == Tokens(town->m_town);
      return ofTheTown ? -1 : 0;
    };
    std::vector<size_t> order(results.GetCount());
    std::iota(order.begin(), order.end(), 0);
    std::vector<int> groups;
    for (auto const & r : results)
      groups.push_back(group(r));
    auto const packInTown = std::any_of(places.begin(), places.end(), [&](ScoredPlace const & p)
    {
      return PlaceTextScore(town->m_rest, Tokens(p.m_place.m_name), {}, {}) > 0 &&
             std::any_of(town->m_centers.begin(), town->m_centers.end(), [&](ms::LatLon const & c)
      { return ms::DistanceOnEarth(p.m_place.m_latLon, c) <= kTownReadingRadiusKm * 1000; });
    });
    if (std::none_of(groups.begin(), groups.end(), [](int g) { return g <= 0; }))
    {
      // Nothing asked found in the town, by the maps nor the packs, whose map may be missing ("gare angers" with the
      // Somme alone): the town first, not the « Station Hangest » of the maps, so the map can be offered. Not for a
      // corrected town.
      auto const listed = std::find(groups.begin(), groups.end(), 1);
      // "carrefour montreuil" near Montreuil-sur-Mer means it, not Montreuil (Seine-Saint-Denis).
      auto const nearLongerTown = [&]
      {
        if (!pivot)
          return false;
        auto const user = mercator::ToLatLon(*pivot);
        for (auto const & a : NationalIndex::Instance().CommunesStartingWith(town->m_town + " ", 20))
          if (ms::DistanceOnEarth(user, a.m_center) <= NationalIndex::kNearTownKm * 1000)
            return true;
        return false;
      };
      // A category asked for: the map results in the town match it by their type, whatever their name.
      bool const typedInTown = category && std::any_of(results.begin(), results.end(), [&](Result const & r)
      {
        if (r.GetResultType() != Result::Type::Feature || !r.HasPoint() ||
            ftypes::IsLocalityChecker::Instance().GetType(r.GetFeatureType()) != ftypes::LocalityType::None)
          return false;
        auto const at = mercator::ToLatLon(r.GetFeatureCenter());
        return std::any_of(town->m_centers.begin(), town->m_centers.end(), [&](ms::LatLon const & c)
        { return ms::DistanceOnEarth(at, c) <= kTownReadingRadiusKm * 1000; });
      });
      if (packInTown || typedInTown)
      {
        // Found there: merged below as usual.
      }
      else if (listed != groups.end())
      {
        auto const i = static_cast<size_t>(listed - groups.begin());
        std::rotate(order.begin(), order.begin() + i, order.begin() + i + 1);
        results.Reorder(order);
        std::rotate(nativeScores.begin(), nativeScores.begin() + i, nativeScores.begin() + i + 1);
        std::vector<bool> towns(namedTown.begin(), namedTown.end());
        std::rotate(towns.begin(), towns.begin() + i, towns.begin() + i + 1);
        namedTown = std::move(towns);
      }
      else if (town->m_typed.empty() && !nearLongerTown())
      {
        for (auto const & a : NationalIndex::Instance().CommunesStartingWith(town->m_town, 8))
        {
          if (a.m_folded != town->m_town ||
              std::none_of(town->m_centers.begin(), town->m_centers.end(),
                           [&](ms::LatLon const & c) { return ms::DistanceOnEarth(c, a.m_center) < 1000; }))
            continue;
          results.InsertResultAt(0, CommuneResult(a));
          nativeScores.insert(nativeScores.begin(), kPinnedScore);
          namedTown.insert(namedTown.begin(), false);
          break;
        }
      }
    }
    else
    {
      std::stable_sort(order.begin(), order.end(), [&](size_t a, size_t b) { return groups[a] < groups[b]; });
      results.Reorder(order);
      std::vector<double> scores;
      std::vector<bool> towns;
      for (size_t i : order)
      {
        // The town itself: the pack places of what is asked go above it.
        scores.push_back(groups[i] == 1 ? 0.0 : nativeScores[i]);
        towns.push_back(groups[i] == 1 ? false : namedTown[i]);
      }
      nativeScores = std::move(scores);
      namedTown = std::move(towns);
    }
  }

  size_t added = 0;
  for (auto const & sp : places)
  {
    if (sp.m_textScore < kMinPlaceTextScore)
      continue;
    // Past the usual rows, only the named places of the town typed.
    bool const extra = added >= kMaxPlacesInResults;
    if (extra && (added >= kMaxPlacesInNamedTown || !sp.m_inNamedTown || NamedOnlyByItsCategory(sp.m_place)))
      continue;
    auto const name = FoldForSearch(sp.m_place.m_name);
    auto const duplicate = std::find_if(results.begin(), results.end(), [&](Result const & r)
    {
      if (!r.HasPoint() || r.IsSuggest())
        return false;
      // A town is not one of its places: the point of « Lyon » 200 m from « Parking Lyon Halles » took it out of the
      // list.
      if (r.GetResultType() == Result::Type::Feature &&
          ftypes::IsLocalityChecker::Instance().GetType(r.GetFeatureType()) != ftypes::LocalityType::None)
        return false;
      if (IsSamePark(r, sp.m_place))
        return true;
      if (ms::DistanceOnEarth(mercator::ToLatLon(r.GetFeatureCenter()), sp.m_place.m_latLon) > kDuplicateDistanceM)
        return false;
      return NamesMatch(FoldForSearch(r.GetString()), name);
    });
    size_t const known = static_cast<size_t>(std::distance(results.begin(), duplicate));

    // Insert before the first native feature result that scores clearly lower. For a category asked for in a town and
    // nothing else, a place of that category also goes before one that scores as well but is farther from the user,
    // unless one as good and nearer comes after it: "parking lyon" finds the map's car parks and the pack's as good,
    // the nearest first. A name typed keeps the native order ("mairie de vienne").
    double const placeDistance = pivot ? ms::DistanceOnEarth(mercator::ToLatLon(*pivot), sp.m_place.m_latLon) : 0.0;
    // The distance of a native feature result scoring at least minScore.
    auto const distanceAt = [&](size_t i, double minScore) -> std::optional<double>
    {
      if (!pivot || !results[i].HasPoint() || results[i].GetResultType() != Result::Type::Feature ||
          nativeScores[i] < minScore)
        return std::nullopt;
      return ms::DistanceOnEarth(mercator::ToLatLon(*pivot), mercator::ToLatLon(results[i].GetFeatureCenter()));
    };
    auto const fartherAsGood = [&](size_t i)
    {
      if (!sp.m_categoryAsked || sp.m_score < nativeScores[i] - kInsertMargin)
        return false;
      if (auto const d = distanceAt(i, 0.0); !d || *d <= placeDistance)
        return false;
      // Not above a nearer one that is not clearly lower ("fast food" : the McDonald's 300 m away the engine put
      // second).
      // Only among the rows as good that follow without a break: past a clearly lower one, the engine's leftovers
      // (« bucyclette », or an unnamed « Parking » 10 m away put after the named ones) count for nothing.
      for (size_t j = i + 1; j < nativeScores.size(); ++j)
      {
        if (results[j].GetResultType() == Result::Type::Feature && nativeScores[j] < sp.m_score - kInsertMargin)
          break;
        // Its own row in the map is not a nearer one.
        if (j == known)
          continue;
        if (auto const later = distanceAt(j, sp.m_score - kInsertMargin);
            later && *later < placeDistance && !results[j].GetString().empty())
          return false;
      }
      return true;
    };
    size_t pos = nativeScores.size();
    for (size_t i = 0; i < nativeScores.size(); ++i)
    {
      if (sp.m_score > nativeScores[i] + kInsertMargin || fartherAsGood(i))
      {
        pos = i;
        break;
      }
    }
    // Never above a town named as typed, wherever the engine put it: "Eu" is the town before « Europcar ».
    for (size_t i = pos; i < nativeScores.size(); ++i)
      if (namedTown[i])
        pos = i + 1;
    if (known < results.GetCount())
    {
      // The map already has it: its row takes the rank the pack gives the place ("parking amiens": « Parking Hôtel
      // de Ville » 100 m away was 24th, below the pack's other car parks), never a lower one. Only a row named as the
      // place, two words in common: the bus stop « Hôpital » is not the hospital next to it.
      if (pos < known && SharedWords(results[known].GetString(), sp.m_place.m_name) >= 2)
      {
        std::vector<size_t> order(results.GetCount());
        std::iota(order.begin(), order.end(), 0);
        order.erase(order.begin() + known);
        order.insert(order.begin() + pos, known);
        results.Reorder(order);
        nativeScores.erase(nativeScores.begin() + known);
        nativeScores.insert(nativeScores.begin() + pos, sp.m_score);
        namedTown.erase(namedTown.begin() + known);
        namedTown.insert(namedTown.begin() + pos, false);
      }
      continue;
    }
    // A place scoring lower than everything goes after the native results, still sorted by its own score.
    results.InsertResultAt(pos, MakeResult(sp));
    nativeScores.insert(nativeScores.begin() + pos, sp.m_score);
    namedTown.insert(namedTown.begin() + pos, false);
    ++added;
  }

  // A category asked for in a town: the rows as good as the best, of the map and of the packs, nearest first
  // ("parking lyon" from 300 m: not a car park 1 km away 4th because the engine put it first among its own).
  if (!pivot || std::none_of(places.begin(), places.end(), [](ScoredPlace const & p) { return p.m_categoryAsked; }))
    return;
  auto const user = mercator::ToLatLon(*pivot);
  double best = 0.0;
  std::vector<size_t> slots;
  for (size_t i = 0; i < results.GetCount(); ++i)
  {
    auto const & r = results[i];
    auto const type = r.GetResultType();
    if ((type != Result::Type::Feature && type != Result::Type::VoltPlace) || !r.HasPoint() || namedTown[i])
      break;
    best = std::max(best, nativeScores[i]);
    if (nativeScores[i] < best - kInsertMargin)
      break;
    // An unnamed one keeps its row: the named ones are what the list is read for.
    if (!r.GetString().empty())
      slots.push_back(i);
  }
  // From the user in the town typed, else from the town: "gare vienne" typed 40 km away is the station of Vienne,
  // not the halt of a suburb nearer the user.
  std::vector<ms::LatLon> from = {user};
  if (town && !town->m_centers.empty() &&
      std::none_of(town->m_centers.begin(), town->m_centers.end(),
                   [&](ms::LatLon const & c) { return ms::DistanceOnEarth(c, user) <= kTownReadingRadiusKm * 1000; }))
    from = town->m_centers;
  auto const distance = [&](size_t i)
  {
    double d = std::numeric_limits<double>::max();
    for (auto const & f : from)
      d = std::min(d, ms::DistanceOnEarth(f, mercator::ToLatLon(results[i].GetFeatureCenter())));
    return d;
  };
  // Of the category asked first: "gare vienne" in Vienne is its stations, then the bus stops « Gare … » nearer.
  auto const ofCategory = [&](size_t i)
  {
    auto const & r = results[i];
    return r.GetResultType() != Result::Type::Feature || typesAsked.empty() ||
           std::any_of(typesAsked.begin(), typesAsked.end(),
                       [&](uint32_t t) { return ftype::Trunc(r.GetFeatureType(), ftype::GetLevel(t)) == t; });
  };
  // Named as the town itself: the station « Vienne » is the station of "gare vienne", before the other ones of the
  // town nearer the user.
  auto const namedAsTown = [&](size_t i)
  {
    return town && !town->m_town.empty() && results[i].GetResultType() == Result::Type::Feature &&
           Tokens(results[i].GetString()) == Tokens(town->m_town);
  };
  // The same place twice (the station and its building): the second after the others.
  std::vector<bool> twice(results.GetCount(), false);
  for (size_t k = 0; k < slots.size(); ++k)
  {
    auto const & r = results[slots[k]];
    for (size_t j = 0; j < k && !twice[slots[k]]; ++j)
    {
      auto const & o = results[slots[j]];
      twice[slots[k]] = !twice[slots[j]] && r.GetString() == o.GetString() &&
                        ms::DistanceOnEarth(mercator::ToLatLon(r.GetFeatureCenter()),
                                            mercator::ToLatLon(o.GetFeatureCenter())) <= kSamePlaceTwiceM;
    }
  }
  auto byDistance = slots;
  std::stable_sort(byDistance.begin(), byDistance.end(), [&](size_t a, size_t b) -> bool
  {
    if (twice[a] != twice[b])
      return twice[b];
    bool const ca = ofCategory(a);
    bool const cb = ofCategory(b);
    if (ca != cb)
      return ca;
    bool const ta = ca && namedAsTown(a);
    bool const tb = cb && namedAsTown(b);
    return ta != tb ? ta : distance(a) < distance(b);
  });
  if (byDistance == slots)
    return;
  std::vector<size_t> order(results.GetCount());
  std::iota(order.begin(), order.end(), 0);
  for (size_t k = 0; k < slots.size(); ++k)
    order[slots[k]] = byDistance[k];
  results.Reorder(order);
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
