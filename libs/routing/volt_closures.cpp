#include "routing/volt_closures.hpp"

#include "routing_common/car_model.hpp"

#include "indexer/data_source.hpp"
#include "indexer/feature.hpp"
#include "indexer/feature_data.hpp"
#include "indexer/ftypes_matcher.hpp"
#include "indexer/scales.hpp"

#include "platform/country_file.hpp"
#include "platform/platform.hpp"
#include "platform/settings.hpp"

#include "geometry/mercator.hpp"

#include "base/string_utils.hpp"

#include <fstream>
#include <iomanip>
#include <iterator>
#include <sstream>

namespace routing::volt
{
namespace
{
std::string_view constexpr kColumns = "event_id\troad\tmwm\tversion\tfeature\tsegment\tforward";

std::string Clean(std::string text)
{
  for (auto & c : text)
    if (c == '\t' || c == '\n' || c == '\r')
      c = ' ';
  return text;
}

std::vector<std::string_view> Split(std::string_view text, char sep)
{
  std::vector<std::string_view> parts;
  size_t begin = 0;
  while (true)
  {
    auto const end = text.find(sep, begin);
    parts.push_back(text.substr(begin, end == std::string_view::npos ? std::string_view::npos : end - begin));
    if (end == std::string_view::npos)
      return parts;
    begin = end + 1;
  }
}

template <typename T>
bool ToInt(std::string_view text, T & value)
{
  return strings::to_any(text, value);
}
}  // namespace

std::optional<ClosuresFile> ParseClosures(std::string_view text)
{
  ClosuresFile file;
  bool header = false;
  bool columns = false;
  bool validity = false;
  for (auto line : Split(text, '\n'))
  {
    if (line.ends_with('\r'))
      line.remove_suffix(1);
    if (line.empty())
      continue;
    auto const fields = Split(line, '\t');
    if (!header)
    {
      if (fields.front() != kClosuresFormat)
        return {};
      header = true;
      for (size_t i = 1; i < fields.size(); ++i)
        if (fields[i].starts_with("produced_s="))
          ToInt(fields[i].substr(11), file.m_producedS);
        else if (fields[i].starts_with("valid_until_s="))
          validity = ToInt(fields[i].substr(14), file.m_validUntilS);
      if (!validity)
        return {};
      continue;
    }
    if (!columns)
    {
      if (line != kColumns)
        return {};
      columns = true;
      continue;
    }
    if (fields.size() != 7)
      continue;
    ClosedSegment s;
    s.m_eventId = std::string(fields[0]);
    s.m_road = std::string(fields[1]);
    s.m_mwmName = std::string(fields[2]);
    if (s.m_eventId.empty() || s.m_mwmName.empty() || !ToInt(fields[3], s.m_mwmVersion) ||
        !ToInt(fields[4], s.m_featureId) || !ToInt(fields[5], s.m_segmentIdx) || (fields[6] != "1" && fields[6] != "0"))
      continue;
    s.m_forward = fields[6] == "1";
    file.m_segments.push_back(std::move(s));
  }
  if (!columns)
    return {};
  return file;
}

std::string FormatClosures(ClosuresFile const & file)
{
  std::ostringstream out;
  out << kClosuresFormat << "\tproduced_s=" << file.m_producedS << "\tvalid_until_s=" << file.m_validUntilS << '\n'
      << kColumns << '\n';
  for (auto const & s : file.m_segments)
  {
    out << Clean(s.m_eventId) << '\t' << Clean(s.m_road) << '\t' << Clean(s.m_mwmName) << '\t' << s.m_mwmVersion << '\t'
        << s.m_featureId << '\t' << s.m_segmentIdx << '\t' << (s.m_forward ? 1 : 0) << '\n';
  }
  return out.str();
}

bool LoadAvoidClosuresFromSettings()
{
  bool avoid = kAvoidClosuresByDefault;
  settings::TryGet(std::string(kAvoidClosuresSetting), avoid);
  return avoid;
}

std::vector<ClosedSegment> LoadClosuresFile(int64_t nowS)
{
  if (!LoadAvoidClosuresFromSettings())
    return {};
  std::ifstream in(GetPlatform().WritablePathForFile(std::string(kClosuresFileName)));
  if (!in)
    return {};
  std::string const text((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
  auto file = ParseClosures(text);
  if (!file || nowS > file->m_validUntilS)
    return {};
  return std::move(file->m_segments);
}

size_t Closures::KeyHash::operator()(Key const & k) const
{
  return std::hash<uint64_t>()((static_cast<uint64_t>(k.m_mwmId) << 48) ^ (static_cast<uint64_t>(k.m_featureId) << 17) ^
                               (static_cast<uint64_t>(k.m_segmentIdx) << 1) ^ (k.m_forward ? 1 : 0));
}

Closures::Closures(std::vector<ClosedSegment> const & segments, NumMwmIds const & numMwmIds,
                   MwmVersionFn const & version)
{
  for (auto const & s : segments)
  {
    platform::CountryFile const country(s.m_mwmName);
    if (!numMwmIds.ContainsFile(country))
      continue;
    auto const mwmId = numMwmIds.GetId(country);
    auto const v = version(mwmId);
    if (!v || *v != s.m_mwmVersion)
      continue;
    m_segments.emplace(Key{mwmId, s.m_featureId, s.m_segmentIdx, s.m_forward}, s.m_eventId);
  }
}

bool Closures::IsClosed(Segment const & segment) const
{
  return m_segments.contains(
      Key{segment.GetMwmId(), segment.GetFeatureId(), segment.GetSegmentIdx(), segment.IsForward()});
}

std::set<std::string> Closures::ClosuresOn(std::vector<Segment> const & path) const
{
  std::set<std::string> ids;
  if (m_segments.empty())
    return ids;
  for (auto const & segment : path)
  {
    if (segment.GetMwmId() == kFakeNumMwmId)
      continue;
    auto const it =
        m_segments.find(Key{segment.GetMwmId(), segment.GetFeatureId(), segment.GetSegmentIdx(), segment.IsForward()});
    if (it != m_segments.end())
      ids.insert(it->second);
  }
  return ids;
}

void ForEachCarRoadLine(DataSource const & dataSource, m2::RectD const & rect,
                        std::function<void(std::string const &)> const & fn)
{
  auto const & car = CarModel::AllLimitsInstance();
  auto const & isLink = ftypes::IsLinkChecker::Instance();
  dataSource.ForEachInRect([&](FeatureType & ft)
  {
    feature::TypesHolder const types(ft);
    if (ft.GetGeomType() != feature::GeomType::Line || !car.IsRoad(types))
      return;
    ft.ParseGeometry(FeatureType::BEST_GEOMETRY);
    if (!rect.IsIntersect(ft.GetLimitRect(FeatureType::BEST_GEOMETRY)))
      return;
    auto const & id = ft.GetID();
    std::ostringstream line;
    line << std::setprecision(9) << Clean(id.GetMwmName()) << '\t' << id.GetMwmVersion() << '\t' << id.m_index << '\t'
         << Clean(std::string(ft.GetRef())) << '\t' << car.IsOneWay(types) << '\t' << isLink(types) << '\t';
    for (size_t i = 0; i < ft.GetPointsCount(); ++i)
    {
      auto const ll = mercator::ToLatLon(ft.GetPoint(i));
      line << (i ? ";" : "") << ll.m_lat << ',' << ll.m_lon;
    }
    fn(line.str());
  }, rect, scales::GetUpperScale());
}
}  // namespace routing::volt
