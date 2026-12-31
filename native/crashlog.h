/* crashlog.h - what went wrong last run (0.56, Wario Land 2 Dual 0.17's). A crash in native code (a bad read, an abort) writes a short text file
 * before Android ends the app: the signal, the thread, what the app was doing (crashlog_where) and the call chain as
 * library + offset (libmetroiddual.so's offsets resolve against out/android/libmetroiddual.so, which keeps its symbols).
 * The app reads it at its next start (CrashReport.java). Async-signal-safe: no malloc, no stdio, no dladdr. */
#ifndef CRASHLOG_H
#define CRASHLOG_H
void crashlog_install(const char *path);
/* A string literal: what the app is doing now ("loading the ROM", "running a frame"). Any thread. */
void crashlog_where(const char *what);
extern volatile unsigned long crashlog_frames;
#endif
