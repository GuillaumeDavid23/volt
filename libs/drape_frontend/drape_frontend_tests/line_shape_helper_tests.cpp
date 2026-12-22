#include "testing/testing.hpp"

#include "drape_frontend/line_shape_helper.hpp"

#include "drape/glsl_func.hpp"

#include <cmath>

namespace line_shape_helper_tests
{
// Opposite normals (a route that turns back on itself) must give a round join, never an exception.
UNIT_TEST(GenerateJoinNormals_UTurn)
{
  // Rounded so that the dot product is just below -1.
  glsl::vec2 const n1 = glsl::normalize(glsl::vec2(0.6f, 0.8f));
  glsl::vec2 const n2(-n1.x * 1.0000001f, -n1.y * 1.0000001f);
  for (bool const isLeft : {true, false})
  {
    auto const normals = df::GenerateJoinNormals(dp::LineJoin::RoundJoin, n1, n2, 2.0f, isLeft, 1.0f, nullptr);
    TEST_EQUAL(normals.size() % 3, 0, ());
    TEST_GREATER_OR_EQUAL(normals.size(), 3, ());
    for (auto const & n : normals)
      TEST(std::isfinite(n.x) && std::isfinite(n.y), ());
  }
}
}  // namespace line_shape_helper_tests
