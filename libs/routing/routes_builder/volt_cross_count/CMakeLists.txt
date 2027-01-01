project(volt_cross_count)
set(SRC volt_cross_count.cpp)
omim_add_executable(${PROJECT_NAME} ${SRC})
target_link_libraries(${PROJECT_NAME} PRIVATE routing indexer platform)
