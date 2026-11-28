cmake_minimum_required(VERSION 3.22.1)
project(allstarled C)
# Front LED of Concox/Inrico PoC radios (/dev/led_custom). 16 KB pages (Google Play, Android 15+).
add_library(ledcustom SHARED led_jni.c)
target_link_options(ledcustom PRIVATE "-Wl,-z,max-page-size=16384")
