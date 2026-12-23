/*
 * Mod-owned JNI bridge for AeroVM (opencomputers-riscv).
 *
 * AeroVM is an independent pure-C11 project and intentionally exports no JNI.
 * This translation unit lives in the mod repository, includes AeroVM's core
 * implementation unit read-only (no AeroVM files are modified), and layers the
 * legacy com.ocriscv.* JNI ABI on top of AeroVM's internal state.
 */

#include "aerovm_core.c"
#include "ocriscv_slice_compat.h"

#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

typedef struct jni_ctx_ext {
    aerovm_cpu_t *ctx;
    uint64_t csrs[RV_CSR_ARRAY_LEN];
    uint8_t active;
} jni_ctx_ext_t;

#define JNI_CTX_EXT_MAX 1024
static jni_ctx_ext_t jni_ctx_exts[JNI_CTX_EXT_MAX];
static volatile int jni_ctx_ext_lock = 0;

static jni_ctx_ext_t *jni_ctx_ext_lookup(aerovm_cpu_t *ctx, int create) {
    if (ctx == NULL) {
        return NULL;
    }
    while (__atomic_exchange_n(&jni_ctx_ext_lock, 1, __ATOMIC_ACQUIRE) != 0) {}
    jni_ctx_ext_t *slot = NULL;
    jni_ctx_ext_t *free_slot = NULL;
    for (uint32_t i = 0U; i < JNI_CTX_EXT_MAX; i++) {
        if (jni_ctx_exts[i].ctx == ctx) {
            slot = &jni_ctx_exts[i];
            break;
        }
        if (jni_ctx_exts[i].ctx == NULL && free_slot == NULL) {
            free_slot = &jni_ctx_exts[i];
        }
    }
    if (slot == NULL && create && free_slot != NULL) {
        memset(free_slot, 0, sizeof(*free_slot));
        free_slot->ctx = ctx;
        slot = free_slot;
    }
    __atomic_store_n(&jni_ctx_ext_lock, 0, __ATOMIC_RELEASE);
    return slot;
}

static uint64_t *jni_csrs_buf(aerovm_cpu_t *ctx) {
    jni_ctx_ext_t *e = jni_ctx_ext_lookup(ctx, 1);
    return (e != NULL) ? e->csrs : NULL;
}

static int jni_state_views_active_get(const aerovm_cpu_t *ctx) {
    jni_ctx_ext_t *e = jni_ctx_ext_lookup((aerovm_cpu_t *)ctx, 0);
    return (e != NULL) ? (int)__atomic_load_n(&e->active, __ATOMIC_ACQUIRE) : 0;
}

static void jni_state_views_active_set(aerovm_cpu_t *ctx, int active) {
    jni_ctx_ext_t *e = jni_ctx_ext_lookup(ctx, 1);
    if (e != NULL) {
        __atomic_store_n(&e->active, (uint8_t)(active != 0), __ATOMIC_RELEASE);
    }
}

static void jni_ctx_ext_detach_machine(aerovm_vm_core_t *m) {
    if (m == NULL) {
        return;
    }
    while (__atomic_exchange_n(&jni_ctx_ext_lock, 1, __ATOMIC_ACQUIRE) != 0) {}
    for (uint32_t h = 0U; h < m->num_harts && h < RV_MAX_HARTS; h++) {
        aerovm_cpu_t *ctx = m->harts[h];
        if (ctx == NULL) {
            continue;
        }
        for (uint32_t i = 0U; i < JNI_CTX_EXT_MAX; i++) {
            if (jni_ctx_exts[i].ctx == ctx) {
                memset(&jni_ctx_exts[i], 0, sizeof(jni_ctx_exts[i]));
            }
        }
    }
    __atomic_store_n(&jni_ctx_ext_lock, 0, __ATOMIC_RELEASE);
}

static void jni_views_pack_csrs(aerovm_cpu_t *ctx);
static void jni_views_apply_csrs(aerovm_cpu_t *ctx);

#include "ocriscv_jni_cpu.h"
#include "ocriscv_jni_platform.h"
#include "ocriscv_jni_media.h"
