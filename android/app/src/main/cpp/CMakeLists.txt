cmake_minimum_required(VERSION 3.22.1)
project(auralis_discord_bridge)

add_library(auralis_discord_bridge SHARED DiscordSocialBridge.cpp)

add_library(discord_partner_sdk SHARED IMPORTED)
set_target_properties(discord_partner_sdk PROPERTIES
    IMPORTED_LOCATION
    "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libdiscord_partner_sdk.so"
)

target_include_directories(auralis_discord_bridge PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/discord")

find_library(log-lib log)

target_link_libraries(
    auralis_discord_bridge
    PRIVATE
    discord_partner_sdk
    ${log-lib}
)

add_library(auralis_stage SHARED stage/splitter.cpp stage/hrtf.cpp stage/tail.cpp stage/engine.cpp stage/stage_jni.cpp)
add_library(auralis_mixer SHARED fx/engine.cpp fx/engine_build.cpp fx/model.cpp fx/fx_jni.cpp
    fx/plugins/builtin.cpp fx/reverb/progenitor.cpp)
target_include_directories(auralis_mixer PRIVATE fx)
foreach(target auralis_stage auralis_mixer)
    target_compile_features(${target} PRIVATE cxx_std_17)
    target_compile_options(${target} PRIVATE -O3 -ffp-contract=fast -Wall -fvisibility=hidden)
    target_link_options(${target} PRIVATE "-Wl,-z,max-page-size=16384")
endforeach()

# Direct USB Audio Class transport, adapted from ReChord.
set(libusb_SOURCE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/usb/libusb")
add_library(auralis_libusb STATIC
    ${libusb_SOURCE_DIR}/libusb/core.c
    ${libusb_SOURCE_DIR}/libusb/descriptor.c
    ${libusb_SOURCE_DIR}/libusb/hotplug.c
    ${libusb_SOURCE_DIR}/libusb/io.c
    ${libusb_SOURCE_DIR}/libusb/sync.c
    ${libusb_SOURCE_DIR}/libusb/strerror.c
    ${libusb_SOURCE_DIR}/libusb/os/linux_usbfs.c
    ${libusb_SOURCE_DIR}/libusb/os/events_posix.c
    ${libusb_SOURCE_DIR}/libusb/os/threads_posix.c
    ${libusb_SOURCE_DIR}/libusb/os/linux_netlink.c)
target_include_directories(auralis_libusb
    PRIVATE ${libusb_SOURCE_DIR}/android ${libusb_SOURCE_DIR}/libusb/os
    PUBLIC ${libusb_SOURCE_DIR}/libusb)
target_compile_options(auralis_libusb PRIVATE -O2 -fvisibility=hidden -pthread -w)
set_target_properties(auralis_libusb PROPERTIES POSITION_INDEPENDENT_CODE ON)

add_library(auralis_usb SHARED usb/usb_transport.cpp)
target_compile_options(auralis_usb PRIVATE -O2 -Wall -Wextra -fvisibility=hidden)
target_link_libraries(auralis_usb PRIVATE auralis_libusb ${log-lib})
target_compile_features(auralis_usb PRIVATE cxx_std_17)
target_link_options(auralis_usb PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--gc-sections")

# Pin the Oboe 1.11.0 source subset for offline Android builds.
set(OBOE_DISABLE_CONVERSION ON CACHE BOOL "" FORCE)
add_subdirectory(oboe)
add_library(auralis_exclusive SHARED bitperfect/exclusive_output.cpp)
target_link_libraries(auralis_exclusive PRIVATE oboe ${log-lib})
add_library(auralis_dsd SHARED dsd/dsd_decimator.cpp)
target_compile_options(auralis_dsd PRIVATE -fno-fast-math -ffp-contract=off)
add_library(auralis_dst SHARED dsd/dst/decoder.c dsd/dst/jni.cpp)
target_compile_options(auralis_dst PRIVATE -fno-strict-aliasing)
foreach(target auralis_exclusive auralis_dsd auralis_dst)
    target_compile_features(${target} PRIVATE cxx_std_17)
    target_compile_options(${target} PRIVATE -O2 -fvisibility=hidden)
    target_link_options(${target} PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--exclude-libs,ALL")
endforeach()
