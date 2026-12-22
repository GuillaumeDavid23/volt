#pragma once

#include "coding/reader.hpp"

#include "map_style.hpp"

#include <atomic>
#include <string>

class StyleReader
{
public:
  StyleReader();

  void SetCurrentStyle(MapStyle mapStyle);
  MapStyle GetCurrentStyle() const;

  void SetCurrentTheme(MapTheme theme) { m_mapTheme = theme; }
  MapTheme GetCurrentTheme() const { return m_mapTheme; }

  // Reader for the bundled drawing-rules family file of mapStyle (drules_<family>.bin). Takes an
  // explicit style (not the current one) so a family can be loaded without flipping the global
  // current style, which background tile readers observe.
  ReaderPtr<Reader> GetDrawingRulesReader(MapStyle mapStyle) const;
  // Reads a WritableDir/styles/ override of that file into buffer if present (returns true).
  bool ReadDrawingRulesOverride(MapStyle mapStyle, std::string & buffer) const;
  // Index of mapStyle's variant inside its family file: light and dark of the first theme, then of the next ones.
  size_t GetDrawingRulesVariant(MapStyle mapStyle, MapTheme theme) const;

  ReaderPtr<Reader> GetResourceReader(std::string const & file, std::string_view density) const;
  ReaderPtr<Reader> GetDefaultResourceReader(std::string const & file) const;

private:
  std::atomic<MapStyle> m_mapStyle;
  std::atomic<MapTheme> m_mapTheme;
};

extern StyleReader & GetStyleReader();
