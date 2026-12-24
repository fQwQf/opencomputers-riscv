/*
 * Mod-side compatibility copy of AeroVM's run_hart_slice_core_raw().
 * AeroVM skips the JIT path for a 1-instruction slice budget
 * (`if (jit_budget > 1)`), while the mod's JNI contract expects the dedicated
 * cached 1-insn partial-tail TB (0 interpreter fallbacks, compiled_blocks > 0).
 * This shim keeps AeroVM untouched and restores the original budget > 0 gate.
 * Re-synced against AeroVM commit d7d17e6.
 */
#ifndef OCRISCV_SLICE_COMPAT_H
#define OCRISCV_SLICE_COMPAT_H

static int32_t mod_run_hart_slice_core_raw(
    aerovm_cpu_t *ctx, int32_t maxSteps, const int64_t *cparams, int64_t out[14]) {
    if (out == NULL) {
        return RV_EXIT_BUDGET;
    }
    for (int i = 0; i < 14; ++i) {
        out[i] = 0;
    }

    if (ctx == NULL) {
        return RV_EXIT_BUDGET;
    }
    if (RV_UNLIKELY(ctx->arch == AEROVM_ARCH_LOONGARCH64)) {
        return aerovm_la64_run_slice(ctx, maxSteps, cparams, out);
    }

    aerovm_vm_core_t *m = ctx->machine;
    bool has_clint = (cparams != NULL);
    bool live_wallclock = false;
    uint64_t mtime = ctx->time_value;
    uint64_t mtimecmp = UINT64_MAX;
    uint64_t stimecmp = UINT64_MAX;
    bool sbi_timer_armed = false;
    int msip = 0;
    uint64_t ticks_per_256 = 0ULL;

    if (has_clint) {
        mtime           = (uint64_t)cparams[0];
        mtimecmp        = (uint64_t)cparams[1];
        stimecmp        = (uint64_t)cparams[2];
        sbi_timer_armed = (cparams[3] != 0);
        msip            = (int)(cparams[4] & 1LL);
        if (cparams[5] == -1LL) {
            live_wallclock = true;
            ticks_per_256 = 0ULL;
            uint64_t live = 0ULL;
            if (rv_read_machine_live_mtime(m, &live)) {
                if (live > mtime) {
                    mtime = live;
                }
                /* Keep ctx->mtime_live_wallclock = 1U so JIT CSR_TIME calls rv64_jit_helper_rdtime! */
                ctx->mtime_anchor_ns = rv_host_monotonic_ns();
                ctx->mtime_anchor_val = mtime;
                ctx->mtime_live_wallclock = 1U;
            } else {
                ctx->mtime_anchor_ns = rv_host_monotonic_ns();
                ctx->mtime_anchor_val = mtime;
                ctx->mtime_live_wallclock = 1U;
            }
        } else {
            ticks_per_256 = (cparams[5] > 0) ? (uint64_t)cparams[5] : 0ULL;
            ctx->mtime_live_wallclock = 0U;
        }
        if (ticks_per_256 != 0ULL && m != NULL &&
            __atomic_load_n(&m->io_time_hold, __ATOMIC_ACQUIRE) != 0U) {
            ticks_per_256 = 0ULL;
        }
        while (RV_UNLIKELY(ctx->clint_insn_accum >= 256U)) {
            ctx->clint_insn_accum -= 256U;
            mtime += ticks_per_256;
        }
        if (m != NULL) {
            m->clint_stimecmp[ctx->hart_id] = stimecmp;
            m->clint_sbi_timer_armed[ctx->hart_id] = sbi_timer_armed ? 1U : 0U;
        }
        clint_sync_to_cpu(ctx, mtime, mtimecmp, stimecmp, sbi_timer_armed, msip);
    } else {
        ctx->mtime_live_wallclock = 0U;
    }

    if (RV_UNLIKELY(ctx->unhandled_trap_pending != 0)) {
        ctx->unhandled_trap_pending = 0;
        ctx->mtime_live_wallclock = 0U;
        out[0] = RV_EXIT_UNHANDLED_TRAP;
        out[1] = 0;
        out[2] = (int64_t)ctx->last_trap_cause;
        out[3] = (int64_t)ctx->last_trap_tval;
        out[7] = (int64_t)mtime;
        out[8] = (int64_t)rv64_mip_load_atomic(ctx);
        out[12] = (m != NULL && __atomic_load_n(&m->fast_uart_tx_count, __ATOMIC_ACQUIRE) != 0U) ? 1 : 0;
        out[13] = slice_state_dirty_out(ctx);
        return RV_EXIT_UNHANDLED_TRAP;
    }

    if (ctx->machine != NULL && ctx->machine->num_harts > 1U) {
        uint32_t qspins = 0U;
        while (__atomic_load_n(&ctx->machine->jit_qsbr_active, __ATOMIC_ACQUIRE) != 0U) {
            uint64_t ep = __atomic_load_n(&ctx->machine->jit_qsbr_epoch, __ATOMIC_ACQUIRE);
            __atomic_store_n(&ctx->machine->hart_sync[ctx->hart_id].jit_qs_epoch, ep, __ATOMIC_RELEASE);
            if (++qspins >= 64U) {
                rv_thread_yield();
                qspins = 0U;
            }
        }
    }
    __atomic_store_n(&ctx->in_slice, 1U, __ATOMIC_SEQ_CST);

    if (RV_UNLIKELY(__atomic_load_n(&ctx->async_exit_flags, __ATOMIC_ACQUIRE) != 0U)) {
        if (rv64_process_async_flags(ctx)) {
            __atomic_store_n(&ctx->in_slice, 0U, __ATOMIC_SEQ_CST);
            ctx->mtime_live_wallclock = 0U;
            out[0] = RV_EXIT_BUDGET;
            out[1] = 0;
            out[7] = (int64_t)(has_clint ? mtime : ctx->time_value);
            out[8] = (int64_t)rv64_mip_load_atomic(ctx);
            out[12] = (m != NULL && __atomic_load_n(&m->fast_uart_tx_count, __ATOMIC_ACQUIRE) != 0U) ? 1 : 0;
            out[13] = slice_state_dirty_out(ctx);
            return RV_EXIT_BUDGET;
        }
    }

    int32_t steps = 0;
    uint32_t clint_accum = ctx->clint_insn_accum;
    int32_t exit_code = RV_EXIT_BUDGET;
    bool sbi_timer_dirty = false;
    ctx->jit_clint_ticking = (has_clint && ticks_per_256 > 0ULL) ? 1U : 0U;

    while (steps < maxSteps) {
        if (RV_UNLIKELY(__atomic_load_n(&ctx->async_exit_flags, __ATOMIC_ACQUIRE) != 0U)) {
            if (rv64_process_async_flags(ctx)) {
                break;
            }
        }
        if (live_wallclock) {
            uint64_t live = 0ULL;
            if (!rv_read_machine_live_mtime(m, &live)) {
                uint64_t now_ns = rv_host_monotonic_ns();
                uint64_t delta_ns = (now_ns >= ctx->mtime_anchor_ns) ? (now_ns - ctx->mtime_anchor_ns) : 0ULL;
                live = ctx->mtime_anchor_val + (delta_ns / 100ULL);
            }
            if (live > mtime) {
                mtime = live;
                clint_sync_to_cpu(ctx, mtime, mtimecmp, stimecmp, sbi_timer_armed, msip);
            }
        }
        /* 1. Pending interrupt check */
        if (RV_UNLIKELY((rv64_mip_load_atomic(ctx) & ctx->mie) != 0ULL)) {
            int irq_res = check_pending_interrupt(ctx);
            if (irq_res != 0) {
                if (irq_res == 2) {
                    exit_code = RV_EXIT_UNHANDLED_TRAP;
                    out[2] = (int64_t)ctx->last_trap_cause;
                    out[3] = (int64_t)ctx->last_trap_tval;
                    break;
                }
                steps++;
                clint_accum++;
                if (RV_UNLIKELY(clint_accum >= 256U)) {
                    clint_accum -= 256U;
                    if (has_clint) {
                        mtime += ticks_per_256;
                        clint_sync_to_cpu(ctx, mtime, mtimecmp, stimecmp, sbi_timer_armed, msip);
                    }
                }
                continue;
            }
        }

        /* 1.5 QEMU TCG-style x86_64 JIT fast path */
        if (RV_LIKELY(ctx->jit_enabled != 0 && ctx->jit_failed == 0)) {
            int64_t jit_budget = (int64_t)(maxSteps - steps);
            if (has_clint && ticks_per_256 > 0ULL) {
                uint64_t min_insns = (uint64_t)jit_budget;
                if ((ctx->mie & RV_MIP_MTIP) != 0ULL && mtime < mtimecmp) {
                    uint64_t delta = mtimecmp - mtime;
                    uint64_t batches = (delta - 1ULL) / ticks_per_256 + 1ULL;
                    if (batches < (UINT64_MAX >> 8)) {
                        uint64_t insns = (batches << 8) - (uint64_t)clint_accum;
                        if (insns < min_insns) {
                            min_insns = insns;
                        }
                    }
                }
                if (sbi_timer_armed && (ctx->mie & RV_MIP_STIP) != 0ULL && mtime < stimecmp) {
                    uint64_t delta = stimecmp - mtime;
                    uint64_t batches = (delta - 1ULL) / ticks_per_256 + 1ULL;
                    if (batches < (UINT64_MAX >> 8)) {
                        uint64_t insns = (batches << 8) - (uint64_t)clint_accum;
                        if (insns < min_insns) {
                            min_insns = insns;
                        }
                    }
                }
                jit_budget = (int64_t)min_insns;
            }

            if (jit_budget > 0) {
                rv64_clint_live_t clint_live;
                clint_live.has_clint = has_clint;
                clint_live.sbi_timer_armed = sbi_timer_armed;
                clint_live.msip = msip;
                clint_live.clint_accum = clint_accum;
                clint_live.mtime = mtime;
                clint_live.mtimecmp = mtimecmp;
                clint_live.stimecmp = stimecmp;
                clint_live.ticks_per_256 = ticks_per_256;
                clint_live.jit_budget_base = jit_budget;

                ctx->jit_exit_code = 0U;
                int64_t rem = rv64_jit_run(ctx, jit_budget, &clint_live);
                int64_t executed = jit_budget - rem;
                if (executed > 0) {
                    steps += (int32_t)executed;
                    clint_accum = clint_live.clint_accum;
                }
                if (clint_live.mtime > mtime) {
                    mtime = clint_live.mtime;
                }
                if (clint_live.stimecmp != stimecmp || clint_live.sbi_timer_armed != sbi_timer_armed) {
                    stimecmp = clint_live.stimecmp;
                    sbi_timer_armed = clint_live.sbi_timer_armed;
                    sbi_timer_dirty = true;
                    if (m != NULL) {
                        __atomic_store_n(&m->clint_stimecmp[ctx->hart_id], stimecmp, __ATOMIC_RELEASE);
                        __atomic_store_n(&m->clint_sbi_timer_armed[ctx->hart_id],
                                         sbi_timer_armed ? 1U : 0U, __ATOMIC_RELEASE);
                    }
                    clint_sync_to_cpu(ctx, mtime, mtimecmp, stimecmp, sbi_timer_armed, msip);
                }
                if (RV_UNLIKELY(ctx->jit_exit_code != 0U)) {
                    uint8_t je = ctx->jit_exit_code;
                    ctx->jit_exit_code = 0U;
                    exit_code = (int32_t)je;
                    if (je == RV_EXIT_UNHANDLED_TRAP) {
                        out[2] = (int64_t)ctx->last_trap_cause;
                        out[3] = (int64_t)ctx->last_trap_tval;
                    } else if (je == RV_EXIT_MMIO_READ) {
                        out[4] = (int64_t)ctx->mmio_phys_addr;
                        out[5] = (int64_t)ctx->mmio_width;
                        out[6] = 0;
                    } else if (je == RV_EXIT_MMIO_WRITE) {
                        out[4] = (int64_t)ctx->mmio_phys_addr;
                        out[5] = (int64_t)ctx->mmio_width;
                        out[6] = (int64_t)ctx->mmio_write_val;
                    }
                    break;
                }
                if (RV_UNLIKELY(__atomic_load_n(&ctx->async_exit_flags, __ATOMIC_ACQUIRE) != 0U)) {
                    if (rv64_process_async_flags(ctx)) {
                        break;
                    }
                }
                if (executed > 0) {
                    if (steps >= maxSteps) {
                        break;
                    }
                    if (ctx->jit_need_interp == 0U) {
                        continue;
                    }
                    ctx->jit_need_interp = 0U;
                    /* Re-check pending interrupts in case CLINT timer fired right before slow/complex insn */
                    if (RV_UNLIKELY((rv64_mip_load_atomic(ctx) & ctx->mie) != 0ULL)) {
                        int irq_res = check_pending_interrupt(ctx);
                        if (irq_res != 0) {
                            if (irq_res == 2) {
                                exit_code = RV_EXIT_UNHANDLED_TRAP;
                                out[2] = (int64_t)ctx->last_trap_cause;
                                out[3] = (int64_t)ctx->last_trap_tval;
                                break;
                            }
                            steps++;
                            clint_accum++;
                            if (RV_UNLIKELY(clint_accum >= 256U)) {
                                clint_accum -= 256U;
                                if (has_clint) {
                                    mtime += ticks_per_256;
                                    clint_sync_to_cpu(ctx, mtime, mtimecmp, stimecmp, sbi_timer_armed, msip);
                                }
                            }
                            continue;
                        }
                    }
                } else if (ctx->jit_need_interp == 0U) {
                    /* Clean pre-retire JIT exit (e.g. async IRQ/RFENCE/SMC check): re-enter loop for IRQ check. */
                    continue;
                } else {
                    ctx->jit_need_interp = 0U;
                }
            }
        }

        /* 2. Fetch instruction (C interpreter / TCG-JIT fallback path) */
        if (ctx->jit_enabled != 0) {
            ctx->jit_fallback_steps++;
        }
        uint32_t insn = 0U;
        int insn_len = 4;
        uint64_t trap_cause = 0ULL;
        uint64_t trap_tval = 0ULL;

        if (RV_UNLIKELY(!fetch_insn(ctx, &insn, &insn_len, &trap_cause, &trap_tval))) {
            int tres = handle_trap(ctx, trap_cause, trap_tval);
            if (tres == RV_EXIT_UNHANDLED_TRAP) {
                exit_code = RV_EXIT_UNHANDLED_TRAP;
                out[2] = (int64_t)ctx->last_trap_cause;
                out[3] = (int64_t)ctx->last_trap_tval;
                break;
            }
            steps++;
            clint_accum++;
            if (RV_UNLIKELY(clint_accum >= 256U)) {
                clint_accum -= 256U;
                if (has_clint) {
                    mtime += ticks_per_256;
                    clint_sync_to_cpu(ctx, mtime, mtimecmp, stimecmp, sbi_timer_armed, msip);
                }
            }
            continue;
        }

        /* 3. Execute instruction */
        uint64_t next_pc = ctx->pc + (uint64_t)(uint32_t)insn_len;
        int st = execute_insn32(ctx, insn, insn_len, &next_pc, &trap_cause, &trap_tval);

        if (RV_LIKELY(st == STEP_OK)) {
            if (RV_UNLIKELY((insn & 0x7FU) == 0x73U) && has_clint && m != NULL) {
                uint64_t m_st = __atomic_load_n(&m->clint_stimecmp[ctx->hart_id], __ATOMIC_ACQUIRE);
                bool m_arm = (__atomic_load_n(&m->clint_sbi_timer_armed[ctx->hart_id], __ATOMIC_ACQUIRE) != 0U);
                if (m_st != stimecmp || m_arm != sbi_timer_armed) {
                    stimecmp = m_st;
                    sbi_timer_armed = m_arm;
                    sbi_timer_dirty = true;
                    clint_sync_to_cpu(ctx, mtime, mtimecmp, stimecmp, sbi_timer_armed, msip);
                }
            }
            ctx->pc = next_pc;
            ctx->mcycle++;
            ctx->minstret++;
            steps++;
            clint_accum++;
            if (RV_UNLIKELY(clint_accum >= 256U)) {
                clint_accum -= 256U;
                if (has_clint) {
                    mtime += ticks_per_256;
                    clint_sync_to_cpu(ctx, mtime, mtimecmp, stimecmp, sbi_timer_armed, msip);
                }
            }
            continue;
        }

        if (st == STEP_TRAP) {
            int tres = handle_trap(ctx, trap_cause, trap_tval);
            if (tres == RV_EXIT_UNHANDLED_TRAP) {
                exit_code = RV_EXIT_UNHANDLED_TRAP;
                out[2] = (int64_t)ctx->last_trap_cause;
                out[3] = (int64_t)ctx->last_trap_tval;
                break;
            }
            steps++;
            clint_accum++;
            if (RV_UNLIKELY(clint_accum >= 256U)) {
                clint_accum -= 256U;
                if (has_clint) {
                    mtime += ticks_per_256;
                    clint_sync_to_cpu(ctx, mtime, mtimecmp, stimecmp, sbi_timer_armed, msip);
                }
            }
            continue;
        }

        if (st == STEP_WFI) {
            ctx->pc = next_pc;
            ctx->mcycle++;
            ctx->minstret++;
            steps++;
            clint_accum++;
            if (RV_UNLIKELY(clint_accum >= 256U)) {
                clint_accum -= 256U;
                if (has_clint) {
                    mtime += ticks_per_256;
                    clint_sync_to_cpu(ctx, mtime, mtimecmp, stimecmp, sbi_timer_armed, msip);
                }
            }
            if (live_wallclock && has_clint) {
                uint64_t live = 0ULL;
                if (!rv_read_machine_live_mtime(m, &live)) {
                    uint64_t now_ns = rv_host_monotonic_ns();
                    uint64_t delta_ns = (now_ns >= ctx->mtime_anchor_ns) ? (now_ns - ctx->mtime_anchor_ns) : 0ULL;
                    live = ctx->mtime_anchor_val + (delta_ns / 100ULL);
                }
                if (live > mtime) mtime = live;
                clint_sync_to_cpu(ctx, mtime, mtimecmp, stimecmp, sbi_timer_armed, msip);
            }
            if ((rv64_mip_load_atomic(ctx) & ctx->mie) != 0ULL) {
                continue;
            }
            exit_code = RV_EXIT_WFI;
            break;
        }

        if (st == STEP_ECALL) {
            exit_code = RV_EXIT_ECALL;
            break;
        }
        if (st == STEP_SBI_ECALL) {
            rv64_clint_live_t icl;
            icl.has_clint = has_clint;
            icl.sbi_timer_armed = sbi_timer_armed;
            icl.msip = msip;
            icl.clint_accum = clint_accum;
            icl.mtime = mtime;
            icl.mtimecmp = mtimecmp;
            icl.stimecmp = stimecmp;
            icl.ticks_per_256 = ticks_per_256;
            icl.jit_budget_base = 0;
            ctx->jit_clint_live = &icl;
            ctx->time_value = mtime;
            bool fast_ok = rv64_sbi_try_fast_ecall(
                ctx, (uint64_t)(uint32_t)ctx->pending_ecall_len, &icl, 0, false);
            ctx->jit_clint_live = NULL;
            if (fast_ok) {
                steps++;
                ctx->mcycle++;
                ctx->minstret++;
                clint_accum++;
                mtime = icl.mtime;
                if (icl.stimecmp != stimecmp || icl.sbi_timer_armed != sbi_timer_armed) {
                    stimecmp = icl.stimecmp;
                    sbi_timer_armed = icl.sbi_timer_armed;
                    sbi_timer_dirty = true;
                }
                if (RV_UNLIKELY(clint_accum >= 256U)) {
                    clint_accum -= 256U;
                    if (has_clint) mtime += ticks_per_256;
                }
                if (has_clint) clint_sync_to_cpu(ctx, mtime, mtimecmp, stimecmp, sbi_timer_armed, msip);
                continue;
            }
            exit_code = RV_EXIT_SBI_ECALL;
            break;
        }
        if (st == STEP_MMIO_READ) {
            exit_code = RV_EXIT_MMIO_READ;
            out[4] = (int64_t)ctx->mmio_phys_addr;
            out[5] = (int64_t)ctx->mmio_width;
            out[6] = 0;
            break;
        }
        if (st == STEP_MMIO_WRITE) {
            exit_code = RV_EXIT_MMIO_WRITE;
            out[4] = (int64_t)ctx->mmio_phys_addr;
            out[5] = (int64_t)ctx->mmio_width;
            out[6] = (int64_t)ctx->mmio_write_val;
            break;
        }
    }

    __atomic_store_n(&ctx->in_slice, 0U, __ATOMIC_SEQ_CST);

    if (live_wallclock && has_clint) {
        uint64_t live = 0ULL;
        if (!rv_read_machine_live_mtime(m, &live)) {
            uint64_t now_ns = rv_host_monotonic_ns();
            uint64_t delta_ns = (now_ns >= ctx->mtime_anchor_ns) ? (now_ns - ctx->mtime_anchor_ns) : 0ULL;
            live = ctx->mtime_anchor_val + (delta_ns / 100ULL);
        }
        if (live > mtime) {
            mtime = live;
            clint_sync_to_cpu(ctx, mtime, mtimecmp, stimecmp, sbi_timer_armed, msip);
        }
    }
    ctx->mtime_live_wallclock = 0U;
    ctx->clint_insn_accum = clint_accum;

    out[0] = (int64_t)exit_code;
    out[1] = (int64_t)steps;
    out[7] = (int64_t)(has_clint ? mtime : ctx->time_value);
    out[8] = (int64_t)rv64_mip_load_atomic(ctx);
    out[9] = (has_clint && sbi_timer_dirty) ? 1 : 0;
    out[10] = (int64_t)stimecmp;
    out[11] = (int64_t)(sbi_timer_armed ? 1 : 0);
    out[12] = (m != NULL && __atomic_load_n(&m->fast_uart_tx_count, __ATOMIC_ACQUIRE) != 0U) ? 1 : 0;
    out[13] = slice_state_dirty_out(ctx);
    return (int32_t)exit_code;
}

#endif /* OCRISCV_SLICE_COMPAT_H */
