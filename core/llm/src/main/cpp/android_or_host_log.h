#pragma once
// Logging that works on Android (logcat) and on a desktop host (stderr, for local tests).
// Model text and prompts are never logged; only llama.cpp warnings and errors.
#if defined(__ANDROID__)
#include <android/log.h>
#define AGENT_LOG_WARN(...) __android_log_print(ANDROID_LOG_WARN, "agent-llm", __VA_ARGS__)
#else
#include <cstdio>
#define AGENT_LOG_WARN(...) std::fprintf(stderr, __VA_ARGS__)
#endif
