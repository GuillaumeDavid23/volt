#include "testing/testing.hpp"

#include "drape_frontend/building_height.hpp"

namespace building_height_tests
{
using df::BuildingKind, df::EstimateBuildingHeightInMeters;

UNIT_TEST(BuildingHeight_GrowsFromShedToHouseToBlock)
{
  double const shed = EstimateBuildingHeightInMeters(BuildingKind::Regular, 12.0);
  double const house = EstimateBuildingHeightInMeters(BuildingKind::Regular, 110.0);
  double const block = EstimateBuildingHeightInMeters(BuildingKind::Regular, 600.0);
  TEST_LESS(shed, house, ());
  TEST_LESS(house, block, ());
  // A warehouse is wide but lower than a block of flats.
  TEST_LESS(EstimateBuildingHeightInMeters(BuildingKind::Regular, 8000.0), block, ());
}

UNIT_TEST(BuildingHeight_KindBeatsFootprint)
{
  TEST_LESS(EstimateBuildingHeightInMeters(BuildingKind::Garage, 200.0), 3.0, ());

  double const chapel = EstimateBuildingHeightInMeters(BuildingKind::PlaceOfWorship, 60.0);
  double const church = EstimateBuildingHeightInMeters(BuildingKind::PlaceOfWorship, 700.0);
  double const cathedral = EstimateBuildingHeightInMeters(BuildingKind::PlaceOfWorship, 7000.0);
  TEST_LESS(chapel, church, ());
  TEST_LESS(church, cathedral, ());
  TEST_LESS_OR_EQUAL(cathedral, 18.0, ());
}
}  // namespace building_height_tests
