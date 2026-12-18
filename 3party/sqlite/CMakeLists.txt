# SQLite amalgamation with FTS5, used by the VoltNav Places packs (libs/search/volt).
# Android's framework SQLite has no FTS5 and the NDK does not expose it, so the library is built from source.
project(sqlite3 C)

add_library(${PROJECT_NAME} STATIC sqlite3.c sqlite3.h)

target_include_directories(${PROJECT_NAME} SYSTEM PUBLIC .)

target_compile_definitions(${PROJECT_NAME}
  PRIVATE
    SQLITE_ENABLE_FTS5
    SQLITE_THREADSAFE=2
    SQLITE_DQS=0
    SQLITE_DEFAULT_MEMSTATUS=0
    SQLITE_OMIT_LOAD_EXTENSION
    SQLITE_OMIT_DEPRECATED
    SQLITE_OMIT_SHARED_CACHE
    SQLITE_OMIT_PROGRESS_CALLBACK
    SQLITE_LIKE_DOESNT_MATCH_BLOBS
    SQLITE_MAX_EXPR_DEPTH=0
    SQLITE_USE_ALLOCA
)

# The amalgamation is a single 9 MB translation unit: never merge it into a unity build, and keep its own warnings quiet.
set_target_properties(${PROJECT_NAME} PROPERTIES UNITY_BUILD OFF)
target_compile_options(${PROJECT_NAME} PRIVATE $<$<C_COMPILER_ID:GNU,Clang,AppleClang>:-w>)

if (NOT WIN32)
  target_link_libraries(${PROJECT_NAME} PRIVATE ${CMAKE_DL_LIBS})
  find_package(Threads REQUIRED)
  target_link_libraries(${PROJECT_NAME} PRIVATE Threads::Threads)
endif()
