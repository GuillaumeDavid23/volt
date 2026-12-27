#pragma once

#include "drape_frontend/color_constants.hpp"
#include "drape_frontend/route_shape.hpp"

#include "drape/pointers.hpp"

#include "traffic/speed_groups.hpp"

#include "geometry/polyline2d.hpp"

#include <functional>
#include <map>
#include <unordered_map>
#include <vector>

namespace dp
{
class TextureManager;
class GraphicsContext;
}  // namespace dp

namespace df
{
class RouteBuilder
{
public:
  using FlushFn = std::function<void(drape_ptr<SubrouteData> &&)>;
  using FlushArrowsFn = std::function<void(drape_ptr<SubrouteArrowsData> &&)>;
  using FlushMarkersFn = std::function<void(drape_ptr<SubrouteMarkersData> &&)>;

  RouteBuilder(FlushFn && flushFn, FlushArrowsFn && flushArrowsFn, FlushMarkersFn && flushMarkersFn);

  void AddSubroute(ref_ptr<dp::GraphicsContext> context, dp::DrapeID subrouteId, SubrouteConstPtr subroute,
                   ref_ptr<dp::TextureManager> textures);
  void RemoveSubroute(dp::DrapeID subrouteId);
  void RemoveAlternativeSubroutes();
  void RemoveAllSubroutes();

  // Geometry flushed but not yet received by the frontend is dropped when the map style or the graphics context
  // changes. Only this list, ordered with additions and removals, knows what has to be drawn.
  void Recache(ref_ptr<dp::GraphicsContext> context, ref_ptr<dp::TextureManager> textures, int recacheId);

  void BuildArrows(ref_ptr<dp::GraphicsContext> context, dp::DrapeID subrouteId,
                   std::vector<ArrowBorders> const & borders, ref_ptr<dp::TextureManager> textures, int recacheId);

private:
  void Build(ref_ptr<dp::GraphicsContext> context, dp::DrapeID subrouteId, SubrouteConstPtr subroute,
             ref_ptr<dp::TextureManager> textures, int recacheId);

  FlushFn m_flushFn;
  FlushArrowsFn m_flushArrowsFn;
  FlushMarkersFn m_flushMarkersFn;

  struct RouteCacheData
  {
    m2::PolylineD m_polyline;
    double m_baseDepthIndex = 0.0;
    std::vector<RouteFork> m_forks;
  };
  std::unordered_map<dp::DrapeID, RouteCacheData> m_routeCache;
  std::map<dp::DrapeID, SubrouteConstPtr> m_subroutes;
};
}  // namespace df
