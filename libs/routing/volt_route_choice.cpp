#include "routing/volt_route_choice.hpp"

#include "geometry/mercator.hpp"

#include "base/assert.hpp"

#include <algorithm>
#include <atomic>
#include <mutex>
#include <set>
#include <utility>

namespace routing::volt
{
namespace
{
// Saved with a few decimals of a degree.
double constexpr kSameFinishM = 10.0;

// A phone looks for a route of a few hundred kilometers in tens of seconds, in the background. Further than the second
// limit (about 800 km of road) the toll-free route takes twice as long to drive and minutes to find.
double constexpr kAllAlternativesM = 300'000.0;
double constexpr kLongTripM = 700'000.0;

std::atomic<bool> g_longTripAlternatives = false;

std::mutex g_resumedPickMutex;
std::optional<std::pair<m2::PointD, RoutePick>> g_resumedPick;

double Length(RouteCandidate const & r)
{
  double sum = 0.0;
  for (auto const & p : r.m_pieces)
    sum += p.m_lengthM;
  return sum;
}

bool OverlapsAny(RouteCandidate const & r, std::vector<RouteCandidate const *> const & chosen, double maxOverlap)
{
  return std::any_of(chosen.begin(), chosen.end(),
                     [&](RouteCandidate const * c) { return CalcOverlap(r, *c) > maxOverlap; });
}
}  // namespace

double CalcOverlap(RouteCandidate const & a, RouteCandidate const & b)
{
  double const lenA = Length(a);
  double const lenB = Length(b);
  if (lenA <= 0.0 || lenB <= 0.0)
    return 0.0;

  RouteCandidate const & shorter = lenA <= lenB ? a : b;
  RouteCandidate const & longer = lenA <= lenB ? b : a;
  std::set<EdgeKey> keys;
  for (auto const & p : longer.m_pieces)
    keys.insert(p.m_key);

  double shared = 0.0;
  for (auto const & p : shorter.m_pieces)
    if (keys.contains(p.m_key))
      shared += p.m_lengthM;
  return std::min(1.0, shared / std::min(lenA, lenB));
}

std::string DebugPrint(ChoiceReason reason)
{
  switch (reason)
  {
  case ChoiceReason::BestWithoutToll: return "BestWithoutToll";
  case ChoiceReason::DifferentWithoutToll: return "DifferentWithoutToll";
  case ChoiceReason::TollFaster: return "TollFaster";
  case ChoiceReason::TollMoreComfortable: return "TollMoreComfortable";
  case ChoiceReason::BestWithToll: return "BestWithToll";
  }
  UNREACHABLE();
}

std::vector<ChosenRoute> ChooseRoutes(std::vector<RouteCandidate> const & tollFree,
                                      std::vector<RouteCandidate> const & tollAllowed, ChoiceParams const & params)
{
  std::vector<ChosenRoute> result;
  std::vector<RouteCandidate const *> chosen;

  if (tollFree.empty())
  {
    // No toll-free route (or none computed): the best toll-allowed one is all we can offer.
    if (!tollAllowed.empty())
      result.push_back({true, 0, ChoiceReason::BestWithToll});
    return result;
  }

  auto const & best = tollFree.front();
  result.push_back({false, 0, ChoiceReason::BestWithoutToll});
  chosen.push_back(&best);

  for (size_t i = 1; i < tollFree.size(); ++i)
  {
    auto const & alt = tollFree[i];
    if (alt.m_etaS <= params.m_maxAltEtaRatio * best.m_etaS && alt.m_etaS - best.m_etaS <= params.m_maxAltExtraS &&
        !OverlapsAny(alt, chosen, params.m_maxOverlap))
    {
      result.push_back({false, i, ChoiceReason::DifferentWithoutToll});
      chosen.push_back(&alt);
      break;
    }
  }

  for (size_t i = 0; i < tollAllowed.size(); ++i)
  {
    auto const & toll = tollAllowed[i];
    // A route with no toll on it is a toll-free route found by the other search: not a toll option.
    if (toll.m_tollM <= 0.0 || OverlapsAny(toll, chosen, params.m_maxOverlap))
      continue;

    double const gainS = best.m_etaS - toll.m_etaS;
    if (gainS >= params.m_minTollGainS && gainS >= params.m_minTollGainRatio * best.m_etaS)
    {
      result.push_back({true, i, ChoiceReason::TollFaster});
      break;
    }

    double const minorGainM = best.m_minorRoadsM - toll.m_minorRoadsM;
    if (toll.m_etaS <= params.m_comfortMaxEtaRatio * best.m_etaS && minorGainM >= params.m_comfortMinMinorRoadsGainM &&
        minorGainM >= params.m_comfortMinMinorRoadsGainRatio * best.m_distanceM)
    {
      result.push_back({true, i, ChoiceReason::TollMoreComfortable});
      break;
    }
  }

  return result;
}

std::string DebugPrint(SwitchDecision decision)
{
  switch (decision)
  {
  case SwitchDecision::Keep: return "Keep";
  case SwitchDecision::Propose: return "Propose";
  case SwitchDecision::SwitchNow: return "SwitchNow";
  }
  UNREACHABLE();
}

SwitchDecision DecideSwitch(SwitchInput const & in, SwitchParams const & params)
{
  if (in.m_confirmedClosureOnCurrent)
    return SwitchDecision::SwitchNow;

  if (in.m_sinceLastProposalS < params.m_minIntervalS)
    return SwitchDecision::Keep;

  double minGainS = std::max(params.m_minGainS, params.m_minGainRatio * in.m_currentRemainingS);
  if (in.m_currentRemainingKwh && in.m_candidateRemainingKwh &&
      *in.m_candidateRemainingKwh > params.m_energyPenaltyRatio * *in.m_currentRemainingKwh)
  {
    minGainS *= 2;
  }

  return in.m_currentRemainingS - in.m_candidateRemainingS >= minGainS ? SwitchDecision::Propose : SwitchDecision::Keep;
}

std::string DebugPrint(AlternativesBudget budget)
{
  switch (budget)
  {
  case AlternativesBudget::None: return "None";
  case AlternativesBudget::TollFreeOnly: return "TollFreeOnly";
  case AlternativesBudget::All: return "All";
  }
  UNREACHABLE();
}

AlternativesBudget GetAlternativesBudget(double crowM, bool tollsLeftToCompare)
{
  if (crowM <= kAllAlternativesM)
    return AlternativesBudget::All;
  if (AreLongTripAlternativesEnabled() && tollsLeftToCompare && crowM <= kLongTripM)
    return AlternativesBudget::TollFreeOnly;
  return AlternativesBudget::None;
}

void SetLongTripAlternatives(bool enabled)
{
  g_longTripAlternatives = enabled;
}

bool AreLongTripAlternativesEnabled()
{
  return g_longTripAlternatives;
}

void SetResumedRoutePick(m2::PointD const & finish, std::optional<RoutePick> const & pick)
{
  std::lock_guard lock(g_resumedPickMutex);
  if (pick)
    g_resumedPick = {finish, *pick};
  else
    g_resumedPick.reset();
}

std::optional<RoutePick> TakeResumedRoutePick(m2::PointD const & finish)
{
  std::lock_guard lock(g_resumedPickMutex);
  auto const resumed = std::exchange(g_resumedPick, std::nullopt);
  if (!resumed || mercator::DistanceOnEarth(resumed->first, finish) > kSameFinishM)
    return {};
  return resumed->second;
}

bool RetryPickedVariantWithTolls(bool routeNotFound, bool variantAvoidsTolls, bool userAvoidsTolls)
{
  return routeNotFound && variantAvoidsTolls && !userAvoidsTolls;
}
}  // namespace routing::volt
