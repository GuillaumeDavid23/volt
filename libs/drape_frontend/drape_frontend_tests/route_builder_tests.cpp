#include "testing/testing.hpp"

#include "drape_frontend/message_queue.hpp"
#include "drape_frontend/message_subclasses.hpp"
#include "drape_frontend/route_builder.hpp"

#include "drape/drape_tests/testing_graphics_context.hpp"

#include <utility>
#include <vector>

namespace route_builder_tests
{
using Flushed = std::vector<std::pair<dp::DrapeID, int /* recacheId */>>;

df::SubrouteConstPtr MakeSubroute(bool isAlternative = false, size_t stylesCount = 1)
{
  auto subroute = std::make_shared<df::Subroute>();
  subroute->m_routeType = df::RouteType::Car;
  // Equal points give no geometry, so that no GPU buffers are needed.
  subroute->m_polyline = m2::PolylineD(std::vector<m2::PointD>(3, m2::PointD(1.0, 1.0)));
  subroute->m_isAlternative = isAlternative;
  subroute->m_styleType = stylesCount == 1 ? df::SubrouteStyleType::Single : df::SubrouteStyleType::Multiple;
  for (size_t i = 0; i < stylesCount; ++i)
  {
    df::SubrouteStyle style("Route");
    style.m_startIndex = i;
    style.m_endIndex = i + 1;
    subroute->m_style.push_back(style);
  }
  return subroute;
}

// The builder of the backend and the queue of the frontend which receives its geometry.
class RouteBuilderTest
{
public:
  RouteBuilderTest()
    : m_builder([this](drape_ptr<df::SubrouteData> && data) {
      m_queue.PushMessage(make_unique_dp<df::FlushSubrouteMessage>(std::move(data)), df::MessagePriority::Normal);
    }, nullptr, nullptr)
  {}

  void Add(dp::DrapeID id, df::SubrouteConstPtr const & subroute)
  {
    m_builder.AddSubroute(Context(), id, subroute, nullptr /* textures */);
  }
  void Recache(int recacheId) { m_builder.Recache(Context(), nullptr /* textures */, recacheId); }

  // The same filter as in FrontendRenderer::UpdateAll.
  void SwitchStyle()
  {
    m_queue.InstantFilter([](ref_ptr<df::Message> msg) { return msg->ContainsRenderState(); });
  }

  Flushed Receive()
  {
    Flushed result;
    while (auto message = m_queue.PopMessage(false /* waitForMessage */))
    {
      TEST(message->GetType() == df::Message::Type::FlushSubroute, ());
      ref_ptr<df::FlushSubrouteMessage> msg = make_ref(message);
      auto const data = msg->AcceptRenderData();
      result.emplace_back(data->m_subrouteId, data->m_recacheId);
    }
    return result;
  }

protected:
  ref_ptr<dp::GraphicsContext> Context() { return make_ref<dp::GraphicsContext>(&m_context); }

  TestingGraphicsContext m_context;
  df::MessageQueue m_queue;
  df::RouteBuilder m_builder;
};

UNIT_CLASS_TEST(RouteBuilderTest, RouteLostOnStyleSwitchIsBuiltAgain)
{
  Add(1, MakeSubroute());
  // The style changes before the frontend has received the route.
  SwitchStyle();
  TEST_EQUAL(Receive(), Flushed(), ());

  Recache(5);
  TEST_EQUAL(Receive(), Flushed({{1, 5}}), ());
}

UNIT_CLASS_TEST(RouteBuilderTest, ReplacedRouteIsNotBuiltAgain)
{
  Add(1, MakeSubroute());
  TEST_EQUAL(Receive(), Flushed({{1, -1}}), ());

  // The route is redrawn (energy colors) just before the guidance starts.
  m_builder.RemoveSubroute(1);
  Add(2, MakeSubroute());
  SwitchStyle();
  Recache(1);
  TEST_EQUAL(Receive(), Flushed({{2, 1}}), ());

  m_builder.RemoveAllSubroutes();
  Recache(2);
  TEST_EQUAL(Receive(), Flushed(), ());
}

UNIT_CLASS_TEST(RouteBuilderTest, AlternativesAreForgottenAtGuidanceStart)
{
  Add(1, MakeSubroute());
  Add(2, MakeSubroute(true /* isAlternative */));
  Add(3, MakeSubroute(false /* isAlternative */, 2 /* stylesCount */));
  TEST_EQUAL(Receive(), Flushed({{1, -1}, {2, -1}, {3, -1}, {3, -1}}), ());

  m_builder.RemoveAlternativeSubroutes();
  Recache(1);
  TEST_EQUAL(Receive(), Flushed({{1, 1}, {3, 1}, {3, 1}}), ());
}
}  // namespace route_builder_tests
