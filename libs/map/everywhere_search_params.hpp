#pragma once

#include "search/result.hpp"

#include "geometry/point2d.hpp"

#include <chrono>
#include <functional>
#include <optional>
#include <string>

namespace search
{
struct EverywhereSearchParams
{
  using OnResults = std::function<void(Results results)>;

  std::string m_query;
  std::string m_inputLocale;
  std::optional<std::chrono::steady_clock::duration> m_timeout;
  bool m_isCategory = false;

  OnResults m_onResults;
  // VoltNav: the platform's last known position, used when the map has no position mark yet: otherwise the search
  // starts from wherever the map is.
  std::optional<m2::PointD> m_position;
};
}  // namespace search
