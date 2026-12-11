cmake_minimum_required(VERSION 3.22.1)
project(anchorC C)

set(ESPEAK_DIR ${CMAKE_CURRENT_SOURCE_DIR}/espeak)

# —— espeak-ng 内核：离线语音合成，纯 C，随包带走 ——
add_library(espeakng STATIC
        ${ESPEAK_DIR}/lib/common.c
        ${ESPEAK_DIR}/lib/mnemonics.c
        ${ESPEAK_DIR}/lib/error.c
        ${ESPEAK_DIR}/lib/ieee80.c
        ${ESPEAK_DIR}/lib/compiledata.c
        ${ESPEAK_DIR}/lib/compiledict.c
        ${ESPEAK_DIR}/lib/dictionary.c
        ${ESPEAK_DIR}/lib/encoding.c
        ${ESPEAK_DIR}/lib/intonation.c
        ${ESPEAK_DIR}/lib/langopts.c
        ${ESPEAK_DIR}/lib/numbers.c
        ${ESPEAK_DIR}/lib/phoneme.c
        ${ESPEAK_DIR}/lib/phonemelist.c
        ${ESPEAK_DIR}/lib/readclause.c
        ${ESPEAK_DIR}/lib/setlengths.c
        ${ESPEAK_DIR}/lib/soundicon.c
        ${ESPEAK_DIR}/lib/spect.c
        ${ESPEAK_DIR}/lib/ssml.c
        ${ESPEAK_DIR}/lib/synthdata.c
        ${ESPEAK_DIR}/lib/synthesize.c
        ${ESPEAK_DIR}/lib/tr_languages.c
        ${ESPEAK_DIR}/lib/translate.c
        ${ESPEAK_DIR}/lib/translateword.c
        ${ESPEAK_DIR}/lib/voices.c
        ${ESPEAK_DIR}/lib/wavegen.c
        ${ESPEAK_DIR}/lib/speech.c
        ${ESPEAK_DIR}/lib/espeak_api.c
        ${ESPEAK_DIR}/lib/klatt.c
        ${ESPEAK_DIR}/ucd/case.c
        ${ESPEAK_DIR}/ucd/categories.c
        ${ESPEAK_DIR}/ucd/ctype.c
        ${ESPEAK_DIR}/ucd/proplist.c
        ${ESPEAK_DIR}/ucd/scripts.c
        ${ESPEAK_DIR}/ucd/tostring.c
        )
target_include_directories(espeakng PUBLIC
        ${ESPEAK_DIR}
        ${ESPEAK_DIR}/include
        ${ESPEAK_DIR}/include/espeak-ng
        ${ESPEAK_DIR}/include/espeak
        ${ESPEAK_DIR}/ucd
        )
target_compile_definitions(espeakng PRIVATE LIBESPEAK_NG_EXPORT=1)
set_target_properties(espeakng PROPERTIES POSITION_INDEPENDENT_CODE ON)
# 合成器里有平台差异的写法，关警告；-fwrapv 保住整数回绕
target_compile_options(espeakng PRIVATE -w -fwrapv -fvisibility=hidden -O3)

add_library(anchor SHARED anchor.c tts.c master.c)
find_library(log-lib log)
target_link_libraries(anchor espeakng ${log-lib} m)

# 解密是纯计算，交给编译器放开优化
set(CMAKE_C_FLAGS_RELEASE "${CMAKE_C_FLAGS_RELEASE} -O3 -funroll-loops")