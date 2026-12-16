project(volt_routing_bench)

set(SRC volt_routing_bench.cpp)

omim_add_executable(${PROJECT_NAME} ${SRC})

target_link_libraries(${PROJECT_NAME}
  PRIVATE
    routing
    storage
    indexer
    platform
    gflags::gflags
)
