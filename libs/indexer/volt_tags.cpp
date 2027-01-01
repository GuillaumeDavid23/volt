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
#include <tuple>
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

  // Value dictionary: a value seen kMinRepeats times or more (asphalt, crossing, 2...) is written once.
  size_t constexpr kMinRepeats = 3;
  std::unordered_map<std::string, uint32_t> repeats;
  for (auto const & [fid, tags] : m_features)
    for (auto const & t : tags)
      ++repeats[t.m_value];
  for (auto const & n : m_nodes)
    for (auto const & t : n.m_tags)
      ++repeats[t.m_value];
  std::vector<std::string> values;
  for (auto const & [v, count] : repeats)
    if (count >= kMinRepeats)
      values.push_back(v);
  std::sort(values.begin(), values.end(),
            [&](auto const & l, auto const & r) { return std::tie(repeats[r], l) < std::tie(repeats[l], r); });
  std::unordered_map<std::string, uint32_t> valueIndex;
  for (uint32_t i = 0; i < values.size(); ++i)
    valueIndex.emplace(values[i], i + 1);

  WriteToSink(writer, kVersion);
  WriteVarUint(writer, keys.size());
  for (auto const & k : keys)
    rw::Write(writer, k);
  WriteVarUint(writer, values.size());
  for (auto const & v : values)
    rw::Write(writer, v);

  auto const writeTags = [&](std::vector<Tag> const & tags)
  {
    WriteVarUint(writer, tags.size());
    for (auto const & t : tags)
    {
      WriteVarUint(writer, keyIndex.at(t.m_key));
      // 0: the value follows; i > 0: value i - 1 of the dictionary.
      auto const it = valueIndex.find(t.m_value);
      WriteVarUint(writer, it == valueIndex.end() ? 0 : it->second);
      if (it == valueIndex.end())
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
  std::vector<std::string> values(ReadVarUint<uint64_t>(src));
  for (auto & v : values)
    rw::Read(src, v);

  auto const readTags = [&]()
  {
    std::vector<Tag> tags(ReadVarUint<uint64_t>(src));
    for (auto & t : tags)
    {
      auto const keyIdx = ReadVarUint<uint32_t>(src);
      ASSERT_LESS(keyIdx, keys.size(), ());
      t.m_key = keys[keyIdx];
      auto const valueIdx = ReadVarUint<uint32_t>(src);
      ASSERT_LESS_OR_EQUAL(valueIdx, values.size(), ());
      if (valueIdx == 0)
        rw::Read(src, t.m_value);
      else
        t.m_value = values[valueIdx - 1];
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

std::vector<std::pair<uint32_t, std::string>> VoltTags::LoadFeatureTag(FilesContainerR const & container,
                                                                       std::string_view key)
{
  if (!container.IsExist(kVoltTagsFileTag))
    return {};
  auto reader = container.GetReader(kVoltTagsFileTag);
  // At once: thousands of small reads would each go to the file.
  std::vector<uint8_t> buffer(base::checked_cast<size_t>(reader.Size()));
  reader.Read(0, buffer.data(), buffer.size());
  MemReader memory(buffer.data(), buffer.size());
  return ReadFeatureTag(memory, key);
}

std::vector<std::pair<uint32_t, std::string>> VoltTags::ReadFeatureTag(Reader & reader, std::string_view key)
{
  ReaderSource<Reader &> src(reader);
  // A newer map stays usable, without its tags.
  if (ReadPrimitiveFromSource<uint8_t>(src) != kVersion)
    return {};

  std::string text;
  auto const keysCount = ReadVarUint<uint32_t>(src);
  uint32_t wanted = keysCount;
  for (uint32_t i = 0; i < keysCount; ++i)
  {
    rw::Read(src, text);
    if (text == key)
      wanted = i;
  }
  if (wanted == keysCount)
    return {};
  std::vector<std::string> values(ReadVarUint<uint64_t>(src));
  for (auto & v : values)
    rw::Read(src, v);

  std::vector<std::pair<uint32_t, std::string>> res;
  auto const featuresCount = ReadVarUint<uint64_t>(src);
  uint32_t fid = 0;
  for (uint64_t i = 0; i < featuresCount; ++i)
  {
    fid += ReadVarUint<uint32_t>(src);
    for (auto left = ReadVarUint<uint64_t>(src); left > 0; --left)
    {
      auto const keyIdx = ReadVarUint<uint32_t>(src);
      auto const valueIdx = ReadVarUint<uint32_t>(src);
      if (valueIdx == 0)
        rw::Read(src, text);
      if (keyIdx == wanted)
        res.emplace_back(fid, valueIdx == 0 ? text : values[valueIdx - 1]);
    }
  }
  return res;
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
