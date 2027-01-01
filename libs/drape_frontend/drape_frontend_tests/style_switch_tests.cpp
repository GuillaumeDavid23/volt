#include "testing/testing.hpp"

#include "drape_frontend/message_queue.hpp"
#include "drape_frontend/message_subclasses.hpp"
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

// The map follows a car: each move posts the ends of the reads for the tiles that are already there. Read after the
// switch, they stood for the new tiles, and the old map went away before a single new street.
UNIT_TEST(StyleSwitch_ForgetsTheEndsOfTheOldReads)
{
  using Type = df::Message::Type;
  df::TTilesCollection const tiles = {df::TileKey(1, 2, 16)};
  auto const post = [](df::MessageQueue & queue, drape_ptr<df::Message> && message)
  { queue.PushMessage(std::move(message), df::MessagePriority::Normal); };

  df::MessageQueue queue;
  post(queue, make_unique_dp<df::FinishTileReadMessage>(tiles, false /* forceUpdateUserMarks */));
  post(queue, make_unique_dp<df::FlushOverlaysMessage>(df::TOverlaysRenderData()));
  post(queue, make_unique_dp<df::UpdateMapStyleMessage>());
  queue.InstantFilter([](ref_ptr<df::Message> message) { return df::IsObsoleteAfterStyleSwitch(*message); });
  // The tiles of the new style.
  post(queue, make_unique_dp<df::FinishTileReadMessage>(tiles, false /* forceUpdateUserMarks */));

  TEST_EQUAL(queue.GetSize(), 2, ());
  TEST(queue.PopMessage(false /* waitForMessage */)->GetType() == Type::UpdateMapStyle, ());
  TEST(queue.PopMessage(false /* waitForMessage */)->GetType() == Type::FinishTileRead, ());
}
}  // namespace style_switch_tests
