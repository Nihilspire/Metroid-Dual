/* tests/crash/nativetest.c - native/crashlog.c on the PC (0.17). Each case runs in a child that really crashes; the
 * parent checks the report file and that the child still died of its signal (the handler hands the crash back). */
#define _GNU_SOURCE
#include "../../native/crashlog.h"
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/wait.h>
#include <unistd.h>

static int fails, checks;
static void check(int ok, const char *what) { checks++; if (!ok) { fails++; printf("FAIL %s\n", what); } else printf("ok   %s\n", what); }

__attribute__((noinline)) void deep3(volatile int *p) { *p = 1; }
__attribute__((noinline)) void deep2(volatile int *p) { deep3(p); __asm__ volatile(""); }
__attribute__((noinline)) void deep1(volatile int *p) { deep2(p); __asm__ volatile(""); }
__attribute__((noinline)) void do_abort(void) { abort(); }
__attribute__((noinline)) int do_div(volatile int z) { return 7 / z; }

static char *slurp(const char *path) {
  FILE *f = fopen(path, "rb"); if (!f) return NULL;
  static char buf[1 << 16]; size_t n = fread(buf, 1, sizeof buf - 1, f); fclose(f); buf[n] = 0; return buf;
}

static void run(const char *name, int expect_sig, void (*body)(void), const char *path) {
  unlink(path);
  pid_t p = fork();
  if (!p) {
    crashlog_install(path);
    crashlog_where("running the test case");
    crashlog_frames = 1234;
    body();
    _exit(0);
  }
  int st; waitpid(p, &st, 0);
  char what[128];
  snprintf(what, sizeof what, "%s: the child died of signal %d", name, expect_sig);
  check(WIFSIGNALED(st) && WTERMSIG(st) == expect_sig, what);
  char *r = slurp(path);
  snprintf(what, sizeof what, "%s: a report was written", name); check(r != NULL, what);
  if (!r) return;
  char want[64]; snprintf(want, sizeof want, "signal %d (", expect_sig);
  snprintf(what, sizeof what, "%s: names the signal", name); check(strstr(r, want) != NULL, what);
  snprintf(what, sizeof what, "%s: says what the app was doing", name); check(strstr(r, "doing running the test case") != NULL, what);
  snprintf(what, sizeof what, "%s: frames run", name); check(strstr(r, "frames run 1234") != NULL, what);
  snprintf(what, sizeof what, "%s: has a backtrace that ends", name); check(strstr(r, "backtrace:\n  #00 ") && strstr(r, "\nend\n"), what);
  snprintf(what, sizeof what, "%s: names this program in the frames", name); check(strstr(r, "nativetest+0x") != NULL, what);
  printf("----- %s -----\n%s", name, r);
}

static void segv(void) { deep1((volatile int *)16); }
static void abrt(void) { do_abort(); }
static void fpe(void) { do_div(0); }
static void badfp(void) {   /* a frame chain into nowhere must end the walk, not fault in the handler */
#if defined(__x86_64__)
  __asm__ volatile("mov $0x10000000, %%rbp\n movl $1, 0x10\n" ::: "rbp", "memory");
#endif
}

int main(int argc, char **argv) {
  const char *path = argc > 1 ? argv[1] : "/tmp/crashlog-test.txt";
  run("SIGSEGV in deep3", SIGSEGV, segv, path);
  char *r = slurp(path);
  /* the chain: deep3 <- deep2 <- deep1, by symbol through addr2line in run.sh; here at least 4 frames */
  int frames = 0; for (char *p = r; p && (p = strstr(p, "\n  #")); p++) frames++;
  check(frames >= 4, "SIGSEGV: at least 4 frames");
  check(r && strstr(r, "fault address 0x10") != NULL, "SIGSEGV: the fault address");
  run("abort()", SIGABRT, abrt, path);
  r = slurp(path);
  check(r && strstr(r, "(sent, not a fault)") != NULL, "abort: marked as sent");
  run("divide by zero", SIGFPE, fpe, path);
  run("bad frame pointer", SIGSEGV, badfp, path);
  r = slurp(path);
  check(r && (strstr(r, "unreadable address") || strstr(r, "\nend\n")), "bad frame pointer: the walk stops cleanly");
  printf("%d checks, %d failed\n", checks, fails);
  return fails != 0;
}
