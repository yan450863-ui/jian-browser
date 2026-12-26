cmake_minimum_required(VERSION 3.5)
project(jianmp4 LANGUAGES C)

add_library(jianmp4 SHARED Module.c Remux.c)
target_compile_features(jianmp4 PRIVATE c_std_11)
# NAPI_MODULE_X includes __FILE__ in the installed library.
target_compile_options(jianmp4 PRIVATE "-ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=.")
target_link_libraries(jianmp4 PRIVATE libace_napi.z.so libnative_media_avsource.so
    libnative_media_avdemuxer.so libnative_media_avmuxer.so libnative_media_core.so libnative_media_codecbase.so)
