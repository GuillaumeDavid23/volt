#include "drape_frontend/horizon_haze.hpp"

#include "drape_frontend/render_state_extension.hpp"

#include "shaders/program_manager.hpp"

#include "drape/glsl_types.hpp"

#include "geometry/angles.hpp"

#include <algorithm>
#include <vector>

namespace df
{
dp::Color GetHorizonHazeColor(dp::Color const & background, bool isDarkMap, double rotationAngle)
{
  // Inclination in a city, see drive_camera.cpp.
  double constexpr kFullHazeAngle = math::DegToRad(50.0);
  dp::Color const sky = isDarkMap ? dp::Color(0x46, 0x74, 0xB4) : dp::Color(0xC2, 0xE0, 0xFC);
  float constexpr kSkyShare = 0.65f;
  float const maxOpacity = isDarkMap ? 0.7f : 0.8f;

  auto const mix = [](uint8_t from, uint8_t to) { return static_cast<uint8_t>(from + (to - from) * kSkyShare); };
  auto const opacity = maxOpacity * std::clamp(rotationAngle / kFullHazeAngle, 0.0, 1.0);
  return {mix(background.GetRed(), sky.GetRed()), mix(background.GetGreen(), sky.GetGreen()),
          mix(background.GetBlue(), sky.GetBlue()), static_cast<uint8_t>(opacity * 255.0)};
}

HorizonHazeRenderer::HorizonHazeRenderer(ref_ptr<dp::GraphicsContext> context)
  : MeshObject(context, DrawPrimitive::TriangleStrip)
{
  // Vulkan has the top of the screen at -1.
  float const top = context->GetApiVersion() == dp::ApiVersion::Vulkan ? -1.0f : 1.0f;
  // In the same units, from the center of the screen.
  float const bottom = 0.3f * top;
  std::vector<float> vertices = {-1.0f, top,    0.0f, 1.0f, 1.0f, top,    0.0f, 1.0f,
                                 -1.0f, bottom, 0.0f, 0.0f, 1.0f, bottom, 0.0f, 0.0f};
  SetBuffer(0 /* bufferInd */, std::move(vertices), sizeof(float) * 4 /* stride */);
  SetAttribute("a_pos", 0 /* bufferInd */, 0 /* offset */, 2 /* componentsCount */);
  SetAttribute("a_tcoord", 0 /* bufferInd */, sizeof(float) * 2 /* offset */, 2 /* componentsCount */);
}

void HorizonHazeRenderer::Render(ref_ptr<dp::GraphicsContext> context, ref_ptr<gpu::ProgramManager> mng,
                                 dp::Color const & color)
{
  if (color.GetAlpha() == 0)
    return;

  auto state = CreateRenderState(gpu::Program::HorizonHaze, DepthLayer::GeometryLayer);
  state.SetDepthTestEnabled(false);
  state.SetBlending(dp::Blending(true));

  gpu::DebugRectProgramParams params;
  params.m_color = glsl::ToVec4(color);
  MeshObject::Render(context, mng->GetProgram(gpu::Program::HorizonHaze), state, mng->GetParamsSetter(), params);
}
}  // namespace df
