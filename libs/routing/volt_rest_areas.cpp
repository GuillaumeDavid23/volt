#include "routing/volt_rest_areas.hpp"

#include "indexer/classificator.hpp"
#include "indexer/data_source.hpp"
#include "indexer/feature.hpp"
#include "indexer/feature_algo.hpp"
#include "indexer/feature_data.hpp"
#include "indexer/scales.hpp"

#include "geometry/mercator.hpp"

#include <iomanip>
#include <sstream>

namespace routing::volt
{
std::vector<RestArea> GetRestAreas(DataSource const & dataSource, m2::RectD const & rect)
{
  static uint32_t const restArea = classif().GetTypeByPath({"highway", "rest_area"});
  static uint32_t const services = classif().GetTypeByPath({"highway", "services"});

  std::vector<RestArea> areas;
  dataSource.ForEachInRect([&](FeatureType & ft)
  {
    feature::TypesHolder const types(ft);
    bool const isServices = types.Has(services);
    if (!isServices && !types.Has(restArea))
      return;
    auto const center = feature::GetCenter(ft);
    if (!rect.IsPointInside(center))
      return;
    areas.push_back(
        {mercator::ToLatLon(center), std::string(ft.GetName(StringUtf8Multilang::kDefaultCode)), isServices});
  }, rect, scales::GetUpperScale());
  return areas;
}

std::string ToLine(RestArea const & area)
{
  auto name = area.m_name;
  for (auto & c : name)
    if (c == '\t' || c == '\n' || c == '\r')
      c = ' ';
  std::ostringstream line;
  line << std::setprecision(9) << area.m_services << '\t' << area.m_center.m_lat << '\t' << area.m_center.m_lon << '\t'
       << name;
  return line.str();
}
}  // namespace routing::volt
