#include "testing/testing.hpp"

#include "drape_frontend/route_renderer.hpp"

#include "drape/overlay_handle.hpp"
#include "drape/overlay_tree.hpp"
#include "drape/pointers.hpp"

#include "geometry/any_rect2d.hpp"
#include "geometry/screenbase.hpp"

#include <algorithm>

namespace route_arrow_names_tests
{
class TestHandle : public dp::OverlayHandle
{
public:
  TestHandle(uint32_t id, m2::RectD const & rect, bool isLineText, kml::MarkId markId = kml::kInvalidMarkId)
    : OverlayHandle(dp::OverlayID(FeatureID({}, id), markId, {}, 0 /* index */), dp::Center, id /* priority */,
                    1 /* minVisibleScale */, false /* isBillboard */)
    , m_rect(rect)
    , m_isLineText(isLineText)
  {}

  m2::RectD GetPixelRect(ScreenBase const &, bool) const override { return m_rect; }
  void GetPixelShape(ScreenBase const &, bool, Rects & rects) const override
  {
    // Glyphs of a diagonal text, which are far from the corners of its rectangle.
    size_t constexpr kGlyphs = 10;
    m2::PointD const step((m_rect.maxX() - m_rect.minX()) / kGlyphs, (m_rect.maxY() - m_rect.minY()) / kGlyphs);
    for (size_t i = 0; i < kGlyphs; ++i)
    {
      m2::PointD const corner = m_rect.LeftBottom() + m2::PointD(step.x * i, step.y * i);
      rects.emplace_back(m2::PointF(corner), m2::PointF(corner + step));
    }
  }
  bool HasLinearFeatureShape() const override { return m_isLineText; }

private:
  m2::RectD const m_rect;
  bool const m_isLineText;
};

bool IsShown(TestHandle & handle, std::vector<m2::RectF> obstacles, std::vector<m2::RectF> const & controls = {})
{
  ScreenBase screen;
  screen.OnSize(0, 0, 1000, 1000);

  dp::OverlayTree tree(1.0 /* visualScale */);
  tree.SetObstacles(std::move(obstacles));
  tree.SetScreenObstacles(controls);
  tree.StartOverlayPlacing(screen, 17);
  tree.Add(make_ref(&handle));
  tree.EndOverlayPlacing();
  bool const isShown = handle.IsVisible();
  tree.Clear();
  return isShown;
}

UNIT_TEST(RouteArrow_IsNotCoveredByStreetName)
{
  m2::RectD const rect(100, 100, 300, 300);
  TestHandle name(1, rect, true /* isLineText */);
  TEST(IsShown(name, {}), ());
  TEST(!IsShown(name, {m2::RectF(190, 190, 210, 210)}), ("On the letters"));
  TEST(IsShown(name, {m2::RectF(110, 270, 130, 290)}), ("In the rectangle, but far from the letters"));
  TEST(IsShown(name, {m2::RectF(500, 500, 520, 520)}), ());

  TestHandle icon(2, rect, false /* isLineText */);
  TEST(IsShown(icon, {m2::RectF(190, 190, 210, 210)}), ("Road shields and speed cameras stay"));
  icon.SetAvoidsObstacles(true);
  TEST(!IsShown(icon, {m2::RectF(190, 190, 210, 210)}), ("Traffic lights and names of places leave the arrow"));
  TEST(IsShown(icon, {m2::RectF(500, 500, 520, 520)}), ("They stay beside the arrow"));
}

UNIT_TEST(ScreenObstacles_OnlyUserMarksUnderTheControls)
{
  m2::RectD const rect(100, 100, 300, 300);
  std::vector<m2::RectF> const button = {m2::RectF(190, 190, 210, 210)};
  std::vector<m2::RectF> const farButton = {m2::RectF(500, 500, 520, 520)};

  TestHandle street(1, rect, true /* isLineText */);
  TestHandle town(2, rect, false /* isLineText */);
  TestHandle flag(3, rect, false /* isLineText */, 7 /* markId */);
  TEST(!IsShown(street, {}, button), ());
  TEST(!IsShown(town, {}, button), ());
  TEST(IsShown(flag, {}, button), ("The destination and the search results stay"));
  TEST(IsShown(street, {}, farButton), ());
  TEST(IsShown(town, {}, farButton), ());
  TEST(IsShown(town, button, farButton), ("Only the overlays that ask for it leave the arrow"));
}

UNIT_TEST(RouteArrow_NamedPlaceLeavesItWhole)
{
  ScreenBase screen;
  screen.OnSize(0, 0, 1000, 1000);
  std::vector<m2::RectF> const arrow = {m2::RectF(190, 190, 210, 210)};

  // The symbol of a place is under the arrow and its name is beside it.
  auto const isNameShown = [&](std::vector<m2::RectF> const & obstacles)
  {
    TestHandle symbol(1, m2::RectD(180, 180, 220, 220), false /* isLineText */);
    TestHandle name(1, m2::RectD(180, 230, 220, 250), false /* isLineText */);
    symbol.SetAvoidsObstacles(true);
    name.SetAvoidsObstacles(true);
    name.SetOverlayRank(dp::OverlayRank1);
    dp::OverlayTree tree(1.0 /* visualScale */);
    tree.SetObstacles(std::vector<m2::RectF>(obstacles));
    tree.StartOverlayPlacing(screen, 17);
    tree.Add(make_ref(&symbol));
    tree.Add(make_ref(&name));
    tree.EndOverlayPlacing();
    bool const isShown = name.IsVisible();
    tree.Clear();
    return isShown;
  };
  TEST(isNameShown({}), ());
  TEST(!isNameShown(arrow), ("A name without its symbol means nothing"));
}

UNIT_TEST(RouteArrow_PixelRectsFollowTheArrow)
{
  ScreenBase screen;
  screen.OnSize(0, 0, 1000, 1000);
  screen.SetFromRect(m2::AnyRectD(m2::RectD(5.0, 47.0, 5.01, 47.01)));

  // East, then north: the turn is in the middle of the screen.
  m2::PolylineD const route({{5.0, 47.005}, {5.005, 47.005}, {5.005, 47.01}});
  float constexpr kHalfWidth = 10.0f;
  TEST(df::GetArrowPixelRects(route, {}, kHalfWidth, screen).empty(), ());

  df::ArrowBorders arrow;
  arrow.m_startDistance = 0.0045;
  arrow.m_endDistance = 0.0055;
  auto const contains = [](std::vector<m2::RectF> const & rects, m2::PointD const & pt)
  { return std::ranges::any_of(rects, [&](m2::RectF const & r) { return r.IsPointInside(m2::PointF(pt)); }); };

  auto const flat = df::GetArrowPixelRects(route, {arrow}, kHalfWidth, screen);
  for (m2::PointD const & pt : {m2::PointD(5.0045, 47.005), m2::PointD(5.005, 47.005), m2::PointD(5.005, 47.0055)})
    TEST(contains(flat, screen.GtoP(pt)), (pt));
  TEST(!contains(flat, screen.GtoP({5.002, 47.005})), ("The route before the arrow keeps its names"));
  TEST(!contains(flat, screen.GtoP({5.005, 47.008})), ("The route after the arrow keeps its names"));

  screen.ApplyPerspective(0.7, 0.7, 0.7);
  auto const tilted = df::GetArrowPixelRects(route, {arrow}, kHalfWidth, screen);
  TEST(contains(tilted, screen.PtoP3d(screen.GtoP({5.005, 47.005}))), ());
  TEST_LESS(tilted.back().SizeX(), tilted.front().SizeX(), ("The end of the arrow is farther"));
}
}  // namespace route_arrow_names_tests
