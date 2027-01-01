#pragma once

#include "routing/checkpoints.hpp"
#include "routing/road_graph.hpp"
#include "routing/router_delegate.hpp"
#include "routing/routing_callbacks.hpp"
#include "routing/volt_car_park.hpp"

#include "kml/type_utils.hpp"

#include <functional>
#include <map>
#include <string>
#include <vector>

namespace routing
{

using CountryParentNameGetterFn = std::function<std::string(std::string const &)>;

// Guides with integer ids containing multiple tracks. One track consists of its points.
using GuidesTracks = std::map<kml::MarkGroupId, std::vector<kml::TrackGeometry>>;

class RoutesResult;

struct EdgeProj
{
  Edge m_edge;
  m2::PointD m_point;
};

/// Routing engine type.
enum class RouterType
{
  // @TODO It's necessary to rename Vehicle value to Car.
  Vehicle = 0,  /// For Car routing.
  Pedestrian,   /// For A star pedestrian routing.
  Bicycle,      /// For A star bicycle routing.
  Transit,      /// For A star pedestrian + transit routing.
  Ruler,        /// For simple straight line router.
  Count         /// Number of router types.
};

std::string ToString(RouterType type);
/// Returns the fallback for unknown identifiers.
RouterType FromString(std::string const & str, RouterType fallback = RouterType::Vehicle);
std::string DebugPrint(RouterType type);

class IRouter
{
public:
  virtual ~IRouter() = default;

  /// Return unique name of a router implementation.
  virtual std::string GetName() const = 0;

  /// Clear all temporary buffers.
  virtual void ClearState() = 0;
  /// VoltNav: the same before another build of what may be the same trip (stops added): its variants stay known, or
  /// still to compute. |driven|: the route was being followed, the next build may start anywhere along the way.
  virtual void RetireRoute(bool /* driven */) { ClearState(); }

  virtual void SetGuides(GuidesTracks && guides) = 0;

  /// Override this function with routing implementation.
  /// It will be called in separate thread and only one function will processed in same time.
  /// @warning please support Cancellable interface calls. You must stop processing when it is true.
  ///
  /// @param checkpoints start, finish and intermediate points
  /// @param startDirection start direction for routers with high cost of the turnarounds
  /// @param adjust adjust route to the previous one if possible
  /// @param needAlternatives compute alternative routes besides the main one
  /// @param delegate callback functions and cancellation flag
  /// @param result populated with one or more alternative routes (as RouteBase) when successful;
  ///               callers consume the active alternative via result.GetActive()
  /// @return ResultCode error code or NoError if at least one route was produced
  /// @see Cancellable
  virtual RouterResultCode CalculateRoute(Checkpoints const & checkpoints, m2::PointD const & startDirection,
                                          bool adjust, bool needAlternatives, RouterDelegate const & delegate,
                                          RoutesResult & result) = 0;

  /// Whether traffic updates can affect this router's geometry or timing.
  /// Fixed for its lifetime and safe to query during route calculation.
  virtual bool IsTrafficSensitive() const { return true; }

  virtual bool FindClosestProjectionToRoad(m2::PointD const & point, m2::PointD const & direction, double radius,
                                           EdgeProj & proj) = 0;

  /// VoltNav: the roads within |radiusM| of |point|, by kind. |direction| is the one of travel, zero when unknown.
  /// \returns false when it cannot be told.
  virtual bool FindVoltRoadsAround(m2::PointD const & /* point */, m2::PointD const & /* direction */,
                                   double /* radiusM */, volt::RoadsAround & /* roads */)
  {
    return false;
  }

  /// Make the saved state of variant |idx| (index in the last RoutesResult) the active one. Called when the user
  /// picks an alternative variant so subsequent adjustments and full rebuilds (off-route rebuilds)
  /// keep the selected variant rather than the original primary. Default: no-op.
  virtual void SwapAltRouteToActive(size_t /* idx */) {}

  /// VoltNav: with |defer|, CalculateRoute() returns the active route alone and CalculateAlternatives() then
  /// computes the other routes of the same request, so the first one shows at once. Default: not supported.
  virtual void SetDeferAlternatives(bool /* defer */) {}
  /// True when the last CalculateRoute() left routes to CalculateAlternatives().
  virtual bool HasDeferredAlternatives() const { return false; }
  /// Fills |result| with the deferred routes only, to append after the ones CalculateRoute() returned (same
  /// order, the active one unchanged). Nothing pending: no route, NoError.
  virtual RouterResultCode CalculateAlternatives(RouterDelegate const & /* delegate */, RoutesResult & /* result */)
  {
    return RouterResultCode::NoError;
  }
  /// Forgets the deferred routes CalculateAlternatives() would compute (and what they hold).
  virtual void DropAlternatives() {}
  /// Frees what the deferred routes hold: another request comes first, they are still due if it is for their trip.
  virtual void SuspendAlternatives() {}
  /// Picks variant |idx| of trip |tripId| (CalculateAlternatives' result id) for the next builds, stops added or not.
  virtual bool SelectTripVariant(uint64_t /* tripId */, size_t /* idx */) { return false; }
};

}  // namespace routing
