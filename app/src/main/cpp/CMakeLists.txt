cmake_minimum_required(VERSION 3.22.1)
project("protonunlock" LANGUAGES CXX)

add_library(proton_unlock SHARED native_patch.cpp)

target_compile_options(proton_unlock PRIVATE -Wall -Wextra -O2)
target_link_libraries(proton_unlock log)
