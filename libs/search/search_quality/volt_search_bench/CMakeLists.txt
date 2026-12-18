project(volt_search_bench)

set(SRC volt_search_bench.cpp)

omim_add_executable(${PROJECT_NAME} ${SRC})

target_link_libraries(${PROJECT_NAME}
  PRIVATE
    search_tests_support
    search_quality
    gflags::gflags
)
