#include "testing/testing.hpp"

#include "drape_frontend/requested_tiles.hpp"

namespace requested_tiles_tests
{
using df::RequestedTiles;
using df::TileKey;

struct Params
{
  explicit Params(RequestedTiles & tiles) { tiles.GetParams(m_screen, m_have3dBuildings, m_force, m_forceUserMarks); }

  ScreenBase m_screen;
  bool m_have3dBuildings = false;
  bool m_force = false;
  bool m_forceUserMarks = false;
};

void Request(RequestedTiles & tiles, int x, bool force, bool forceUserMarks)
{
  tiles.Set(ScreenBase(), false /* have3dBuildings */, force, forceUserMarks, {TileKey(x, 0, 16)});
}

// While a route is followed, the camera asks for tiles at each frame.
UNIT_TEST(RequestedTiles_KeepsUserMarksUpdateUntilItIsRead)
{
  RequestedTiles tiles;
  Request(tiles, 1, false /* force */, true /* forceUserMarks */);
  Request(tiles, 2, false /* force */, false /* forceUserMarks */);

  TEST(tiles.GetTiles() == df::TTilesCollection{TileKey(2, 0, 16)}, ());
  Params const params(tiles);
  TEST(params.m_forceUserMarks, ());
  TEST(!params.m_force, ());
}

UNIT_TEST(RequestedTiles_KeepsSceneUpdateUntilItIsRead)
{
  RequestedTiles tiles;
  Request(tiles, 1, true /* force */, false /* forceUserMarks */);
  Request(tiles, 2, false /* force */, false /* forceUserMarks */);

  Params const params(tiles);
  TEST(params.m_force, ());
  TEST(!params.m_forceUserMarks, ());
}

UNIT_TEST(RequestedTiles_UpdatesOnlyOnce)
{
  RequestedTiles tiles;
  Request(tiles, 1, true /* force */, true /* forceUserMarks */);
  Params const first(tiles);
  TEST(first.m_force && first.m_forceUserMarks, ());

  Request(tiles, 2, false /* force */, false /* forceUserMarks */);
  Params const second(tiles);
  TEST(!second.m_force && !second.m_forceUserMarks, ());
}
}  // namespace requested_tiles_tests
