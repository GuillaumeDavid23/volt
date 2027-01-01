// Counts the cross-mwm enters, exits and stored leap weights of maps: volt_cross_count <map.mwm>...
// Organic Maps maps store leaps for about 5 % of the enter/exit pairs (tertiary or better roads and ferries);
// ours stored 58-69 % until the generator fix of 25/12/2026. DUMP=1 writes <map>.pairs (enter, exit, weight;
// transitions as osm id/segment/direction/road class), RES=<resources dir> for the classificator.
#include "routing/cross_mwm_connector_serialization.hpp"

#include "indexer/classificator.hpp"
#include "indexer/classificator_loader.hpp"
#include "indexer/feature.hpp"
#include "indexer/features_vector.hpp"

#include "platform/platform.hpp"

#include "coding/files_container.hpp"

#include "defines.hpp"

#include <algorithm>
#include <cstdio>
#include <cstdlib>
#include <string>
#include <vector>

using routing::Segment;

int main(int argc, char ** argv)
{
  if (std::getenv("RES"))
    GetPlatform().SetResourceDir(std::getenv("RES"));
  classificator::Load();
  for (int a = 1; a < argc; ++a)
  {
    FilesContainerR cont(argv[a]);
    auto reader = cont.GetReader(CROSS_MWM_FILE_TAG);
    routing::CrossMwmConnector<base::GeoObjectId> c;
    routing::CrossMwmConnectorBuilder<base::GeoObjectId> b(c);
    b.DeserializeTransitions(routing::VehicleType::Car, reader);
    b.DeserializeWeights(reader);
    size_t stored = 0;
    std::vector<uint32_t> ws;
    for (uint32_t i = 0; i < c.GetNumEnters(); ++i)
      for (uint32_t j = 0; j < c.GetNumExits(); ++j)
      {
        auto const w = c.GetWeight(i, j);
        if (w != routing::connector::kNoRouteStored)
        {
          ++stored;
          ws.push_back(w);
        }
      }
    if (std::getenv("DUMP"))
    {
      std::vector<std::pair<uint32_t, std::string>> en(c.GetNumEnters()), ex(c.GetNumExits());
      FeaturesVectorTest fv(cont);
      auto name = [&](Segment const & s)
      {
        auto ft = fv.GetVector().GetByIndex(s.GetFeatureId());
        std::string cls = classif().GetReadableObjectName(feature::TypesHolder(*ft).GetBestType());
        return std::to_string(c.GetCrossMwmId(s).GetEncodedId()) + "/" + std::to_string(s.GetSegmentIdx()) +
               (s.IsForward() ? "+" : "-") + "/" + cls;
      };
      c.ForEachEnter([&](uint32_t i, Segment const & s) { en[i] = {i, name(s)}; });
      c.ForEachExit([&](uint32_t i, Segment const & s) { ex[i] = {i, name(s)}; });
      FILE * f = std::fopen((std::string(argv[a]) + ".pairs").c_str(), "w");
      for (uint32_t i = 0; i < c.GetNumEnters(); ++i)
        for (uint32_t j = 0; j < c.GetNumExits(); ++j)
          if (auto const w = c.GetWeight(i, j); w != routing::connector::kNoRouteStored)
            std::fprintf(f, "%s %s %u\n", en[i].second.c_str(), ex[j].second.c_str(), w);
      std::fclose(f);
    }
    std::sort(ws.begin(), ws.end());
    auto q = [&](double p) { return ws.empty() ? 0u : ws[size_t(p * (ws.size() - 1))]; };
    std::printf("%s enters=%u exits=%u stored=%zu (%.1f%%) w p10=%u p50=%u p90=%u max=%u\n", argv[a], c.GetNumEnters(),
                c.GetNumExits(), stored, 100.0 * stored / (double(c.GetNumEnters()) * c.GetNumExits()), q(0.1), q(0.5),
                q(0.9), q(1.0));
  }
}
