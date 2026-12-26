#include "indexer/volt_tags.hpp"

#include "coding/files_container.hpp"
#include "coding/read_write_utils.hpp"
#include "coding/reader.hpp"
#include "coding/varint.hpp"
#include "coding/write_to_sink.hpp"
#include "coding/writer.hpp"

#include "base/assert.hpp"
#include "base/checked_cast.hpp"

#include <algorithm>
#include <cmath>
#include <unordered_map>

namespace indexer
{
namespace
{
double constexpr kCoordFactor = 1e7;

int64_t ToFixed(double deg)
{
  return std::llround(deg * kCoordFactor);
}
}  // namespace

bool VoltTags::IsValidValue(std::string_view value)
{
  if (value.empty() || value.size() > kMaxValueLength)
    return false;
  return std::none_of(value.begin(), value.end(), [](char c) { return static_cast<unsigned char>(c) < 0x20; });
}

void VoltTags::AddFeatureTag(uint32_t featureId, std::string key, std::string value)
{
  ASSERT(IsValidValue(value), (key, value));
  auto & tags = m_features[featureId];
  for (auto const & t : tags)
    if (t.m_key == key)
      return;  // The first OSM element of a merged feature wins.
  tags.push_back({std::move(key), std::move(value)});
}

void VoltTags::AddNode(ms::LatLon const & point, std::vector<Tag> tags)
{
  m_nodes.push_back({point, std::move(tags)});
}

std::vector<VoltTags::Tag> const * VoltTags::GetFeatureTags(uint32_t featureId) const
{
  auto const it = m_features.find(featureId);
  return it == m_features.end() ? nullptr : &it->second;
}

std::optional<std::string> VoltTags::GetFeatureTag(uint32_t featureId, std::string_view key) const
{
  if (auto const * tags = GetFeatureTags(featureId))
    for (auto const & t : *tags)
      if (t.m_key == key)
        return t.m_value;
  return {};
}

void VoltTags::Serialize(Writer & writer) const
{
  // Key dictionary, so each tag costs a small index plus its value.
  std::vector<std::string> keys;
  std::unordered_map<std::string, uint32_t> keyIndex;
  auto const indexOf = [&](std::string const & key)
  {
    auto const [it, inserted] = keyIndex.emplace(key, base::checked_cast<uint32_t>(keys.size()));
    if (inserted)
      keys.push_back(key);
    return it->second;
  };
  for (auto const & [fid, tags] : m_features)
    for (auto const & t : tags)
      indexOf(t.m_key);
  for (auto const & n : m_nodes)
    for (auto const & t : n.m_tags)
      indexOf(t.m_key);

  WriteToSink(writer, kVersion);
  WriteVarUint(writer, keys.size());
  for (auto const & k : keys)
    rw::Write(writer, k);

  auto const writeTags = [&](std::vector<Tag> const & tags)
  {
    WriteVarUint(writer, tags.size());
    for (auto const & t : tags)
    {
      WriteVarUint(writer, keyIndex.at(t.m_key));
      rw::Write(writer, t.m_value);
    }
  };

  WriteVarUint(writer, m_features.size());
  uint32_t prevFid = 0;
  for (auto const & [fid, tags] : m_features)
  {
    WriteVarUint(writer, fid - prevFid);
    prevFid = fid;
    writeTags(tags);
  }

  auto nodes = m_nodes;
  std::sort(nodes.begin(), nodes.end(), [](Node const & l, Node const & r)
  { return std::tie(l.m_point.m_lat, l.m_point.m_lon) < std::tie(r.m_point.m_lat, r.m_point.m_lon); });
  WriteVarUint(writer, nodes.size());
  int64_t prevLat = 0;
  int64_t prevLon = 0;
  for (auto const & n : nodes)
  {
    int64_t const lat = ToFixed(n.m_point.m_lat);
    int64_t const lon = ToFixed(n.m_point.m_lon);
    WriteVarInt(writer, lat - prevLat);
    WriteVarInt(writer, lon - prevLon);
    prevLat = lat;
    prevLon = lon;
    writeTags(n.m_tags);
  }
}

void VoltTags::Deserialize(Reader & reader)
{
  ReaderSource<Reader &> src(reader);
  auto const version = ReadPrimitiveFromSource<uint8_t>(src);
  CHECK_EQUAL(version, kVersion, ("Unknown volt_tags version"));

  std::vector<std::string> keys(ReadVarUint<uint64_t>(src));
  for (auto & k : keys)
    rw::Read(src, k);

  auto const readTags = [&]()
  {
    std::vector<Tag> tags(ReadVarUint<uint64_t>(src));
    for (auto & t : tags)
    {
      auto const keyIdx = ReadVarUint<uint32_t>(src);
      ASSERT_LESS(keyIdx, keys.size(), ());
      t.m_key = keys[keyIdx];
      rw::Read(src, t.m_value);
    }
    return tags;
  };

  m_features.clear();
  auto const featuresCount = ReadVarUint<uint64_t>(src);
  uint32_t fid = 0;
  for (uint64_t i = 0; i < featuresCount; ++i)
  {
    fid += ReadVarUint<uint32_t>(src);
    m_features.emplace_hint(m_features.end(), fid, readTags());
  }

  m_nodes.clear();
  m_nodes.resize(ReadVarUint<uint64_t>(src));
  int64_t lat = 0;
  int64_t lon = 0;
  for (auto & n : m_nodes)
  {
    lat += ReadVarInt<int64_t>(src);
    lon += ReadVarInt<int64_t>(src);
    n.m_point = ms::LatLon(lat / kCoordFactor, lon / kCoordFactor);
    n.m_tags = readTags();
  }
}

std::optional<VoltTags> VoltTags::Load(FilesContainerR const & container)
{
  if (!container.IsExist(kVoltTagsFileTag))
    return {};
  auto reader = container.GetReader(kVoltTagsFileTag);
  VoltTags tags;
  tags.Deserialize(*reader.GetPtr());
  return tags;
}
}  // namespace indexer
