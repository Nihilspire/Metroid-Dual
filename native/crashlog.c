/* crashlog.c - see crashlog.h. Metroid Dual 0.56, from Wario Land 2 Dual 0.17 (Dual Playbook 15).
 *
 * The handler writes, then puts back the handler that was there before (Android's crash_dump, which writes its tombstone and
 * tells the system) and lets the crash happen again: a fault re-runs its instruction, a signal sent by abort() or kill is
 * sent again. Nothing in it allocates or takes a lock: plain syscalls into static buffers. Memory along the frame chain
 * is read with process_vm_readv, which fails instead of faulting on a bad address.
 *
 * The call chain follows frame pointers (x29 on arm64, rbp on the PC; the library builds with -fno-omit-frame-pointer).
 * Each address is named from /proc/self/maps, read in the handler: "libmetroiddual.so+0x1234" for this library (relative to
 * its load address, so llvm-symbolizer and the unstripped out/android/libmetroiddual.so name the function), else the mapped
 * file and the offset in it. */
#define _GNU_SOURCE
#include "crashlog.h"
#include <dlfcn.h>
#include <fcntl.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/syscall.h>
#include <sys/uio.h>
#include <ucontext.h>
#include <unistd.h>

volatile unsigned long crashlog_frames;
static const char *volatile where_now = "starting";
static char out_path[512];
static uintptr_t lib_lo, lib_hi;          /* this library's mapping: base .. end */
static char lib_name[128] = "libmetroiddual.so";   /* its file name (dladdr: "/data/app/.../base.apk!/lib/arm64-v8a/libmetroiddual.so") */
static struct sigaction old_act[65];
static volatile int installed, in_handler;
static char maps[1024 * 1024];            /* an app's maps run to a few hundred KB */

static const int sigs[] = { SIGSEGV, SIGBUS, SIGFPE, SIGILL, SIGABRT, SIGTRAP, SIGSYS };

void crashlog_where(const char *what) { where_now = what; }

/* ---- writing without stdio ---- */
static void put(int fd, const char *s) { size_t n = strlen(s); while (n) { ssize_t w = write(fd, s, n); if (w <= 0) return; s += w; n -= (size_t)w; } }
static void puthex(int fd, uintptr_t v) {
  char b[19]; int i = 18; b[i] = 0;
  do { b[--i] = "0123456789abcdef"[v & 15]; v >>= 4; } while (v && i > 2);
  b[--i] = 'x'; b[--i] = '0'; put(fd, b + i);
}
static void putdec(int fd, long v) {
  char b[24]; int i = 23; b[i] = 0; int neg = v < 0; unsigned long u = neg ? -(unsigned long)v : (unsigned long)v;
  do { b[--i] = (char)('0' + u % 10); u /= 10; } while (u && i > 1);
  if (neg) b[--i] = '-';
  put(fd, b + i);
}

static int safe_read(uintptr_t addr, void *dst, size_t n) {
  struct iovec l = { dst, n }, r = { (void *)addr, n };
  return syscall(SYS_process_vm_readv, (long)getpid(), &l, 1UL, &r, 1UL, 0UL) == (long)n;
}

static const char *signame(int s) {
  switch (s) {
    case SIGSEGV: return "SIGSEGV, a bad memory access";
    case SIGBUS: return "SIGBUS, a bad memory access";
    case SIGFPE: return "SIGFPE, an arithmetic error";
    case SIGILL: return "SIGILL, an illegal instruction";
    case SIGABRT: return "SIGABRT, the program stopped itself (abort)";
    case SIGTRAP: return "SIGTRAP";
    case SIGSYS: return "SIGSYS, a blocked system call";
  }
  return "?";
}

/* ---- /proc/self/maps, read in the handler ---- */
static size_t maps_n;
static void maps_read(void) {
  maps_n = 0;
  int fd = open("/proc/self/maps", O_RDONLY | O_CLOEXEC);
  if (fd < 0) return;
  for (;;) { ssize_t r = read(fd, maps + maps_n, sizeof maps - 1 - maps_n); if (r <= 0) break; maps_n += (size_t)r; if (maps_n >= sizeof maps - 1) break; }
  close(fd);
  maps[maps_n] = 0;
}
static uintptr_t hexat(const char **p) {
  uintptr_t v = 0;
  for (;; (*p)++) {
    char c = **p; int d = c >= '0' && c <= '9' ? c - '0' : c >= 'a' && c <= 'f' ? c - 'a' + 10 : -1;
    if (d < 0) return v;
    v = v << 4 | (uintptr_t)d;
  }
}
/* Writes where pc is: "libmetroiddual.so+0x.." or "<file>+0x<offset in it>" or "?". */
static void name_pc(int fd, uintptr_t pc) {
  if (lib_lo && pc >= lib_lo && pc < lib_hi) { put(fd, lib_name); put(fd, "+"); puthex(fd, pc - lib_lo); return; }
  const char *p = maps, *end = maps + maps_n;
  while (p < end) {
    const char *line = p, *nl = memchr(p, '\n', (size_t)(end - p)); if (!nl) nl = end;
    uintptr_t lo = hexat(&p); if (*p == '-') p++;
    uintptr_t hi = hexat(&p);
    if (pc >= lo && pc < hi) {
      while (p < nl && *p == ' ') p++;
      p += 5;                                           /* "r-xp " */
      uintptr_t off = hexat(&p);
      const char *path = p;                             /* dev, inode, then the path after spaces */
      for (int f = 0; f < 2 && path < nl; f++) { while (path < nl && *path == ' ') path++; while (path < nl && *path != ' ') path++; }
      while (path < nl && *path == ' ') path++;
      if (path < nl) { if (write(fd, path, (size_t)(nl - path)) < 0) return; } else put(fd, "(anonymous)");
      put(fd, "+"); puthex(fd, pc - lo + off);
      (void)line;
      return;
    }
    p = nl + 1;
  }
  put(fd, "?");
}

