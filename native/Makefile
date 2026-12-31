# Builds libretro-fceumm (static) + glue for a target.
#   make TARGET=android   -> out/android/libmetroiddual.so
#   make TARGET=host      -> out/host/drive (desktop test driver)
CORE_DIR := $(FCEUMM)/src
include $(FCEUMM)/Makefile.common
TARGET ?= android
ROOT := $(abspath ..)
OBJDIR := $(ROOT)/out/$(TARGET)/obj
ifeq ($(TARGET),android)
CC := clang --target=aarch64-linux-android23 --sysroot=$(ROOT)/out/sysroot
# -fno-omit-frame-pointer (0.56): crashlog.c follows frame pointers for a crash report's call chain. CFLAGS aren't a make
# dependency: delete out/android/obj when they change, so every object is built again.
CFLAGS := -O2 -fPIC -ffunction-sections -fdata-sections -fvisibility=hidden -fno-omit-frame-pointer -DANDROID
else
CC := clang
CFLAGS := -O1 -g -fPIC
endif
CFLAGS += $(INCFLAGS) $(COREDEFINES) -DHAVE_STDINT_H -DRIGHTSHIFT_IS_SAR -DLSB_FIRST -Wno-everything -std=gnu99
OBJS := $(patsubst $(FCEUMM)/%.c,$(OBJDIR)/%.o,$(SOURCES_C))
$(OBJDIR)/%.o: $(FCEUMM)/%.c
	@mkdir -p $(dir $@)
	@$(CC) $(CFLAGS) -c $< -o $@
$(ROOT)/out/$(TARGET)/libfceumm.a: $(OBJS)
	@llvm-ar rcs $@ $^
# RetroAchievements, softcore (0.50, Dual Playbook 13): rcheevos 12.3.0 (native/rcheevos, MIT; Wario Land 2 Dual's
# copy), the parts rc_client needs. Hashing only for cartridges (ra.c hashes the ROM file): no disc, zip or encrypted
# formats. A release build of it (-DNDEBUG: no assert() strings). Its sources are named relative (make runs in native/),
# so no build path reaches the library's strings.
RC := rcheevos
RC_SRCS := $(shell cd $(RC)/src && find . -name '*.c' | sed 's|^\./||' | sort)
# FCEUmm has an md5.c of its own with an md5_finish: rcheevos' MD5 gets other names (only its own files use them).
RC_DEFS := -DRC_DISABLE_LUA=1 -DRC_HASH_NO_DISC -DRC_HASH_NO_ENCRYPTED -DRC_HASH_NO_ZIP -DNDEBUG \
  -Dmd5_init=rc_md5_init -Dmd5_append=rc_md5_append -Dmd5_finish=rc_md5_finish
RC_OBJS := $(addprefix $(OBJDIR)/rc/,$(subst /,_,$(RC_SRCS:.c=.o)))
define rc_rule
$(OBJDIR)/rc/$(subst /,_,$(1:.c=.o)): $(RC)/src/$(1)
	@mkdir -p $$(dir $$@)
	@$$(CC) $$(CFLAGS) $$(RC_DEFS) -I$$(RC)/include -I$$(RC)/src -c -o $$@ $$<
endef
$(foreach s,$(RC_SRCS),$(eval $(call rc_rule,$(s))))
RA_OBJS := $(OBJDIR)/ra.o $(OBJDIR)/rajni.o
$(OBJDIR)/ra.o: ra.c ra.h nescore.h
	@mkdir -p $(OBJDIR)
	$(CC) $(CFLAGS) $(RC_DEFS) -I$(RC)/include -c ra.c -o $@
$(OBJDIR)/rajni.o: rajni.c ra.h
	@mkdir -p $(OBJDIR)
	$(CC) $(CFLAGS) -c rajni.c -o $@
android: $(ROOT)/out/android/libfceumm.a $(RA_OBJS) $(RC_OBJS) nesjni.c nescore.c nescore.h rewind.c crashlog.c crashlog.h ra.h jni.map
	$(CC) $(CFLAGS) -shared -nostdlib -fuse-ld=lld -Wl,--gc-sections -Wl,-soname,libmetroiddual.so \
	  -Wl,--version-script=jni.map -Wl,-z,max-page-size=16384 \
	  nesjni.c nescore.c rewind.c crashlog.c $(RA_OBJS) $(RC_OBJS) $(ROOT)/out/android/libfceumm.a -L$(ROOT)/out/sysroot/usr/lib -lbuiltins -lm -llog -ldl -lc \
	  -o $(ROOT)/out/android/libmetroiddual.so
host: $(ROOT)/out/host/libfceumm.a drive.c nescore.c nescore.h rewind.c
	$(CC) $(CFLAGS) drive.c nescore.c rewind.c $(ROOT)/out/host/libfceumm.a -lm -o $(ROOT)/out/host/drive
