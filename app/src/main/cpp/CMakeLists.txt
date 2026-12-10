cmake_minimum_required(VERSION 3.22.1)
project(anchorC C)
add_library(anchor SHARED anchor.c)
find_library(log-lib log)
target_link_libraries(anchor ${log-lib})

# 解密是纯计算，交给编译器放开优化
set(CMAKE_C_FLAGS_RELEASE "${CMAKE_C_FLAGS_RELEASE} -O3 -funroll-loops")
