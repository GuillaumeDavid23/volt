#include "testing/testing.hpp"

#include "indexer/volt_tags.hpp"

#include "coding/reader.hpp"
#include "coding/writer.hpp"

#include <cstdint>
#include <string>
#include <utility>
#include <vector>

namespace volt_tags_tests
{
using indexer::VoltTags;

UNIT_TEST(VoltTags_RoundTrip)
{
  VoltTags tags;
  tags.AddFeatureTag(7, "lanes", "3");
  tags.AddFeatureTag(7, "destination:lanes", "Paris|Paris;Lille|Lille");
  tags.AddFeatureTag(7, "lanes", "4");  // A later element of a merged feature does not replace the first.
  tags.AddFeatureTag(120000, "maxheight", "3.5");
  // Frequent values go to the dictionary.
  tags.AddFeatureTag(8000, "lanes", "3");
  tags.AddFeatureTag(9000, "turn:lanes", "3");
  tags.AddNode({50.123456789, 1.987654321}, {{"highway", "motorway_junction"}, {"ref", "12"}});
  tags.AddNode({49.9, 2.3}, {{"highway", "give_way"}});

  std::vector<uint8_t> buffer;
  {
    MemWriter<std::vector<uint8_t>> writer(buffer);
    tags.Serialize(writer);
  }

  VoltTags read;
  MemReader reader(buffer.data(), buffer.size());
  read.Deserialize(reader);

  TEST_EQUAL(read.FeaturesCount(), 4, ());
  TEST_EQUAL(read.GetFeatureTag(8000, "lanes"), std::string("3"), ());
  TEST_EQUAL(read.GetFeatureTag(9000, "turn:lanes"), std::string("3"), ());
  TEST_EQUAL(read.GetFeatureTag(7, "lanes"), std::string("3"), ());
  TEST_EQUAL(read.GetFeatureTag(7, "destination:lanes"), std::string("Paris|Paris;Lille|Lille"), ());
  TEST_EQUAL(read.GetFeatureTag(120000, "maxheight"), std::string("3.5"), ());
  TEST(!read.GetFeatureTag(8, "lanes"), ());
  TEST(!read.GetFeatureTag(8000, "turn:lanes"), ());
  TEST(!read.GetFeatureTag(7, "width"), ());

  auto const & nodes = read.GetNodes();
  TEST_EQUAL(nodes.size(), 2, ());
  // Sorted by latitude; coordinates kept to 1e-7 degree.
  TEST_ALMOST_EQUAL_ABS(nodes[0].m_point.m_lat, 49.9, 1e-7, ());
  TEST_ALMOST_EQUAL_ABS(nodes[1].m_point.m_lat, 50.1234568, 1e-7, ());
  TEST_ALMOST_EQUAL_ABS(nodes[1].m_point.m_lon, 1.9876543, 1e-7, ());
  TEST_EQUAL(nodes[1].m_tags.size(), 2, ());
  TEST_EQUAL(nodes[1].m_tags[1].m_value, "12", ());
}

UNIT_TEST(VoltTags_ReadsOneKey)
{
  VoltTags tags;
  tags.AddFeatureTag(7, "lanes", "3");
  tags.AddFeatureTag(7, "destination", "Paris;Lille");
  tags.AddFeatureTag(8, "surface", "asphalt");
  for (uint32_t id : {10, 20, 30})
    tags.AddFeatureTag(id, "lanes", "2");
  tags.AddNode({49.9, 2.3}, {{"highway", "give_way"}});

  std::vector<uint8_t> buffer;
  MemWriter<std::vector<uint8_t>> writer(buffer);
  tags.Serialize(writer);

  MemReader reader(buffer.data(), buffer.size());
  std::vector<std::pair<uint32_t, std::string>> const expected = {{7, "3"}, {10, "2"}, {20, "2"}, {30, "2"}};
  TEST_EQUAL(VoltTags::ReadFeatureTag(reader, "lanes"), expected, ());
  TEST(VoltTags::ReadFeatureTag(reader, "width").empty(), ());
}

UNIT_TEST(VoltTags_RejectsBadValues)
{
  TEST(VoltTags::IsValidValue("yes"), ());
  TEST(!VoltTags::IsValidValue(""), ());
  TEST(!VoltTags::IsValidValue("a\nb"), ());
  TEST(!VoltTags::IsValidValue(std::string(VoltTags::kMaxValueLength + 1, 'x')), ());
  TEST(VoltTags::IsValidValue(std::string(VoltTags::kMaxValueLength, 'x')), ());
}
}  // namespace volt_tags_tests
