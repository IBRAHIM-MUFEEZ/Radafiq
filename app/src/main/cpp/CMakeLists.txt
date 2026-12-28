cmake_minimum_required(VERSION 3.22.1)
project(radafiq_pin LANGUAGES C)

find_package(boringssl REQUIRED CONFIG)
add_library(radafiq_pin SHARED offline_pin.c)
target_link_libraries(radafiq_pin PRIVATE boringssl::crypto_static)
set_target_properties(radafiq_pin PROPERTIES C_VISIBILITY_PRESET hidden)
target_link_options(radafiq_pin PRIVATE "-Wl,--exclude-libs,ALL")
