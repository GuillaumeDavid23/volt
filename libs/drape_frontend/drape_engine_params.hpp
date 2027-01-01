#pragma once

#include "drape/color.hpp"

#include "geometry/point3d.hpp"

#include <optional>
#include <string>

namespace df
{
// Declaration for custom Arrow3D object.
struct Arrow3dCustomDecl
{
  // Path to arrow mesh .OBJ file.
  std::string m_arrowMeshPath;
  // Path to arrow mesh texture .PNG file.
  // If it's empty, default arrow color is used.
  std::string m_arrowMeshTexturePath;
  // Path to shadow mesh .OBJ file.
  // If it's empty, no shadow or outline will be rendered.
  std::string m_shadowMeshPath;

  // Allows to load files from bundled resources.
  // You must use string identifiers of resources instead of file names.
  bool m_loadFromDefaultResourceFolder = false;

  // Layout of axes (in the plane of map): x - right, y - up,
  // -z - perpendicular to the map's plane directed towards the observer.

  // Offset is in local (model's) coordinates.
  m3::PointF m_offset = m3::PointF(0.0f, 0.0f, 0.0f);
  // Rotation angles.
  m3::PointF m_eulerAngles = m3::PointF(0.0f, 0.0f, 0.0f);
  // Scale values.
  m3::PointF m_scale = m3::PointF(1.0f, 1.0f, 1.0f);

  // Flip U texture coordinate.
  bool m_flipTexCoordU = false;
  // Flip V texture coordinate (enabled in the Drape by default).
  bool m_flipTexCoordV = true;

  // Enable shadow rendering (only in perspective mode).
  // Shadow mesh must exist, otherwise standard one will be used.
  bool m_enableShadow = false;
  // Enabled outline rendering (only in routing mode).
  // Shadow mesh must exist, otherwise standard one will be used.
  bool m_enableOutline = false;

  // Overrides the "Arrow3D" style color; for textured meshes it tints the texture.
  std::optional<dp::Color> m_color;
  // Renders the shadow mesh as a soft halo of this color around the arrow in every mode.
  // Shadow mesh must exist, otherwise no halo is rendered.
  std::optional<dp::Color> m_haloColor;

  // Volt: draw a vehicle in the light of the map, with reflections. The alpha of the texture is then the material and
  // not the opacity, see arrow3d_textured.fsh.glsl.
  bool m_isVehicle = false;
  // Flat mesh of the light on the road, visible at night only. May be empty.
  std::string m_headlightsMeshPath;
};
}  // namespace df
