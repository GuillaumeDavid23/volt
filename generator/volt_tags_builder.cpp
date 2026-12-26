#include "generator/volt_tags_builder.hpp"

#include "generator/osm_element.hpp"
#include "generator/osm_source.hpp"
#include "generator/utils.hpp"

#include "indexer/data_header.hpp"
#include "indexer/feature_to_osm.hpp"
#include "indexer/features_vector.hpp"
#include "indexer/ftypes_matcher.hpp"
#include "indexer/volt_tags.hpp"

#include "coding/file_writer.hpp"
#include "coding/files_container.hpp"

#include "geometry/mercator.hpp"

#include "base/geo_object_id.hpp"
#include "base/logging.hpp"
#include "base/string_utils.hpp"

#include <iterator>
#include <string>
#include <string_view>
#include <unordered_map>
#include <unordered_set>
#include <vector>

#include "defines.hpp"

namespace generator
{
namespace
{
// Road tags kept raw on features. An entry ending with ':' keeps every key with that prefix.
// Chosen for lane guidance, vehicle size, comfort, conditional access and signage; see docs/volt/maps/VOLT_TAGS.md.
std::string_view constexpr kWayKeys[] = {"lanes",
                                         "lanes:",
                                         "turn:lanes",
                                         "turn:lanes:",
                                         "destination",
                                         "destination:",
                                         "junction:ref",
                                         "placement",
                                         "placement:",
                                         "change:lanes",
                                         "change:lanes:",
                                         "change",
                                         "width",
                                         "width:",
                                         "lane_markings",
                                         "access:lanes",
                                         "access:lanes:",
                                         "bus:lanes",
                                         "bus:lanes:",
                                         "psv:lanes",
                                         "hgv:lanes",
                                         "motor_vehicle:lanes",
                                         "maxheight",
                                         "maxheight:",
                                         "maxweight",
                                         "maxweight:",
                                         "maxweightrating",
                                         "maxweightrating:",
                                         "maxwidth",
                                         "maxwidth:",
                                         "maxlength",
                                         "maxaxleload",
                                         "hgv",
                                         "hgv:",
                                         "maxspeed:",
                                         "source:maxspeed",
                                         "zone:maxspeed",
                                         "surface",
                                         "smoothness",
                                         "tracktype",
                                         "incline",
                                         "lit",
                                         "shoulder",
                                         "shoulder:",
                                         "overtaking",
                                         "overtaking:",
                                         "motorroad",
                                         "layer",
                                         "seasonal",
                                         "winter_service",
                                         "priority",
                                         "busway",
                                         "busway:",
                                         "bus",
                                         "psv",
                                         "hov",
                                         "oneway:bus",
                                         "oneway:psv",
                                         "access:conditional",
                                         "motor_vehicle:conditional",
                                         "motorcar:conditional"};

// Node tags kept on road nodes that carry one of kNodeTriggers.
std::string_view constexpr kNodeKeys[] = {
    "highway",   "ref",      "name",    "exit_to", "direction",       "stop",
    "crossing",  "barrier",  "railway", "ford",    "traffic_calming", "traffic_signals:direction",
    "maxheight", "maxweight"};

bool IsKeptKey(std::string_view key, auto const & keys)
{
  // Every per-lane key (turn:lanes, psv:lanes, lanes:hov, destination:ref:lanes...) is kept.
  if (key.find("lanes") != std::string_view::npos)
    return true;
  for (std::string_view k : keys)
    if (k.back() == ':' ? key.starts_with(k) : key == k)
      return true;
  return false;
}

// Roads a car may drive on: their nodes are kept, other ways (footways, paths) only give their tags.
bool IsCarRoad(std::string const & highway)
{
  static std::string_view constexpr kRoads[] = {"motorway",      "motorway_link", "trunk",        "trunk_link",
                                                "primary",       "primary_link",  "secondary",    "secondary_link",
                                                "tertiary",      "tertiary_link", "unclassified", "residential",
                                                "living_street", "service",       "road",         "track"};
  for (std::string_view r : kRoads)
    if (highway == r)
      return true;
  return false;
}

// restriction:conditional, restriction:hgv... The upstream restrictions section reads the plain restriction only.
bool IsVehicleRestriction(OsmElement const & e)
{
  for (auto const & t : e.Tags())
    if (t.m_key.starts_with("restriction:") && !t.m_key.starts_with("restriction:bicycle") &&
        !t.m_key.starts_with("restriction:foot"))
      return true;
  return false;
}

bool IsRoadNode(OsmElement const & e)
{
  for (auto const & t : e.Tags())
  {
    if (t.m_key == "highway" &&
        (t.m_value == "stop" || t.m_value == "give_way" || t.m_value == "traffic_signals" || t.m_value == "crossing" ||
         t.m_value == "motorway_junction" || t.m_value == "mini_roundabout"))
      return true;
    if ((t.m_key == "railway" && t.m_value == "level_crossing") || t.m_key == "traffic_calming" ||
        (t.m_key == "ford" && t.m_value == "yes"))
      return true;
  }
  return false;
}
}  // namespace

bool BuildVoltTags(std::string const & mwmPath, std::string const & osmToFeaturePath, std::string const & o5mPath)
{
  std::unordered_multimap<uint64_t, uint32_t> wayToFeatures;
  if (!ForEachOsmId2FeatureId(osmToFeaturePath, [&](auto const & compositeId, uint32_t fid)
  {
    auto const id = compositeId.m_mainId;
    if (id.GetType() == base::GeoObjectId::Type::ObsoleteOsmWay)
      wayToFeatures.emplace(id.GetSerialId(), fid);
  }))
  {
    return false;
  }

  m2::RectD const bounds = feature::DataHeader(mwmPath).GetBounds();
  indexer::VoltTags tags;
  size_t tagsCount = 0;
  size_t skipped = 0;
  size_t splitWays = 0;

  // Nodes come first in the extract: a first pass finds the nodes of this map's car roads.
  std::unordered_set<uint64_t> roadNodes;
  {
    SourceReader reader(o5mPath);
    ProcessOsmElementsFromO5M(reader, [&](OsmElement && e)
    {
      if (e.IsWay() && wayToFeatures.contains(e.m_id) && IsCarRoad(e.GetTag("highway")))
        roadNodes.insert(e.m_nodes.begin(), e.m_nodes.end());
    });
  }

  SourceReader reader(o5mPath);
  ProcessOsmElementsFromO5M(reader, [&](OsmElement && e)
  {
    if (e.IsNode())
    {
      if (!IsRoadNode(e) || !roadNodes.contains(e.m_id) ||
          !bounds.IsPointInside(mercator::FromLatLon(e.m_lat, e.m_lon)))
        return;
      std::vector<indexer::VoltTags::Tag> nodeTags;
      for (auto const & t : e.Tags())
        if (IsKeptKey(t.m_key, kNodeKeys) && indexer::VoltTags::IsValidValue(t.m_value))
          nodeTags.push_back({t.m_key, t.m_value});
      tagsCount += nodeTags.size();
      tags.AddNode({e.m_lat, e.m_lon}, std::move(nodeTags));
      return;
    }

    if (e.IsRelation())
    {
      // Lane connectivity, destination signs and the turn restrictions the restrictions section drops
      // (conditional or for one vehicle): kept on the "from" way, the other members by OSM id.
      std::string const type = e.GetTag("type");
      if (type != "connectivity" && type != "destination_sign" && !(type == "restriction" && IsVehicleRestriction(e)))
        return;
      std::vector<uint64_t> fromWays;
      std::string value;
      for (auto const & m : e.Members())
      {
        char const kind =
            m.m_type == OsmElement::EntityType::Node ? 'n' : (m.m_type == OsmElement::EntityType::Way ? 'w' : 'r');
        if (m.m_role == "from" && m.m_type == OsmElement::EntityType::Way)
          fromWays.push_back(m.m_ref);
        else if (m.m_role == "to" || m.m_role == "via" || m.m_role == "intersection" || m.m_role == "sign")
          value += m.m_role + "=" + kind + std::to_string(m.m_ref) + ";";
      }
      for (auto const & t : e.Tags())
        if (t.m_key != "type")
          value += t.m_key + "=" + t.m_value + ";";
      if (!value.empty())
        value.pop_back();
      if (!indexer::VoltTags::IsValidValue(value))
      {
        ++skipped;
        return;
      }
      std::string const key = type + ":r" + std::to_string(e.m_id);
      for (auto const way : fromWays)
      {
        auto const range = wayToFeatures.equal_range(way);
        for (auto it = range.first; it != range.second; ++it)
        {
          tags.AddFeatureTag(it->second, key, value);
          ++tagsCount;
        }
      }
      return;
    }

    if (!e.IsWay())
      return;
    // Only roads: layer or surface of buildings and parkings are not wanted here.
    if (e.GetTag("highway").empty())
      return;
    auto const range = wayToFeatures.equal_range(e.m_id);
    if (range.first == range.second)
      return;
    // feature_to_osm gives the id of a road split into several features to the first one only: every part
    // carries it here, so a closure or a pack that names the way finds all of it.
    if (std::next(range.first) != range.second)
    {
      for (auto it = range.first; it != range.second; ++it)
        tags.AddFeatureTag(it->second, "osm_way", std::to_string(e.m_id));
      ++splitWays;
    }
    for (auto const & t : e.Tags())
    {
      if (!IsKeptKey(t.m_key, kWayKeys))
        continue;
      if (!indexer::VoltTags::IsValidValue(t.m_value))
      {
        ++skipped;
        continue;
      }
      for (auto it = range.first; it != range.second; ++it)
      {
        tags.AddFeatureTag(it->second, t.m_key, t.m_value);
        ++tagsCount;
      }
    }
  });

  // Rebuilt on a published map (a fix, a restored archive): the old section is removed, not left as a gap.
  // Asked to a reader: the writer's section list is in file order, and IsExist searches a sorted one.
  bool const rebuilt = FilesContainerR(mwmPath).IsExist(indexer::kVoltTagsFileTag);
  FilesContainerW container(mwmPath, FileWriter::OP_WRITE_EXISTING);
  if (rebuilt)
    container.DeleteSection(indexer::kVoltTagsFileTag);
  auto sink = container.GetWriter(indexer::kVoltTagsFileTag);
  auto const pos0 = sink->Pos();
  tags.Serialize(*sink);
  LOG(LINFO,
      ("volt_tags:", tags.FeaturesCount(), "features,", tags.GetNodes().size(), "nodes,", tagsCount, "tags,", splitWays,
       "roads in several features,", skipped, "invalid values skipped,", sink->Pos() - pos0, "bytes"));
  return true;
}

bool BuildVoltOsmIds(std::string const & mwmPath, std::string const & osmToFeaturePath)
{
  // Ids of what an app or an external source refers to: roads, points and named objects. Unnamed areas and lines
  // (buildings, land use) are most features and need none.
  std::vector<bool> wanted;
  {
    FeaturesVectorTest features(mwmPath);
    auto const & isWay = ftypes::IsWayChecker::Instance();
    features.GetVector().ForEach([&](FeatureType & ft, uint32_t fid)
    {
      if (wanted.size() <= fid)
        wanted.resize(fid + 1);
      wanted[fid] = ft.HasName() || ft.GetGeomType() == feature::GeomType::Point || isWay(ft);
    });
  }

  indexer::FeatureIdToGeoObjectIdBimapMem map;
  size_t duplicates = 0;
  if (!ForEachOsmId2FeatureId(osmToFeaturePath, [&](auto const & compositeId, uint32_t fid)
  {
    if (fid >= wanted.size() || !wanted[fid])
      return;
    // A way split into several features keeps its id on the first one only (the map is one to one).
    if (!map.Add(fid, compositeId.m_mainId))
      ++duplicates;
  }))
  {
    return false;
  }

  bool const rebuilt = FilesContainerR(mwmPath).IsExist(FEATURE_TO_OSM_FILE_TAG);
  FilesContainerW container(mwmPath, FileWriter::OP_WRITE_EXISTING);
  if (rebuilt)
    container.DeleteSection(FEATURE_TO_OSM_FILE_TAG);
  auto sink = container.GetWriter(FEATURE_TO_OSM_FILE_TAG);
  auto const pos0 = sink->Pos();
  indexer::FeatureIdToGeoObjectIdSerDes::Serialize(*sink, map);
  LOG(LINFO, ("feature_to_osm:", map.Size(), "features,", duplicates, "ids on several features,", sink->Pos() - pos0,
              "bytes"));
  return true;
}
}  // namespace generator
