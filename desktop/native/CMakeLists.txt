# A DLL do GoatCore no Windows. Precisa do FFmpeg (ver ffmpeg-windows/) e dos cabeçalhos do JNI:
#   cmake -G Ninja -DFFMPEG=<pasta com bin, include e lib> -DJDK=<pasta do JDK> -S desktop/native -B desktop/build/native
cmake_minimum_required(VERSION 3.20)
project(goatplayer CXX)
set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
if(NOT CMAKE_BUILD_TYPE)
    set(CMAKE_BUILD_TYPE Release)
endif()

add_library(goatplayer SHARED chrome.cpp demux.cpp jni.cpp media.cpp player.cpp stage.cpp stretch.cpp)
set_target_properties(goatplayer PROPERTIES PREFIX "")
target_compile_definitions(goatplayer PRIVATE UNICODE _UNICODE _WIN32_WINNT=0x0A00 WINVER=0x0A00)
target_compile_options(goatplayer PRIVATE -O2 -Wall -Wextra -Wno-unused-parameter -Wno-missing-field-initializers -fvisibility=hidden)
target_include_directories(goatplayer PRIVATE ${FFMPEG}/include ${JDK}/include ${JDK}/include/win32)
# O FFmpeg são DLL à parte (pelo nome inteiro: com -static, o ligador só procurava bibliotecas estáticas).
foreach(lib avformat avcodec swscale swresample avutil)
    target_link_libraries(goatplayer PRIVATE ${FFMPEG}/lib/lib${lib}.dll.a)
endforeach()
target_link_libraries(goatplayer PRIVATE d3d11 dxgi d3dcompiler_47 dxguid uuid ole32 avrt user32 dwmapi crypt32 shell32 runtimeobject)
# Sem as DLL do compilador: só o que o Windows já traz.
target_link_options(goatplayer PRIVATE -static -static-libgcc -static-libstdc++ -s)
