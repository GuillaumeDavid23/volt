#pragma once

#include "geometry/latlon.hpp"

#include <cstdint>
#include <map>
#include <optional>
#include <string>
#include <string_view>
#include <utility>
#include <vector>

class FilesContainerR;
class Reader;
class Writer;

namespace indexer
{
inline constexpr char kVoltTagsFileTag[] = "volt_tags";

// VoltNav "volt_tags" section: raw OSM tags kept for features we may use later (lane guidance, vehicle size, comfort,
// conditional access) and for road nodes that are not features (stop, give_way, motorway_junction...).
// Keys are stored by name, so a new tag needs no format change and an older app simply never opens the section.
// Values are the raw OSM strings, checked only for length and control characters.
class VoltTags
{
public:
  static constexpr uint8_t kVersion = 1;
  // A sanity bound, not a format limit (lengths are varints): a destination_sign relation with many sign and
  // intersection members reaches 1.1 KB (Bas-Rhin, 26/12).
  static constexpr size_t kMaxValueLength = 4096;

  struct Tag
  {
    std::string m_key;
    std::string m_value;
    friend bool operator==(Tag const & l, Tag const & r) = default;
  };

  struct Node
  {
    ms::LatLon m_point;
    std::vector<Tag> m_tags;
  };

  // Returns false when the value must not be kept (empty, too long, control characters).
  static bool IsValidValue(std::string_view value);

  void AddFeatureTag(uint32_t featureId, std::string key, std::string value);
  void AddNode(ms::LatLon const & point, std::vector<Tag> tags);

  std::vector<Tag> const * GetFeatureTags(uint32_t featureId) const;
  std::optional<std::string> GetFeatureTag(uint32_t featureId, std::string_view key) const;
  std::vector<Node> const & GetNodes() const { return m_nodes; }
  size_t FeaturesCount() const { return m_features.size(); }

  void Serialize(Writer & writer) const;
  void Deserialize(Reader & reader);

  // Empty when the mwm has no such section (maps made before it, or other producers).
  static std::optional<VoltTags> Load(FilesContainerR const & container);

  // The values of one key only, sorted by feature: much lighter than Load on a phone. Empty without the section.
  static std::vector<std::pair<uint32_t, std::string>> LoadFeatureTag(FilesContainerR const & container,
                                                                      std::string_view key);
  static std::vector<std::pair<uint32_t, std::string>> ReadFeatureTag(Reader & reader, std::string_view key);

private:
  std::map<uint32_t, std::vector<Tag>> m_features;
  std::vector<Node> m_nodes;
};
}  // namespace indexer
