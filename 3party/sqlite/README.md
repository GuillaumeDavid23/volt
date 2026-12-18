# SQLite 3.55.0 (amalgamation)

- Source: https://www.sqlite.org/2026/sqlite-amalgamation-3550000.zip, downloaded 16/12/2026.
- SHA3-256 of the zip (as published on sqlite.org/download.html): `d1ae05ff834bde94ce8d795034d3727ea12fae09711b96703539ba580b824214`; SHA-256: `c3408626159420e3096ff78825648787eb92e3e1250ecbae1ea096cfeb1fd782`.
- Files kept unmodified: `sqlite3.c`, `sqlite3.h`.
- License: public domain (https://www.sqlite.org/copyright.html). No attribution required.
- Used by VoltNav Places packs (`libs/search/volt/`), built with FTS5 (`CMakeLists.txt`). Threading mode 2 (multi-thread): one connection per thread, the Places engine guards each connection with a mutex.
- To update: replace both files, update this README, run `places_tests`.