static uintptr_t strip(uintptr_t a) {
#if defined(__aarch64__)
  return a & 0x0000FFFFFFFFFFFFull;   /* tag or pointer-authentication bits */
#else
  return a;
#endif
}

static void frame_line(int fd, int i, uintptr_t pc) {
  put(fd, "  #"); if (i < 10) put(fd, "0"); putdec(fd, i); put(fd, " "); puthex(fd, pc); put(fd, "  "); name_pc(fd, pc); put(fd, "\n");
}

static void handler(int sig, siginfo_t *si, void *ucv) {
  if (!in_handler) {
    in_handler = 1;
    int fd = open(out_path, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
    if (fd >= 0) {
      maps_read();
      put(fd, "signal "); putdec(fd, sig); put(fd, " ("); put(fd, signame(sig)); put(fd, ")\ncode "); putdec(fd, si->si_code);
      put(fd, si->si_code <= 0 ? " (sent, not a fault)" : ""); put(fd, "\nfault address "); puthex(fd, (uintptr_t)si->si_addr);
      char tn[17] = {0}; prctl(PR_GET_NAME, tn, 0, 0, 0);
      put(fd, "\nthread "); put(fd, tn); put(fd, " (tid "); putdec(fd, (long)syscall(SYS_gettid)); put(fd, ")\n");
      put(fd, "doing "); put(fd, where_now); put(fd, "\nframes run "); putdec(fd, (long)crashlog_frames); put(fd, "\n");
      uintptr_t pc = 0, lr = 0, fp = 0, sp = 0;
      ucontext_t *uc = (ucontext_t *)ucv;
#if defined(__aarch64__)
      pc = uc->uc_mcontext.pc; lr = uc->uc_mcontext.regs[30]; fp = uc->uc_mcontext.regs[29]; sp = uc->uc_mcontext.sp;
#elif defined(__x86_64__)
      pc = (uintptr_t)uc->uc_mcontext.gregs[REG_RIP]; fp = (uintptr_t)uc->uc_mcontext.gregs[REG_RBP]; sp = (uintptr_t)uc->uc_mcontext.gregs[REG_RSP];
      safe_read(sp, &lr, sizeof lr);   /* a leaf without a frame: its return address is on top of the stack */
#endif
      put(fd, "pc "); puthex(fd, pc); put(fd, "  lr "); puthex(fd, lr); put(fd, "  sp "); puthex(fd, sp); put(fd, "  fp "); puthex(fd, fp); put(fd, "\n");
      put(fd, "backtrace:\n");
      int i = 0;
      frame_line(fd, i++, pc);
#if defined(__aarch64__)
      put(fd, "  (lr) "); puthex(fd, strip(lr)); put(fd, "  "); name_pc(fd, strip(lr)); put(fd, "\n");
#endif
      uintptr_t prev = 0;
      while (i < 48 && fp && !(fp & 7) && fp > prev) {
        uintptr_t rec[2];
        if (!safe_read(fp, rec, sizeof rec)) { put(fd, "  (the frame chain ends at an unreadable address)\n"); break; }
        uintptr_t ret = strip(rec[1]);
        if (!ret) break;
        frame_line(fd, i++, ret);
        prev = fp; fp = rec[0];
      }
      put(fd, "end\n");
      close(fd);
    }
  }
  /* Android's own handler back, then the same crash again for it */
  sigaction(sig, &old_act[sig], NULL);
  if (si->si_code <= 0) syscall(SYS_tgkill, (long)getpid(), (long)syscall(SYS_gettid), (long)sig);
}

void crashlog_install(const char *path) {
  snprintf(out_path, sizeof out_path, "%s", path);
  if (installed) return;
  Dl_info di;
  if (dladdr((void *)&crashlog_install, &di) && di.dli_fbase) {
    lib_lo = (uintptr_t)di.dli_fbase;
    if (di.dli_fname) { const char *b = strrchr(di.dli_fname, '/'); snprintf(lib_name, sizeof lib_name, "%s", b ? b + 1 : di.dli_fname); }
    /* the library's extent: the mappings from its base on with the same file (or the APK it's stored in) */
    FILE *m = fopen("/proc/self/maps", "r");
    char line[1024], file[512] = "";
    if (m) {
      while (fgets(line, sizeof line, m)) {
        const char *p = line; uintptr_t lo = hexat(&p); if (*p == '-') p++; uintptr_t hi = hexat(&p);
        const char *path_ = strchr(line, '/'); char f[512] = "";
        if (path_) { snprintf(f, sizeof f, "%s", path_); f[strcspn(f, "\n")] = 0; }
        if (lo == lib_lo) { snprintf(file, sizeof file, "%s", f); lib_hi = hi; }
        else if (lib_hi && lo >= lib_hi && lo - lib_hi < 0x100000 && (!f[0] || !strcmp(f, file))) lib_hi = hi;
        else if (lib_hi && lo > lib_hi) break;
      }
      fclose(m);
    }
    if (!lib_hi) lib_lo = 0;
  }
  struct sigaction sa;
  memset(&sa, 0, sizeof sa);
  sa.sa_sigaction = handler;
  sa.sa_flags = SA_SIGINFO | SA_ONSTACK;
  sigemptyset(&sa.sa_mask);
  for (size_t k = 0; k < sizeof sigs / sizeof *sigs; k++) sigaction(sigs[k], &sa, &old_act[sigs[k]]);
  installed = 1;
}
