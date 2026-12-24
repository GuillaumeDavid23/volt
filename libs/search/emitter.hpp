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
    m_quiet = false;
    m_timer.Reset();
  }

  void SetMerger(Merger merger) { m_merger = std::move(merger); }

  bool AddResult(Result && res) { return m_results.AddResult(std::move(res)); }
  void AddResultNoChecks(Result && res) { m_results.AddResultNoChecks(std::move(res)); }
  void AddBookmarkResult(bookmarks::Result const & result) { m_results.AddBookmarkResult(result); }

  void Emit(bool force = false)
  {
    auto const newCount = m_results.GetCount();
    if ((m_prevEmitSize == newCount || m_quiet) && !force)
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

  // VoltNav: the merged results before the engine has any (packs, communes of the national index), so the list fills
  // in the first milliseconds instead of after the maps are read. Nothing is sent when the merge is empty.
  void EmitMergedOnly()
  {
    if (!m_merger || m_results.GetCount() != 0)
      return;
    Results merged;
    m_merger(merged);
    if (merged.GetCount() == 0)
      return;
    LOG(LINFO, ("Emitting the offline packs first:", merged.GetCount(), ",", m_timer.ElapsedMilliseconds(), "ms"));
    m_onResults(merged);
  }

  Results const & GetResults() const { return m_results; }

  // VoltNav: the results as sent, merged with the offline packs.
  Results Merged() const
  {
    Results merged = m_results;
    if (m_merger)
      m_merger(merged);
    return merged;
  }

  // VoltNav: a second pass of the same search replaces the results of the first one (Processor::Search).
  // Its partial batches are not sent: the list keeps the first pass until the second one ends.
  void ClearResults()
  {
    m_results.Clear();
    m_prevEmitSize = 0;
    m_quiet = true;
  }

  void Finish(bool cancelled)
  {
    m_results.SetEndMarker(cancelled);
    // VoltNav: a cancelled search is not merged: its results are dropped, and the pack searches the merge may still
    // run would delay the next search on the engine's single thread (a keystroke cancels the previous one).
    if (cancelled)
    {
      m_onResults(m_results);
      return;
    }
    Emit(true /* force */);
  }

private:
  SearchParams::OnResults m_onResults;
  Merger m_merger;
  Results m_results;
  size_t m_prevEmitSize = 0;
  bool m_quiet = false;
  base::Timer m_timer;
};
}  // namespace search
