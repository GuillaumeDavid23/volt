#include "testing/testing.hpp"

#include "drape_frontend/render_state_extension.hpp"

#include "shaders/programs.hpp"

namespace style_switch_tests
{
using df::CreateRenderState;
using df::DepthLayer;
using df::IsStyleSwitchSafe;

UNIT_TEST(StyleSwitch_KeepsRoadsAreasAndBuildings)
{
  TEST(IsStyleSwitchSafe(CreateRenderState(gpu::Program::Area, DepthLayer::GeometryLayer)), ());
  TEST(IsStyleSwitchSafe(CreateRenderState(gpu::Program::Line, DepthLayer::GeometryLayer)), ());
  TEST(IsStyleSwitchSafe(CreateRenderState(gpu::Program::DashedLine, DepthLayer::GeometryLayer)), ());
  TEST(IsStyleSwitchSafe(CreateRenderState(gpu::Program::Area3d, DepthLayer::Geometry3dLayer)), ());
  TEST(IsStyleSwitchSafe(CreateRenderState(gpu::Program::TransparentArea, DepthLayer::BuildingShadowLayer)), ());
}

// The texture of the symbols is recreated, and the overlay trees are cleared.
UNIT_TEST(StyleSwitch_DropsSymbolsAndOverlays)
{
  TEST(!IsStyleSwitchSafe(CreateRenderState(gpu::Program::PathSymbol, DepthLayer::GeometryLayer)), ());
  TEST(!IsStyleSwitchSafe(CreateRenderState(gpu::Program::Texturing, DepthLayer::OverlayLayer)), ());
  TEST(!IsStyleSwitchSafe(CreateRenderState(gpu::Program::TextOutlined, DepthLayer::OverlayLayer)), ());
  TEST(!IsStyleSwitchSafe(CreateRenderState(gpu::Program::ColoredSymbol, DepthLayer::RoutingMarkLayer)), ());
  TEST(!IsStyleSwitchSafe(CreateRenderState(gpu::Program::Line, DepthLayer::UserLineLayer)), ());
}
}  // namespace style_switch_tests
