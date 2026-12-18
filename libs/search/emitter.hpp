#pragma once

#include "search/result.hpp"
#include "search/search_params.hpp"

#include "base/logging.hpp"
#include "base/timer.hpp"

#include <functional>
#include <string>
#include <vector>

namespace search
{
namespace bookmarks
{
struct Result;
}

class Emitter
{
public:
  // VoltNav: |merger| adds the Places pack results to a copy of the native results before each emit.
  using Merger = std::function<void(Results &)>;

  void Init(SearchParams::OnResults onResults, Merger merger = {})
  {
    m_onResults = std::move(onResults);
    m_merger = std::move(merger);
    m_results.Clear();
    m_prevEmitSize = 0;
    m_timer.Reset();
  }

  void SetMerger(Merger merger) { m_merger = std::move(merger); }

  bool AddResult(Result && res) { return m_results.AddResult(std::move(res)); }
  void AddResultNoChecks(Result && res) { m_results.AddResultNoChecks(std::move(res)); }
  void AddBookmarkResult(bookmarks::Result const & result) { m_results.AddBookmarkResult(result); }

  void Emit(bool force = false)
  {
    auto const newCount = m_results.GetCount();
    if (m_prevEmitSize == newCount && !force)
      return;

    LOG(LINFO, ("Emitting a new batch of results:", newCount - m_prevEmitSize, ",", m_timer.ElapsedMilliseconds(),
                "ms since the search has started."));
    m_prevEmitSize = m_results.GetCount();

    if (m_merger)
    {
      Results merged = m_results;
      m_merger(merged);
      m_onResults(merged);
      return;
    }
    m_onResults(m_results);
  }

  Results const & GetResults() const { return m_results; }

  void Finish(bool cancelled)
  {
    m_results.SetEndMarker(cancelled);
    Emit(true /* force */);
  }

private:
  SearchParams::OnResults m_onResults;
  Merger m_merger;
  Results m_results;
  size_t m_prevEmitSize = 0;
  base::Timer m_timer;
};
}  // namespace search
