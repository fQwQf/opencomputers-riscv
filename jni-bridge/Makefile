# Mod-owned JNI bridge for AeroVM (opencomputers-riscv).
#
# AeroVM (../native) is an independent pure-C11 project and is never modified:
# its core objects are built out-of-tree under build/<arch>/ and the mod-side
# bridge translation unit links against them to export the legacy com.ocriscv.*
# JNI ABI (275 methods).

AEROVM_DIR   ?= ../native
BUILD_DIR    ?= build
HOST_ARCH    := $(shell uname -m)
HOST_ARCH_N  := $(if $(filter aarch64 arm64,$(HOST_ARCH)),aarch64,x86_64)

WIN_GCC      ?= x86_64-w64-mingw32-gcc
WIN_AR       ?= x86_64-w64-mingw32-ar

JDK_ROOT     ?= $(if $(JAVA_HOME_LINUX),$(JAVA_HOME_LINUX),$(if $(JAVA_HOME),$(JAVA_HOME),$(patsubst %/include/jni.h,%,$(firstword $(wildcard /usr/lib/jvm/*/include/jni.h) $(wildcard /usr/lib/jvm/*/*/include/jni.h)))))
JDK_INCLUDE  ?= $(JDK_ROOT)/include

NATIVE_X86   := ../src/main/resources/assets/ocriscv/natives/linux-x86_64/libocriscv_native.so
NATIVE_ARM   := ../src/main/resources/assets/ocriscv/natives/linux-aarch64/libocriscv_native.so
NATIVE_WIN   := ../src/main/resources/assets/ocriscv/natives/windows-x86_64/ocriscv_native.dll

AEROVM_INC   := -I$(AEROVM_DIR)/include -I$(AEROVM_DIR)/src -I$(AEROVM_DIR)/src/host \
                -I$(AEROVM_DIR)/src/vm -I$(AEROVM_DIR)/src/guest/riscv64 \
                -I$(AEROVM_DIR)/src/guest/loongarch64 -I$(AEROVM_DIR)/src/sbi \
                -I$(AEROVM_DIR)/src/bus -I$(AEROVM_DIR)/src/boards \
                -I$(AEROVM_DIR)/src/devices/virtio -I$(AEROVM_DIR)/src/devices/pci \
                -I$(AEROVM_DIR)/src/devices/soc -I$(AEROVM_DIR)/src/devices/ipc \
                -I$(AEROVM_DIR)/src/backends

COMMON_CFLAGS := -O3 -fomit-frame-pointer -fno-math-errno -std=c11 -Wall -Wextra -fPIC
BRIDGE_SRC    := src/ocriscv_jni_bridge.c
BRIDGE_HDRS   := src/ocriscv_jni_cpu.h src/ocriscv_jni_platform.h src/ocriscv_jni_media.h src/ocriscv_slice_compat.h
FDT_SRC       := src/ocriscv_fdt_compat.c
FDT_HDRS      := src/ocriscv_fdt_compat.h

.PHONY: all linux linux-x86_64 linux-aarch64 windows verify clean arch-build FORCE
all: linux

linux:
	$(MAKE) arch-build ARCH=$(HOST_ARCH_N)

linux-x86_64:
	$(MAKE) arch-build ARCH=x86_64 X86_64_CC="$(X86_64_CC)" X86_64_AR="$(X86_64_AR)"

linux-aarch64:
	$(MAKE) arch-build ARCH=aarch64 AARCH64_CC="$(AARCH64_CC)" AARCH64_AR="$(AARCH64_AR)"

windows:
	$(MAKE) arch-build ARCH=windows WIN_GCC="$(WIN_GCC)" WIN_AR="$(WIN_AR)"

# Per-architecture target configuration (selected by recursive make).
ifeq ($(ARCH),x86_64)
CC_T           := $(if $(X86_64_CC),$(X86_64_CC),gcc)
AR_T           := $(if $(X86_64_AR),$(X86_64_AR),ar)
AEROVM_CC      := $(CC_T)
AEROVM_AR      := $(AR_T)
AEROVM_HARCH   := x86_64
OUT_LIB        := $(NATIVE_X86)
JNI_INC        := -I"$(JDK_INCLUDE)" -I"$(JDK_INCLUDE)/linux"
BRIDGE_LDFLAGS := -shared -pthread -lm -ldl
endif

