#pragma once

#include "drape_frontend/line_shape_helper.hpp"
#include "drape_frontend/route_shape.hpp"

#include <vector>

namespace df
{
// Volt: an exit or a fork often leaves the road at 2 or 3 degrees, so the route glided on it and nothing showed the
// place and the side. The route makes a sharp step to the side of the exit there, then comes back to its axis. The
// step only shifts the drawing: the positions and the lengths of the route do not change.

// How much of the shift of a fork is drawn, see a_shift in route.vsh.glsl. Distances are mercator, from the beginning
// of the subroute.
struct ForkFading
{
  float m_strength = 0.0f;  // 0 is the plain route.
  float m_start = 0.0f;     // The forks before it have no shift: the route is on its axis when the car is there.
  float m_factor = 0.0f;    // Growth of the shift after |m_start|.

  float GetStrength(double forkDistance) const;
};

// Only the guidance shows the shift, and not from afar, where the step would be longer than the exit.
ForkFading GetForkFading(bool isFollowing, double carDistance, double zoom);

// Drawn shift of the axis at |distance|, in half-widths of the route, > 0 is to the left.
double GetForkSide(std::vector<RouteFork> const & forks, double distance, ForkFading const & fading);

// Sets the shifts of |segments|, which start at |pathStart|, and inserts the steps. Returns the same segments with the
// normals of the plain route, or nothing without any shift. A step has no length: on the plain route it is a dot,
// which should be drawn under its neighbours.
std::vector<LineSegment> ApplyForks(std::vector<RouteFork> const & forks, double pathStart,
                                    std::vector<LineSegment> & segments);
}  // namespace df
