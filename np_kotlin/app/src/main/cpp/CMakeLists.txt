cmake_minimum_required(VERSION 3.22.1)
project(npreplica)

add_library(npreplica SHARED native_sha256.cpp)

find_library(log-lib log)
target_link_libraries(npreplica ${log-lib})