ifeq ($(ARCH),aarch64)
CC_T           := $(if $(AARCH64_CC),$(AARCH64_CC),$(if $(filter aarch64 arm64,$(HOST_ARCH)),gcc,aarch64-linux-gnu-gcc))
AR_T           := $(if $(AARCH64_AR),$(AARCH64_AR),$(if $(filter aarch64 arm64,$(HOST_ARCH)),ar,aarch64-linux-gnu-ar))
AEROVM_CC      := $(CC_T)
AEROVM_AR      := $(AR_T)
AEROVM_HARCH   := aarch64
OUT_LIB        := $(NATIVE_ARM)
JNI_INC        := -I"$(JDK_INCLUDE)" -I"$(JDK_INCLUDE)/linux"
BRIDGE_LDFLAGS := -shared -pthread -lm -ldl
endif

ifeq ($(ARCH),windows)
CC_T           := $(WIN_GCC)
AR_T           := $(WIN_AR)
AEROVM_CC      := $(WIN_GCC)
AEROVM_AR      := $(WIN_AR)
AEROVM_HARCH   := x86_64
OUT_LIB        := $(NATIVE_WIN)
JNI_INC        := -I"$(JDK_INCLUDE)" -I"$(JDK_INCLUDE)/win32"
BRIDGE_LDFLAGS := -shared -static -static-libgcc -Wl,--kill-at -lws2_32 -lm
endif

BUILD_DIR_T  := $(BUILD_DIR)/$(ARCH)
AEROVM_LIB   := $(BUILD_DIR_T)/aerovm/libaerovm.a
NOCORE_LIB   := $(BUILD_DIR_T)/libaerovm_nocore.a
BRIDGE_OBJ   := $(BUILD_DIR_T)/ocriscv_jni_bridge.o
FDT_OBJ      := $(BUILD_DIR_T)/ocriscv_fdt_compat.o
# Relative path as seen from inside $(AEROVM_DIR) (avoids spaces in the checkout path).
NATIVE_CORE  := ../jni-bridge/$(BUILD_DIR_T)/aerovm

arch-build: $(OUT_LIB)

# Build AeroVM objects out of tree (never writes into ../native).
$(AEROVM_LIB): FORCE
	@mkdir -p "$(dir $@)"
	$(MAKE) -C "$(AEROVM_DIR)" CORE_DIR="$(NATIVE_CORE)" \
		CC_LINUX="$(AEROVM_CC)" AR="$(AEROVM_AR)" HOST_ARCH="$(AEROVM_HARCH)" "$(NATIVE_CORE)/libaerovm.a"

$(NOCORE_LIB): $(AEROVM_LIB)
	@mkdir -p "$(dir $@)"
	cp "$<" "$@.tmp"
	"$(AR_T)" d "$@.tmp" aerovm_core.o >/dev/null
	mv "$@.tmp" "$@"

$(BRIDGE_OBJ): $(BRIDGE_SRC) $(BRIDGE_HDRS)
	@mkdir -p "$(dir $@)"
	@test -n "$(JDK_ROOT)" -a -f "$(JDK_INCLUDE)/jni.h" || \
		{ echo "ERROR: jni.h not found; pass JAVA_HOME_LINUX=/path/to/jdk" >&2; exit 1; }
	"$(CC_T)" $(COMMON_CFLAGS) $(AEROVM_INC) $(JNI_INC) -c "$(BRIDGE_SRC)" -o "$@"

$(FDT_OBJ): $(FDT_SRC) $(FDT_HDRS)
	@mkdir -p "$(dir $@)"
	"$(CC_T)" $(COMMON_CFLAGS) $(AEROVM_INC) -c "$(FDT_SRC)" -o "$@"

$(OUT_LIB): $(BRIDGE_OBJ) $(FDT_OBJ) $(NOCORE_LIB)
	@mkdir -p "$(dir $@)"
	"$(CC_T)" -o "$@" "$(BRIDGE_OBJ)" "$(FDT_OBJ)" "$(NOCORE_LIB)" $(BRIDGE_LDFLAGS)
	@echo "Built $@"

verify: linux
	@set -e; \
	so="$(if $(filter aarch64 arm64,$(HOST_ARCH)),$(NATIVE_ARM),$(NATIVE_X86))"; \
	count=$$(nm -D --defined-only "$$so" | grep -c ' T Java_'); \
	echo "JNI exports in $$so: $$count"; \
	test "$$count" -eq 275

clean:
	rm -rf "$(BUILD_DIR)"

FORCE:
