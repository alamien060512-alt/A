#pragma once
#include <cstdio>
#include <cstdarg>
enum { ANDROID_LOG_DEBUG = 3, ANDROID_LOG_INFO = 4, ANDROID_LOG_WARN = 5, ANDROID_LOG_ERROR = 6 };
static inline int __android_log_print(int prio, const char *, const char * fmt, ...) {
    if (prio < ANDROID_LOG_WARN) return 0;
    va_list a; va_start(a, fmt); int n = vfprintf(stderr, fmt, a); va_end(a); return n;
}
