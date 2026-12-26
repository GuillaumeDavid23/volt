#pragma once

#include "drape/color.hpp"
#include "drape/mesh_object.hpp"

namespace gpu
{
class ProgramManager;
}  // namespace gpu

namespace df
{
// Volt: the map fades to the color of the sky at the top of an inclined view. It gives depth to the scene, and the
// far streets, too small to be read, do not catch the eye of the driver.

/// @param rotationAngle inclination of the view in radians, 0 for a flat map.
/// @return color with the opacity at the top of the screen, transparent for a flat map.
dp::Color GetHorizonHazeColor(dp::Color const & background, bool isDarkMap, double rotationAngle);

class HorizonHazeRenderer : public dp::MeshObject
{
public:
  explicit HorizonHazeRenderer(ref_ptr<dp::GraphicsContext> context);

  void Render(ref_ptr<dp::GraphicsContext> context, ref_ptr<gpu::ProgramManager> mng, dp::Color const & color);
};
}  // namespace df
