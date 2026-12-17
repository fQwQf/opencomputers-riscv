package com.ocriscv.platform;

import java.util.Arrays;
import java.util.List;

import com.ocriscv.cpu.CsrFile;
import com.ocriscv.cpu.MemoryBus;
import com.ocriscv.cpu.Mmu;
import com.ocriscv.cpu.NativeCpuBridge;
import com.ocriscv.cpu.NativeExecutionSession;
import com.ocriscv.cpu.RamMemory;
import com.ocriscv.cpu.RiscVCpu;
import com.ocriscv.cpu.TrapException;

/**
 * Host Supervisor Binary Interface (SBI v2.0 + Legacy v0.1 + PMU + SUSP + DBCN + Multi-Hart SMP
 * HSM/sPI/RFNC) handler for direct S-mode RISC-V Linux and EDK II UEFI execution without requiring
 * a separate M-mode OpenSBI binary.
 */
public final class SbiHandler {

    public enum Action {
        CONTINUE,
        SHUTDOWN,
        REBOOT,
        HART_STOP
    }

    /** Kind of remote fence requested by the most recent {@link #handle} invocation. */
    public enum FenceKind {
        NONE,
        FENCE_I,
        SFENCE_VMA
    }

    /**
     * Multi-hart SMP coordinator callback interface implemented by {@code RiscVArchitecture}
     * (and SMP unit tests) to execute cross-hart SBI HSM, sPI, and RFNC operations.
     */
    public interface SmpHost {

        int getNumHarts();

        long hartStart(int callingHart, long targetHartId, long startAddr, long opaque);

        long hartStop(int callingHart);

        /**
         * Returns non-negative HSM state ({@link #HSM_STATE_STARTED}, {@link #HSM_STATE_STOPPED},
         * etc.) or a negative SBI error code ({@link #SBI_ERR_INVALID_PARAM}).
         */
        long hartGetStatus(long targetHartId);

        long hartSuspend(int callingHart, long suspendType, long resumeAddr, long opaque);

        long sendIpi(int callingHart, long hartMask, long hartMaskBase);

        long remoteFenceI(int callingHart, long hartMask, long hartMaskBase);

        long remoteSfenceVma(int callingHart, long hartMask, long hartMaskBase, long startAddr, long size);

        long suspSuspend(int callingHart, long suspendType, long resumeAddr, long opaque);
    }

    /** Maximum chunk buffer allocated on JVM heap for a single SBI DBCN transfer. */
    public static final int DBCN_CHUNK_BYTES = 4096;

    /** Maximum byte count transferred per single SBI DBCN call (callers loop on returned count). */
    public static final int DBCN_MAX_CALL_BYTES = 64 * 1024;

    // Standard SBI error codes
    public static final long SBI_SUCCESS = 0L;
    public static final long SBI_ERR_FAILED = -1L;
    public static final long SBI_ERR_NOT_SUPPORTED = -2L;
    public static final long SBI_ERR_INVALID_PARAM = -3L;
    public static final long SBI_ERR_DENIED = -4L;
    public static final long SBI_ERR_INVALID_ADDRESS = -5L;
    public static final long SBI_ERR_ALREADY_AVAILABLE = -6L;
    public static final long SBI_ERR_ALREADY_STARTED = -7L;
    public static final long SBI_ERR_ALREADY_STOPPED = -8L;

    // SBI spec & implementation identity
    public static final long SBI_SPEC_VERSION_1_0 = 0x0100_0000L;
    public static final long SBI_SPEC_VERSION_2_0 = 0x0200_0000L;
    public static final long SBI_SPEC_VERSION = SBI_SPEC_VERSION_2_0;
    // Local placeholder identity; an official numeric ID must be assigned by the RISC-V SBI TG.
    public static final long SBI_IMPL_ID = 0x4F43_5256L; // "OCRV"
    public static final long SBI_IMPL_VERSION = 0x0001_0000L;

    // Legacy Extension IDs (v0.1)
    public static final long EID_LEGACY_SET_TIMER = 0x00L;
    public static final long EID_LEGACY_CONSOLE_PUTCHAR = 0x01L;
    public static final long EID_LEGACY_CONSOLE_GETCHAR = 0x02L;
    public static final long EID_LEGACY_CLEAR_IPI = 0x03L;
    public static final long EID_LEGACY_SEND_IPI = 0x04L;
    public static final long EID_LEGACY_REMOTE_FENCE_I = 0x05L;
    public static final long EID_LEGACY_REMOTE_SFENCE_VMA = 0x06L;
    public static final long EID_LEGACY_REMOTE_SFENCE_VMA_ASID = 0x07L;
    public static final long EID_LEGACY_SHUTDOWN = 0x08L;

    // Standard Extension IDs (v0.2 / v1.0 / v2.0)
    public static final long EID_BASE = 0x10L;
    public static final long EID_TIME = 0x5449_4D45L; // "TIME"
    public static final long EID_SPI = 0x0073_5049L; // "sPI"
    public static final long EID_RFNC = 0x5246_4E43L; // "RFNC"
    public static final long EID_HSM = 0x0048_534DL; // "HSM"
    public static final long EID_SRST = 0x5352_5354L; // "SRST"
    public static final long EID_DBCN = 0x4442_434EL; // "DBCN"
    public static final long EID_PMU = 0x0050_4D55L; // "PMU"
    public static final long EID_SUSP = 0x5355_5350L; // "SUSP"

    // SRST reset types and reasons
    public static final long SRST_TYPE_SHUTDOWN = 0L;
    public static final long SRST_TYPE_COLD_REBOOT = 1L;
    public static final long SRST_TYPE_WARM_REBOOT = 2L;
    public static final long SRST_REASON_NONE = 0L;
    public static final long SRST_REASON_SYSTEM_FAILURE = 1L;

    // SUSP extension suspend types (bit 31 selects non-retentive)
    public static final long SUSP_SUSPEND_TYPE_RETENTIVE = 0x0000_0000L;
    public static final long SUSP_SUSPEND_TYPE_NON_RETENTIVE = 0x8000_0000L;

    // PMU extension function IDs
    public static final long PMU_FID_NUM_COUNTERS = 0L;
    public static final long PMU_FID_COUNTER_GET_INFO = 1L;
    public static final long PMU_FID_COUNTER_CFG_MATCH = 2L;
    public static final long PMU_FID_COUNTER_START = 3L;
    public static final long PMU_FID_COUNTER_STOP = 4L;
    public static final long PMU_FID_COUNTER_FW_READ = 5L;
    public static final long PMU_FID_COUNTER_FW_READ_HI = 6L;
    public static final long PMU_FID_SNAPSHOT_SET_SHMEM = 7L;

    // PMU counter layout: 3 standard hardware counters (cycle/time/instret) + firmware counters.
    public static final int PMU_HW_COUNTER_CYCLE = 0;
    public static final int PMU_HW_COUNTER_TIME = 1;
    public static final int PMU_HW_COUNTER_INSTRET = 2;
    public static final int PMU_HW_COUNTER_COUNT = 3;
    public static final int PMU_FW_COUNTER_COUNT = 8;
    public static final int PMU_FW_COUNTER_BASE = PMU_HW_COUNTER_COUNT;
    public static final int PMU_COUNTER_COUNT = PMU_HW_COUNTER_COUNT + PMU_FW_COUNTER_COUNT;

    // PMU counter info encoding (sbi_pmu_counter_get_info)
    public static final long PMU_COUNTER_CSR_OFFSET = 0L;
    public static final long PMU_COUNTER_CSR_MASK = 0xFFFL;
    public static final long PMU_COUNTER_WIDTH_OFFSET = 12L;
    public static final long PMU_COUNTER_WIDTH_MASK = 0x3FL;
    public static final long PMU_COUNTER_TYPE_OFFSET = 63L;
    public static final long PMU_COUNTER_TYPE_FW = 1L;

    // PMU event_idx encoding and event types
    public static final int PMU_EVENT_TYPE_SHIFT = 16;
    public static final long PMU_EVENT_TYPE_MASK = 0xFL;
    public static final long PMU_EVENT_CODE_MASK = 0xFFFFL;
    public static final long PMU_EVENT_TYPE_HW = 0L;
    public static final long PMU_EVENT_TYPE_HW_CACHE = 1L;
    public static final long PMU_EVENT_TYPE_HW_RAW = 2L;
    public static final long PMU_EVENT_TYPE_FW = 15L;
    public static final int PMU_HW_EVENT_CPU_CYCLES = 0;
    public static final int PMU_HW_EVENT_INSTRUCTIONS = 1;
    public static final int PMU_FW_EVENT_MAX = 22;
    public static final int PMU_FW_EVENT_MISALIGNED_LOAD = 0;
    public static final int PMU_FW_EVENT_MISALIGNED_STORE = 1;
    public static final int PMU_FW_EVENT_ACCESS_LOAD = 2;
    public static final int PMU_FW_EVENT_ACCESS_STORE = 3;
    public static final int PMU_FW_EVENT_ILLEGAL_INSN = 4;
    public static final int PMU_FW_EVENT_SET_TIMER = 5;
    public static final int PMU_FW_EVENT_IPI_SENT = 6;
    public static final int PMU_FW_EVENT_IPI_RECEIVED = 7;
    public static final int PMU_FW_EVENT_FENCE_I_SENT = 8;
    public static final int PMU_FW_EVENT_FENCE_I_RECEIVED = 9;
    public static final int PMU_FW_EVENT_SFENCE_VMA_SENT = 10;
    public static final int PMU_FW_EVENT_SFENCE_VMA_RECEIVED = 11;
    public static final int PMU_FW_EVENT_SFENCE_VMA_ASID_SENT = 12;
    public static final int PMU_FW_EVENT_SFENCE_VMA_ASID_RECEIVED = 13;
    public static final int PMU_FW_EVENT_HFENCE_GVMA_SENT = 14;
    public static final int PMU_FW_EVENT_HFENCE_GVMA_RECEIVED = 15;
    public static final int PMU_FW_EVENT_HFENCE_GVMA_VMID_SENT = 16;
    public static final int PMU_FW_EVENT_HFENCE_GVMA_VMID_RECEIVED = 17;
    public static final int PMU_FW_EVENT_HFENCE_VVMA_SENT = 18;
    public static final int PMU_FW_EVENT_HFENCE_VVMA_RECEIVED = 19;
    public static final int PMU_FW_EVENT_HFENCE_VVMA_ASID_SENT = 20;
    public static final int PMU_FW_EVENT_HFENCE_VVMA_ASID_RECEIVED = 21;

    // PMU counter_config_matching flags
    public static final long PMU_CFG_FLAG_SKIP_MATCH = 1L << 0;
    public static final long PMU_CFG_FLAG_CLEAR_VALUE = 1L << 1;
    public static final long PMU_CFG_FLAG_AUTO_START = 1L << 2;
    public static final long PMU_CFG_FLAG_SET_VUINH = 1L << 3;
    public static final long PMU_CFG_FLAG_SET_VSINH = 1L << 4;
    public static final long PMU_CFG_FLAG_SET_UINH = 1L << 5;
    public static final long PMU_CFG_FLAG_SET_SINH = 1L << 6;
    public static final long PMU_CFG_FLAG_SET_MINH = 1L << 7;

    // PMU counter_start / counter_stop flags
    public static final long PMU_START_FLAG_SET_INIT_VALUE = 1L << 0;
    public static final long PMU_STOP_FLAG_RESET = 1L << 0;

    private static final long PMU_EVENT_UNCONFIGURED = -1L;

    // HSM hart states (SBI v2.0 spec Table 38)
    public static final long HSM_STATE_STARTED = 0L;
    public static final long HSM_STATE_STOPPED = 1L;
    public static final long HSM_STATE_START_PENDING = 2L;
    public static final long HSM_STATE_STOP_PENDING = 3L;
    public static final long HSM_STATE_SUSPENDED = 4L;
    public static final long HSM_STATE_SUSPEND_PENDING = 5L;
    public static final long HSM_STATE_RESUME_PENDING = 6L;

    private final ClintDevice clint;
    private final Uart16550Device uart;
    private volatile SmpHost smpHost;
    private volatile FenceKind lastFenceKind = FenceKind.NONE;

    private static final class HandleOutcome {

        final Action action;
        final boolean skipPcAdvance;

        HandleOutcome(Action action, boolean skipPcAdvance) {
            this.action = action;
            this.skipPcAdvance = skipPcAdvance;
        }
    }

    private static final HandleOutcome NORMAL_CONTINUE = new HandleOutcome(Action.CONTINUE, false);
    private static final HandleOutcome PC_OVERRIDE_CONTINUE = new HandleOutcome(Action.CONTINUE, true);

    private static final class PmuRuntime {

        final long[] event = new long[PMU_COUNTER_COUNT];
        final long[] eventData = new long[PMU_COUNTER_COUNT];
        final long[] value = new long[PMU_COUNTER_COUNT];
        final long[] initial = new long[PMU_COUNTER_COUNT];
        final long[] startRaw = new long[PMU_COUNTER_COUNT];
        final long[] inhibit = new long[PMU_COUNTER_COUNT];
        final boolean[] configured = new boolean[PMU_COUNTER_COUNT];
        final boolean[] started = new boolean[PMU_COUNTER_COUNT];
        volatile int fwActiveCount;

        PmuRuntime() {
            Arrays.fill(event, PMU_EVENT_UNCONFIGURED);
        }
    }

    private final Object pmuLock = new Object();
    private final PmuRuntime[] pmu = new PmuRuntime[NativeCpuBridge.MAX_HARTS];

    public SbiHandler(ClintDevice clint, Uart16550Device uart) {
        this.clint = clint;
        this.uart = uart;
        for (int h = 0; h < pmu.length; h++) {
            this.pmu[h] = new PmuRuntime();
        }
    }

    public void setSmpHost(SmpHost smpHost) {
        this.smpHost = smpHost;
    }

    public SmpHost getSmpHost() {
        return smpHost;
    }

    public FenceKind getLastFenceKind() {
        return lastFenceKind;
    }

    public FenceKind consumeLastFenceKind() {
        FenceKind kind = this.lastFenceKind;
        this.lastFenceKind = FenceKind.NONE;
        return kind;
    }

    public static boolean isSupportedExtension(long eid) {
        if (eid >= EID_LEGACY_SET_TIMER && eid <= EID_LEGACY_SHUTDOWN) {
            return true;
        }
        return eid == EID_BASE || eid == EID_TIME
            || eid == EID_SPI
            || eid == EID_RFNC
            || eid == EID_HSM
            || eid == EID_SRST
            || eid == EID_DBCN
            || eid == EID_PMU
            || eid == EID_SUSP;
    }

    /**
     * Handles an S-mode SBI {@code ECALL}, sets return registers ({@code a0}, and {@code a1} for
     * modern extensions), advances PC past the {@code ECALL}, propagates remote fences to any
     * attached native backend, and returns the resulting host action.
     */
    public Action handle(RiscVCpu cpu) {
        return handle(cpu.getCsrs().getHartId(), cpu, null);
    }

    /**
     * Handles an S-mode SBI {@code ECALL} and propagates {@code REMOTE_FENCE_I} /
     * {@code REMOTE_SFENCE_VMA*} flushes to {@code nativeSession} (or to {@code cpu.getRam()}'s
     * attached native context when {@code nativeSession == null}).
     */
    public Action handle(RiscVCpu cpu, NativeExecutionSession nativeSession) {
        return handle(cpu.getCsrs().getHartId(), cpu, nativeSession);
    }

    /**
     * Handles an S-mode SBI {@code ECALL} on {@code callingHart} in a single-hart or multi-hart
     * MTTCG SMP machine.
     */
    public Action handle(int callingHart, RiscVCpu cpu, NativeExecutionSession nativeSession) {
        long eid = cpu.getReg(RiscVCpu.REG_A7);
        long fid = cpu.getReg(RiscVCpu.REG_A6);
        long a0 = cpu.getReg(RiscVCpu.REG_A0);
        long a1 = cpu.getReg(RiscVCpu.REG_A1);
        long a2 = cpu.getReg(RiscVCpu.REG_A2);
        long a3 = cpu.getReg(RiscVCpu.REG_A3);

        this.lastFenceKind = FenceKind.NONE;
        Action action = Action.CONTINUE;
        boolean skipPcAdvance = false;

        if (eid == EID_LEGACY_SET_TIMER) {
            if (clint != null) {
                clint.setSbiTimer(callingHart, a0, cpu.getCsrs());
            }
            recordPmuFwEvent(callingHart, PMU_FW_EVENT_SET_TIMER);
            cpu.setReg(RiscVCpu.REG_A0, SBI_SUCCESS);
        } else if (eid == EID_LEGACY_CONSOLE_PUTCHAR) {
            if (uart != null) {
                uart.writeTxByte((int) (a0 & 0xFFL));
            }
            cpu.setReg(RiscVCpu.REG_A0, SBI_SUCCESS);
        } else if (eid == EID_LEGACY_CONSOLE_GETCHAR) {
            int ch = uart != null ? uart.pollRxByte() : -1;
            cpu.setReg(RiscVCpu.REG_A0, ch);
        } else if (eid == EID_LEGACY_CLEAR_IPI) {
            if (clint != null) {
                clint.setSbiIpi(callingHart, false, cpu.getCsrs());
            }
            cpu.setReg(RiscVCpu.REG_A0, SBI_SUCCESS);
        } else if (eid == EID_LEGACY_SEND_IPI) {
            handleLegacySendIpi(callingHart, cpu, a0);
            cpu.setReg(RiscVCpu.REG_A0, SBI_SUCCESS);
        } else if (eid == EID_LEGACY_REMOTE_FENCE_I) {
            handleLegacyRemoteFence(callingHart, cpu, nativeSession, FenceKind.FENCE_I, a0, 0L, 0L,
                PMU_FW_EVENT_FENCE_I_SENT, PMU_FW_EVENT_FENCE_I_RECEIVED);
            cpu.setReg(RiscVCpu.REG_A0, SBI_SUCCESS);
        } else if (eid == EID_LEGACY_REMOTE_SFENCE_VMA) {
            handleLegacyRemoteFence(callingHart, cpu, nativeSession, FenceKind.SFENCE_VMA, a0, a1, a2,
                PMU_FW_EVENT_SFENCE_VMA_SENT, PMU_FW_EVENT_SFENCE_VMA_RECEIVED);
            cpu.setReg(RiscVCpu.REG_A0, SBI_SUCCESS);
        } else if (eid == EID_LEGACY_REMOTE_SFENCE_VMA_ASID) {
            handleLegacyRemoteFence(callingHart, cpu, nativeSession, FenceKind.SFENCE_VMA, a0, a1, a2,
                PMU_FW_EVENT_SFENCE_VMA_ASID_SENT, PMU_FW_EVENT_SFENCE_VMA_ASID_RECEIVED);
            cpu.setReg(RiscVCpu.REG_A0, SBI_SUCCESS);
        } else if (eid == EID_LEGACY_SHUTDOWN) {
            cpu.setReg(RiscVCpu.REG_A0, SBI_SUCCESS);
            action = Action.SHUTDOWN;
        } else if (eid == EID_BASE) {
            handleBase(cpu, fid, a0);
        } else if (eid == EID_TIME) {
            handleTime(callingHart, cpu, fid, a0);
            if (fid == 0L) {
                recordPmuFwEvent(callingHart, PMU_FW_EVENT_SET_TIMER);
            }
        } else if (eid == EID_SPI) {
            handleSpi(callingHart, cpu, fid, a0, a1);
        } else if (eid == EID_RFNC) {
            handleRfnc(callingHart, cpu, fid, a0, a1, a2, a3, cpu.getReg(RiscVCpu.REG_A4), nativeSession);
        } else if (eid == EID_HSM) {
            HandleOutcome outcome = handleHsm(callingHart, cpu, fid, a0, a1, a2);
            action = outcome.action;
            skipPcAdvance = outcome.skipPcAdvance;
        } else if (eid == EID_SRST) {
            action = handleSrst(cpu, fid, a0, a1);
        } else if (eid == EID_DBCN) {
            handleDbcn(cpu, fid, a0, a1, a2);
        } else if (eid == EID_PMU) {
            handlePmu(callingHart, cpu, fid, a0, a1, a2, a3, cpu.getReg(RiscVCpu.REG_A4));
        } else if (eid == EID_SUSP) {
            HandleOutcome outcome = handleSusp(callingHart, cpu, fid, a0, a1, a2);
            action = outcome.action;
            skipPcAdvance = outcome.skipPcAdvance;
        } else {
            setReturn(cpu, SBI_ERR_NOT_SUPPORTED, 0L);
        }

        if (!skipPcAdvance) {
            cpu.advancePcAfterEcall();
        }
        return action;
    }

    private static void applyNativeFence(int hartId, RiscVCpu cpu, NativeExecutionSession nativeSession,
        FenceKind fence) {
        if (fence == FenceKind.NONE) {
            return;
        }
        if (nativeSession != null && nativeSession.isOpen()) {
            if (fence == FenceKind.FENCE_I) {
                nativeSession.flushHartJitCache(hartId);
                nativeSession.flushHartTlb(hartId);
            } else {
                nativeSession.flushHartTlb(hartId);
            }
            return;
        }
        RamMemory ram = (cpu != null) ? cpu.getRam() : null;
        if (ram != null && ram.isNativeBacked()) {
            if (fence == FenceKind.FENCE_I) {
                ram.flushNativeJitCache();
                ram.flushNativeTlb();
            } else {
                ram.flushNativeTlb();
            }
        }
    }

    private long readLegacyHartMask(RiscVCpu cpu, long hartMaskPtr) {
        if (hartMaskPtr == 0L) {
            return -1L;
        }
        try {
            long pa = cpu.getMmu()
                .translate(hartMaskPtr, Mmu.AccessType.LOAD, CsrFile.PRIV_S, cpu.getCsrs(), cpu.getBus());
            return cpu.getBus()
                .read64(pa);
        } catch (TrapException ignored) {
            return 0L;
        }
    }

    private int smpHartCount() {
        SmpHost host = this.smpHost;
        return host != null ? Math.max(1, host.getNumHarts()) : 1;
    }

    /**
     * Validates the SBI hart_mask_base convention. Bits in hart_mask that correspond to
     * non-existent harts are ignored by the SBI specification, so only the base is checked.
     */
    private static boolean isValidHartMask(long mask, long base, int numHarts) {
        if (base == -1L) {
            return true;
        }
        return base >= 0L && base < numHarts;
    }

    private static boolean isHartSelected(long mask, long base, int hartId) {
        if (base == -1L) {
            return true;
        }
        long bit = (long) hartId - base;
        return bit >= 0L && bit < 64L && ((mask >>> (int) bit) & 1L) != 0L;
    }

    private void recordPmuEventToTargets(int sentCode, int recvCode, int callingHart, long mask, long base) {
        int count = smpHartCount();
        if (base == -1L) {
            recordPmuFwEvent(callingHart, sentCode);
            for (int h = 0; h < count; h++) {
                recordPmuFwEvent(h, recvCode);
            }
            return;
        }
        boolean any = false;
        for (int h = 0; h < count; h++) {
            if (isHartSelected(mask, base, h)) {
                any = true;
                recordPmuFwEvent(h, recvCode);
            }
        }
        if (any) {
            recordPmuFwEvent(callingHart, sentCode);
        }
    }

    private void handleLegacySendIpi(int callingHart, RiscVCpu cpu, long hartMaskPtr) {
        if (hartMaskPtr == 0L) {
            return;
        }
        long mask = readLegacyHartMask(cpu, hartMaskPtr);
        SmpHost host = this.smpHost;
        if (host != null && host.getNumHarts() > 1) {
            long err = host.sendIpi(callingHart, mask, 0L);
            if (err == SBI_SUCCESS) {
                recordPmuEventToTargets(PMU_FW_EVENT_IPI_SENT, PMU_FW_EVENT_IPI_RECEIVED, callingHart, mask, 0L);
            }
            return;
        }
        if (clint != null && (mask & 1L) != 0L) {
            clint.setSbiIpi(0, true, cpu.getCsrs());
        }
        recordPmuEventToTargets(PMU_FW_EVENT_IPI_SENT, PMU_FW_EVENT_IPI_RECEIVED, callingHart, mask, 0L);
    }

    private void handleLegacyRemoteFence(int callingHart, RiscVCpu cpu, NativeExecutionSession nativeSession,
        FenceKind kind, long hartMaskPtr, long startAddr, long size, int sentEvent, int recvEvent) {
        this.lastFenceKind = kind;
        SmpHost host = this.smpHost;
        if (host != null && host.getNumHarts() > 1) {
            long mask = (hartMaskPtr == 0L) ? -1L : readLegacyHartMask(cpu, hartMaskPtr);
            long base = (hartMaskPtr == 0L) ? -1L : 0L;
            long err;
            if (kind == FenceKind.FENCE_I) {
                err = host.remoteFenceI(callingHart, mask, base);
            } else {
                err = host.remoteSfenceVma(callingHart, mask, base, startAddr, size);
            }
            if (err == SBI_SUCCESS) {
                recordPmuEventToTargets(sentEvent, recvEvent, callingHart, mask, base);
            }
            return;
        }
        cpu.flushTlb();
        applyNativeFence(callingHart, cpu, nativeSession, kind);
        long mask = (hartMaskPtr == 0L) ? -1L : readLegacyHartMask(cpu, hartMaskPtr);
        long base = (hartMaskPtr == 0L) ? -1L : 0L;
        recordPmuEventToTargets(sentEvent, recvEvent, callingHart, mask, base);
    }

    private void handleBase(RiscVCpu cpu, long fid, long a0) {
        if (fid == 0L) {
            setReturn(cpu, SBI_SUCCESS, SBI_SPEC_VERSION);
        } else if (fid == 1L) {
            setReturn(cpu, SBI_SUCCESS, SBI_IMPL_ID);
        } else if (fid == 2L) {
            setReturn(cpu, SBI_SUCCESS, SBI_IMPL_VERSION);
        } else if (fid == 3L) {
            setReturn(cpu, SBI_SUCCESS, isSupportedExtension(a0) ? 1L : 0L);
        } else if (fid == 4L) {
            setReturn(cpu, SBI_SUCCESS, readMachineCsr(cpu, CsrFile.CSR_MVENDORID));
        } else if (fid == 5L) {
            setReturn(cpu, SBI_SUCCESS, readMachineCsr(cpu, CsrFile.CSR_MARCHID));
        } else if (fid == 6L) {
            setReturn(cpu, SBI_SUCCESS, readMachineCsr(cpu, CsrFile.CSR_MIMPID));
        } else {
            setReturn(cpu, SBI_ERR_NOT_SUPPORTED, 0L);
        }
    }

    private void handleTime(int callingHart, RiscVCpu cpu, long fid, long stimeValue) {
        if (fid == 0L) {
            if (clint != null) {
                clint.setSbiTimer(callingHart, stimeValue, cpu.getCsrs());
            }
            setReturn(cpu, SBI_SUCCESS, 0L);
        } else {
            setReturn(cpu, SBI_ERR_NOT_SUPPORTED, 0L);
        }
    }

    private void handleSpi(int callingHart, RiscVCpu cpu, long fid, long hartMask, long hartMaskBase) {
        if (fid == 0L) {
            SmpHost host = this.smpHost;
            int numHarts = smpHartCount();
            if (!isValidHartMask(hartMask, hartMaskBase, numHarts)) {
                setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
                return;
            }
            if (host != null && host.getNumHarts() > 1) {
                long err = host.sendIpi(callingHart, hartMask, hartMaskBase);
                setReturn(cpu, err, 0L);
                if (err == SBI_SUCCESS) {
                    recordPmuEventToTargets(PMU_FW_EVENT_IPI_SENT, PMU_FW_EVENT_IPI_RECEIVED, callingHart,
                        hartMask, hartMaskBase);
                }
                return;
            }
            if (clint != null && isHartSelected(hartMask, hartMaskBase, 0)) {
                clint.setSbiIpi(0, true, cpu.getCsrs());
            }
            recordPmuEventToTargets(PMU_FW_EVENT_IPI_SENT, PMU_FW_EVENT_IPI_RECEIVED, callingHart, hartMask,
                hartMaskBase);
            setReturn(cpu, SBI_SUCCESS, 0L);
        } else {
            setReturn(cpu, SBI_ERR_NOT_SUPPORTED, 0L);
        }
    }

    private void handleRfnc(int callingHart, RiscVCpu cpu, long fid, long hartMask, long hartMaskBase, long startAddr,
        long size, long asidOrVmid, NativeExecutionSession nativeSession) {
        if (fid < 0L || fid > 6L) {
            setReturn(cpu, SBI_ERR_NOT_SUPPORTED, 0L);
            return;
        }
        SmpHost host = this.smpHost;
        int numHarts = smpHartCount();
        if (!isValidHartMask(hartMask, hartMaskBase, numHarts)) {
            setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
            return;
        }
        int sentEvent;
        int recvEvent;
        switch ((int) fid) {
            case 0:
                sentEvent = PMU_FW_EVENT_FENCE_I_SENT;
                recvEvent = PMU_FW_EVENT_FENCE_I_RECEIVED;
                break;
            case 1:
                sentEvent = PMU_FW_EVENT_SFENCE_VMA_SENT;
                recvEvent = PMU_FW_EVENT_SFENCE_VMA_RECEIVED;
                break;
            case 2:
                sentEvent = PMU_FW_EVENT_SFENCE_VMA_ASID_SENT;
                recvEvent = PMU_FW_EVENT_SFENCE_VMA_ASID_RECEIVED;
                break;
            case 3:
                sentEvent = PMU_FW_EVENT_HFENCE_GVMA_VMID_SENT;
                recvEvent = PMU_FW_EVENT_HFENCE_GVMA_VMID_RECEIVED;
                break;
            case 4:
                sentEvent = PMU_FW_EVENT_HFENCE_GVMA_SENT;
                recvEvent = PMU_FW_EVENT_HFENCE_GVMA_RECEIVED;
                break;
            case 5:
                sentEvent = PMU_FW_EVENT_HFENCE_VVMA_ASID_SENT;
                recvEvent = PMU_FW_EVENT_HFENCE_VVMA_ASID_RECEIVED;
                break;
            default:
                sentEvent = PMU_FW_EVENT_HFENCE_VVMA_SENT;
                recvEvent = PMU_FW_EVENT_HFENCE_VVMA_RECEIVED;
                break;
        }
        // The emulated TLB is VA-global without ASID/G-stage tags; ASID and HFENCE requests
        // therefore conservatively perform a full flush (architecturally allowed over-invalidation).
        if (fid == 0L) {
            this.lastFenceKind = FenceKind.FENCE_I;
            if (host != null && host.getNumHarts() > 1) {
                long err = host.remoteFenceI(callingHart, hartMask, hartMaskBase);
                setReturn(cpu, err, 0L);
                if (err == SBI_SUCCESS) {
                    recordPmuEventToTargets(sentEvent, recvEvent, callingHart, hartMask, hartMaskBase);
                }
                return;
            }
            cpu.flushTlb();
            applyNativeFence(callingHart, cpu, nativeSession, FenceKind.FENCE_I);
            recordPmuEventToTargets(sentEvent, recvEvent, callingHart, hartMask, hartMaskBase);
            setReturn(cpu, SBI_SUCCESS, 0L);
        } else {
            this.lastFenceKind = FenceKind.SFENCE_VMA;
            if (host != null && host.getNumHarts() > 1) {
                long err = host.remoteSfenceVma(callingHart, hartMask, hartMaskBase, startAddr, size);
                setReturn(cpu, err, 0L);
                if (err == SBI_SUCCESS) {
                    recordPmuEventToTargets(sentEvent, recvEvent, callingHart, hartMask, hartMaskBase);
                }
                return;
            }
            cpu.flushTlb();
            applyNativeFence(callingHart, cpu, nativeSession, FenceKind.SFENCE_VMA);
            recordPmuEventToTargets(sentEvent, recvEvent, callingHart, hartMask, hartMaskBase);
            setReturn(cpu, SBI_SUCCESS, 0L);
        }
    }

    private static boolean isNonRetentiveSuspend(long suspendType) {
        return (suspendType & SUSP_SUSPEND_TYPE_NON_RETENTIVE) != 0L;
    }

    private static long validateSuspendRequest(RiscVCpu cpu, long suspendType, long resumeAddr) {
        if ((suspendType & ~0xFFFF_FFFFL) != 0L) {
            return SBI_ERR_INVALID_PARAM;
        }
        long type = suspendType & 0xFFFF_FFFFL;
        if (type == SUSP_SUSPEND_TYPE_RETENTIVE) {
            return SBI_SUCCESS;
        }
        if (type == SUSP_SUSPEND_TYPE_NON_RETENTIVE) {
            if (!isValidResumeAddress(cpu, resumeAddr)) {
                return SBI_ERR_INVALID_ADDRESS;
            }
            return SBI_SUCCESS;
        }
        return SBI_ERR_NOT_SUPPORTED;
    }

    private static boolean isValidResumeAddress(RiscVCpu cpu, long addr) {
        if (addr == 0L || (addr & 3L) != 0L) {
            return false;
        }
        RamMemory ram = cpu.getRam();
        if (ram != null && isRangeWithin(addr, 1L, ram.getBaseAddress(), ram.getSizeBytes())) {
            return true;
        }
        MemoryBus bus = cpu.getBus();
        return bus != null && isRangeWithinPFlash(bus, addr, 1L);
    }

    private HandleOutcome resumeFromNonRetentiveSuspend(int callingHart, RiscVCpu cpu, long resumeAddr, long opaque) {
        cpu.setPrivilege(RiscVCpu.PRIV_S);
        cpu.setPc(resumeAddr);
        cpu.setReg(RiscVCpu.REG_A0, callingHart);
        cpu.setReg(RiscVCpu.REG_A1, opaque);
        return PC_OVERRIDE_CONTINUE;
    }

    private HandleOutcome handleHsm(int callingHart, RiscVCpu cpu, long fid, long a0, long a1, long a2) {
        SmpHost host = this.smpHost;
        if (fid == 0L) {
            // sbi_hart_start(hartid, start_addr, opaque)
            if (host != null) {
                if (a1 == 0L || (a1 & 3L) != 0L) {
                    setReturn(cpu, SBI_ERR_INVALID_ADDRESS, 0L);
                    return NORMAL_CONTINUE;
                }
                long err = host.hartStart(callingHart, a0, a1, a2);
                setReturn(cpu, err, 0L);
                return NORMAL_CONTINUE;
            }
            if (a0 == 0L) {
                setReturn(cpu, SBI_ERR_ALREADY_AVAILABLE, 0L);
            } else {
                setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
            }
            return NORMAL_CONTINUE;
        }
        if (fid == 1L) {
            // sbi_hart_stop()
            if (host != null && host.getNumHarts() > 1) {
                long err = host.hartStop(callingHart);
                setReturn(cpu, err, 0L);
                return err == SBI_SUCCESS ? new HandleOutcome(Action.HART_STOP, false) : NORMAL_CONTINUE;
            }
            setReturn(cpu, SBI_SUCCESS, 0L);
            return new HandleOutcome(Action.SHUTDOWN, false);
        }
        if (fid == 2L) {
            // sbi_hart_get_status(hartid)
            if (host != null) {
                long res = host.hartGetStatus(a0);
                if (res < 0L) {
                    setReturn(cpu, res, 0L);
                } else {
                    setReturn(cpu, SBI_SUCCESS, res);
                }
                return NORMAL_CONTINUE;
            }
            if (a0 == 0L) {
                setReturn(cpu, SBI_SUCCESS, HSM_STATE_STARTED);
            } else {
                setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
            }
            return NORMAL_CONTINUE;
        }
        if (fid == 3L) {
            // sbi_hart_suspend(suspend_type, resume_addr, opaque)
            long suspendErr = validateSuspendRequest(cpu, a0, a1);
            if (suspendErr != SBI_SUCCESS) {
                setReturn(cpu, suspendErr, 0L);
                return NORMAL_CONTINUE;
            }
            if (host != null) {
                long err = host.hartSuspend(callingHart, a0, a1, a2);
                if (err != SBI_SUCCESS) {
                    setReturn(cpu, err, 0L);
                    return NORMAL_CONTINUE;
                }
            }
            if (isNonRetentiveSuspend(a0)) {
                return resumeFromNonRetentiveSuspend(callingHart, cpu, a1, a2);
            }
            setReturn(cpu, SBI_SUCCESS, 0L);
            return NORMAL_CONTINUE;
        }
        setReturn(cpu, SBI_ERR_NOT_SUPPORTED, 0L);
        return NORMAL_CONTINUE;
    }

    private HandleOutcome handleSusp(int callingHart, RiscVCpu cpu, long fid, long suspendType, long resumeAddr,
        long opaque) {
        if (fid != 0L) {
            setReturn(cpu, SBI_ERR_NOT_SUPPORTED, 0L);
            return NORMAL_CONTINUE;
        }
        long suspendErr = validateSuspendRequest(cpu, suspendType, resumeAddr);
        if (suspendErr != SBI_SUCCESS) {
            setReturn(cpu, suspendErr, 0L);
            return NORMAL_CONTINUE;
        }
        SmpHost host = this.smpHost;
        if (host != null) {
            long err = host.suspSuspend(callingHart, suspendType, resumeAddr, opaque);
            if (err != SBI_SUCCESS) {
                setReturn(cpu, err, 0L);
                return NORMAL_CONTINUE;
            }
        }
        if (isNonRetentiveSuspend(suspendType)) {
            return resumeFromNonRetentiveSuspend(callingHart, cpu, resumeAddr, opaque);
        }
        setReturn(cpu, SBI_SUCCESS, 0L);
        return NORMAL_CONTINUE;
    }

    private Action handleSrst(RiscVCpu cpu, long fid, long resetType, long resetReason) {
        if (fid != 0L) {
            setReturn(cpu, SBI_ERR_NOT_SUPPORTED, 0L);
            return Action.CONTINUE;
        }
        if (resetReason != SRST_REASON_NONE && resetReason != SRST_REASON_SYSTEM_FAILURE) {
            setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
            return Action.CONTINUE;
        }
        if (resetType == SRST_TYPE_SHUTDOWN) {
            setReturn(cpu, SBI_SUCCESS, 0L);
            return Action.SHUTDOWN;
        }
        if (resetType == SRST_TYPE_COLD_REBOOT || resetType == SRST_TYPE_WARM_REBOOT) {
            setReturn(cpu, SBI_SUCCESS, 0L);
            return Action.REBOOT;
        }
        setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
        return Action.CONTINUE;
    }

    private static long pmuCounterInfo(int counterIdx) {
        if (counterIdx == PMU_HW_COUNTER_CYCLE) {
            return CsrFile.CSR_CYCLE | (63L << PMU_COUNTER_WIDTH_OFFSET);
        }
        if (counterIdx == PMU_HW_COUNTER_TIME) {
            return CsrFile.CSR_TIME | (63L << PMU_COUNTER_WIDTH_OFFSET);
        }
        if (counterIdx == PMU_HW_COUNTER_INSTRET) {
            return CsrFile.CSR_INSTRET | (63L << PMU_COUNTER_WIDTH_OFFSET);
        }
        return (63L << PMU_COUNTER_WIDTH_OFFSET) | (PMU_COUNTER_TYPE_FW << PMU_COUNTER_TYPE_OFFSET);
    }

    private static boolean pmuMaskValid(long base, long mask) {
        if (base < 0L || base >= PMU_COUNTER_COUNT || mask == 0L) {
            return false;
        }
        for (int bit = 0; bit < 64; bit++) {
            if (((mask >>> bit) & 1L) != 0L && base + bit >= PMU_COUNTER_COUNT) {
                return false;
            }
        }
        return true;
    }

    private static boolean pmuSelected(long base, long mask, int counterIdx) {
        long bit = (long) counterIdx - base;
        return bit >= 0L && bit < 64L && ((mask >>> (int) bit) & 1L) != 0L;
    }

    private static long readHwCounterRaw(RiscVCpu cpu, int counterIdx) {
        CsrFile csrs = cpu.getCsrs();
        if (counterIdx == PMU_HW_COUNTER_CYCLE) {
            return csrs.getMcycle();
        }
        if (counterIdx == PMU_HW_COUNTER_TIME) {
            return csrs.getTimeValue();
        }
        if (counterIdx == PMU_HW_COUNTER_INSTRET) {
            return csrs.getMinstret();
        }
        return 0L;
    }

    private static void writeHwCounterStartValue(RiscVCpu cpu, int counterIdx, long value) {
        if (counterIdx == PMU_HW_COUNTER_CYCLE) {
            cpu.getCsrs().setMcycle(value);
        } else if (counterIdx == PMU_HW_COUNTER_INSTRET) {
            cpu.getCsrs().setMinstret(value);
        }
    }

    private static void updatePmuStarted(PmuRuntime rt, int counterIdx, boolean started) {
        if (rt.started[counterIdx] == started) {
            return;
        }
        rt.started[counterIdx] = started;
        if (counterIdx >= PMU_FW_COUNTER_BASE) {
            rt.fwActiveCount += started ? 1 : -1;
        }
    }

    private void clearPmuCounter(int hartId, RiscVCpu cpu, int counterIdx) {
        PmuRuntime rt = pmu[hartId];
        rt.value[counterIdx] = 0L;
        rt.initial[counterIdx] = 0L;
        if (counterIdx < PMU_HW_COUNTER_COUNT) {
            if (counterIdx != PMU_HW_COUNTER_TIME) {
                writeHwCounterStartValue(cpu, counterIdx, 0L);
            }
            rt.startRaw[counterIdx] = readHwCounterRaw(cpu, counterIdx);
        }
    }

    private long readPmuCounterValue(RiscVCpu cpu, int hartId, int counterIdx) {
        PmuRuntime rt = pmu[hartId];
        if (counterIdx >= PMU_FW_COUNTER_BASE) {
            return rt.value[counterIdx];
        }
        if (!rt.started[counterIdx]) {
            return rt.value[counterIdx];
        }
        long raw = readHwCounterRaw(cpu, counterIdx);
        return rt.initial[counterIdx] + (raw - rt.startRaw[counterIdx]);
    }

    private void startPmuCounter(int hartId, RiscVCpu cpu, int counterIdx, boolean setInit, long initialValue) {
        PmuRuntime rt = pmu[hartId];
        if (counterIdx >= PMU_FW_COUNTER_BASE) {
            if (setInit) {
                rt.value[counterIdx] = initialValue;
            }
            updatePmuStarted(rt, counterIdx, true);
            return;
        }
        if (setInit) {
            writeHwCounterStartValue(cpu, counterIdx, initialValue);
            rt.initial[counterIdx] = initialValue;
        } else {
            rt.initial[counterIdx] = rt.value[counterIdx];
        }
        rt.startRaw[counterIdx] = readHwCounterRaw(cpu, counterIdx);
        updatePmuStarted(rt, counterIdx, true);
    }

    private void pmuConfigMatch(int hartId, RiscVCpu cpu, long base, long mask, long flags, long eventIdx,
        long eventData) {
        if (!pmuMaskValid(base, mask)) {
            setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
            return;
        }
        if ((flags & ~0xFFL) != 0L) {
            setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
            return;
        }
        if ((eventIdx & ~0xFFFFFL) != 0L) {
            setReturn(cpu, SBI_ERR_NOT_SUPPORTED, 0L);
            return;
        }
        long eventType = (eventIdx >>> PMU_EVENT_TYPE_SHIFT) & PMU_EVENT_TYPE_MASK;
        long eventCode = eventIdx & PMU_EVENT_CODE_MASK;
        int requiredHwCounter = -1;
        if (eventType == PMU_EVENT_TYPE_FW) {
            if (eventCode >= PMU_FW_EVENT_MAX) {
                setReturn(cpu, SBI_ERR_NOT_SUPPORTED, 0L);
                return;
            }
            if (eventData != 0L) {
                setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
                return;
            }
        } else if (eventType == PMU_EVENT_TYPE_HW) {
            if (eventCode == PMU_HW_EVENT_CPU_CYCLES) {
                requiredHwCounter = PMU_HW_COUNTER_CYCLE;
            } else if (eventCode == PMU_HW_EVENT_INSTRUCTIONS) {
                requiredHwCounter = PMU_HW_COUNTER_INSTRET;
            } else {
                setReturn(cpu, SBI_ERR_NOT_SUPPORTED, 0L);
                return;
            }
        } else {
            setReturn(cpu, SBI_ERR_NOT_SUPPORTED, 0L);
            return;
        }

        PmuRuntime rt = pmu[hartId];
        int chosen = -1;
        boolean matchedExisting = false;
        if ((flags & PMU_CFG_FLAG_SKIP_MATCH) == 0L) {
            for (int i = 0; i < PMU_COUNTER_COUNT; i++) {
                if (!pmuSelected(base, mask, i) || !rt.configured[i]) {
                    continue;
                }
                if (eventType == PMU_EVENT_TYPE_FW && i < PMU_FW_COUNTER_BASE) {
                    continue;
                }
                if (eventType == PMU_EVENT_TYPE_HW && i != requiredHwCounter) {
                    continue;
                }
                if (rt.event[i] == eventIdx && rt.eventData[i] == eventData) {
                    chosen = i;
                    matchedExisting = true;
                    break;
                }
            }
        }
        if (chosen < 0) {
            if (eventType == PMU_EVENT_TYPE_FW) {
                for (int i = PMU_FW_COUNTER_BASE; i < PMU_COUNTER_COUNT; i++) {
                    if (pmuSelected(base, mask, i) && !rt.configured[i]) {
                        chosen = i;
                        break;
                    }
                }
            } else if (pmuSelected(base, mask, requiredHwCounter) && !rt.configured[requiredHwCounter]) {
                chosen = requiredHwCounter;
            }
        }
        if (chosen < 0) {
            setReturn(cpu, SBI_ERR_FAILED, 0L);
            return;
        }
        rt.inhibit[chosen] = flags & 0xF8L;
        if (!matchedExisting) {
            rt.event[chosen] = eventIdx;
            rt.eventData[chosen] = eventData;
            rt.configured[chosen] = true;
            updatePmuStarted(rt, chosen, false);
        }
        if ((flags & PMU_CFG_FLAG_CLEAR_VALUE) != 0L) {
            clearPmuCounter(hartId, cpu, chosen);
        }
        if ((flags & PMU_CFG_FLAG_AUTO_START) != 0L) {
            startPmuCounter(hartId, cpu, chosen, false, 0L);
        }
        setReturn(cpu, SBI_SUCCESS, chosen);
    }

    private void pmuStart(int hartId, RiscVCpu cpu, long base, long mask, long flags, long initialValue) {
        if (!pmuMaskValid(base, mask)) {
            setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
            return;
        }
        if ((flags & ~PMU_START_FLAG_SET_INIT_VALUE) != 0L) {
            setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
            return;
        }
        PmuRuntime rt = pmu[hartId];
        for (int i = 0; i < PMU_COUNTER_COUNT; i++) {
            if (pmuSelected(base, mask, i) && !rt.configured[i]) {
                setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
                return;
            }
        }
        boolean setInit = (flags & PMU_START_FLAG_SET_INIT_VALUE) != 0L;
        for (int i = 0; i < PMU_COUNTER_COUNT; i++) {
            if (pmuSelected(base, mask, i)) {
                startPmuCounter(hartId, cpu, i, setInit, initialValue);
            }
        }
        setReturn(cpu, SBI_SUCCESS, 0L);
    }

    private void pmuStop(int hartId, RiscVCpu cpu, long base, long mask, long flags) {
        if (!pmuMaskValid(base, mask)) {
            setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
            return;
        }
        if ((flags & ~PMU_STOP_FLAG_RESET) != 0L) {
            setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
            return;
        }
        PmuRuntime rt = pmu[hartId];
        for (int i = 0; i < PMU_COUNTER_COUNT; i++) {
            if (pmuSelected(base, mask, i) && !rt.configured[i]) {
                setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
                return;
            }
        }
        boolean reset = (flags & PMU_STOP_FLAG_RESET) != 0L;
        for (int i = 0; i < PMU_COUNTER_COUNT; i++) {
            if (!pmuSelected(base, mask, i)) {
                continue;
            }
            if (rt.started[i]) {
                rt.value[i] = readPmuCounterValue(cpu, hartId, i);
            }
            updatePmuStarted(rt, i, false);
            if (reset) {
                rt.value[i] = 0L;
                rt.initial[i] = 0L;
                rt.startRaw[i] = 0L;
                rt.inhibit[i] = 0L;
                rt.eventData[i] = 0L;
                rt.event[i] = PMU_EVENT_UNCONFIGURED;
                rt.configured[i] = false;
            }
        }
        setReturn(cpu, SBI_SUCCESS, 0L);
    }

    private void pmuFwRead(int hartId, RiscVCpu cpu, long counterIdx, boolean high) {
        if (counterIdx < PMU_FW_COUNTER_BASE || counterIdx >= PMU_COUNTER_COUNT) {
            setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
            return;
        }
        PmuRuntime rt = pmu[hartId];
        long value = rt.value[(int) counterIdx];
        if (high) {
            value >>>= 32;
        }
        setReturn(cpu, SBI_SUCCESS, value);
    }

    private void handlePmu(int hartId, RiscVCpu cpu, long fid, long a0, long a1, long a2, long a3, long a4) {
        if (fid == PMU_FID_NUM_COUNTERS) {
            setReturn(cpu, SBI_SUCCESS, PMU_COUNTER_COUNT);
            return;
        }
        if (fid == PMU_FID_COUNTER_GET_INFO) {
            if (a0 < 0L || a0 >= PMU_COUNTER_COUNT) {
                setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
            } else {
                setReturn(cpu, SBI_SUCCESS, pmuCounterInfo((int) a0));
            }
            return;
        }
        if (hartId < 0 || hartId >= pmu.length) {
            setReturn(cpu, SBI_ERR_INVALID_PARAM, 0L);
            return;
        }
        if (fid < PMU_FID_COUNTER_CFG_MATCH || fid > PMU_FID_COUNTER_FW_READ_HI) {
            setReturn(cpu, SBI_ERR_NOT_SUPPORTED, 0L);
            return;
        }
        synchronized (pmuLock) {
            if (fid == PMU_FID_COUNTER_CFG_MATCH) {
                pmuConfigMatch(hartId, cpu, a0, a1, a2, a3, a4);
            } else if (fid == PMU_FID_COUNTER_START) {
                pmuStart(hartId, cpu, a0, a1, a2, a3);
            } else if (fid == PMU_FID_COUNTER_STOP) {
                pmuStop(hartId, cpu, a0, a1, a2);
            } else if (fid == PMU_FID_COUNTER_FW_READ) {
                pmuFwRead(hartId, cpu, a0, false);
            } else {
                pmuFwRead(hartId, cpu, a0, true);
            }
        }
    }

    private void recordPmuFwEvent(int hartId, int eventCode) {
        if (hartId < 0 || hartId >= pmu.length || eventCode < 0 || eventCode >= PMU_FW_EVENT_MAX) {
            return;
        }
        PmuRuntime rt = pmu[hartId];
        if (rt.fwActiveCount == 0) {
            return;
        }
        long eventIdx = (PMU_EVENT_TYPE_FW << PMU_EVENT_TYPE_SHIFT) | (long) eventCode;
        synchronized (pmuLock) {
            if (rt.fwActiveCount == 0) {
                return;
            }
            for (int i = PMU_FW_COUNTER_BASE; i < PMU_COUNTER_COUNT; i++) {
                if (rt.configured[i] && rt.started[i] && rt.event[i] == eventIdx) {
                    rt.value[i]++;
                }
            }
        }
    }

    private void handleDbcn(RiscVCpu cpu, long fid, long a0, long a1, long a2) {
        if (fid == 0L) {
            // sbi_debug_console_write(num_bytes, base_addr_lo, base_addr_hi)
            if (a2 != 0L || a0 < 0L) {
                setReturn(cpu, SBI_ERR_INVALID_ADDRESS, 0L);
                return;
            }
            if (a0 == 0L) {
                setReturn(cpu, SBI_SUCCESS, 0L);
                return;
            }
            RamMemory ram = cpu.getRam();
            MemoryBus bus = cpu.getBus();
            boolean inRam = ram != null && isRangeWithin(a1, a0, ram.getBaseAddress(), ram.getSizeBytes());
            boolean inPFlash = !inRam && isRangeWithinPFlash(bus, a1, a0);
            if (!inRam && !inPFlash) {
                setReturn(cpu, SBI_ERR_INVALID_ADDRESS, 0L);
                return;
            }
            int toWrite = (int) Math.min(a0, (long) DBCN_MAX_CALL_BYTES);
            byte[] chunkBuf = new byte[Math.min(toWrite, DBCN_CHUNK_BYTES)];
            int written = 0;
            try {
                while (written < toWrite) {
                    int step = Math.min(chunkBuf.length, toWrite - written);
                    if (inRam) {
                        ram.readBytes(a1 + (long) written, chunkBuf, 0, step);
                    } else {
                        byte[] busChunk = bus.readBytes(a1 + (long) written, step);
                        System.arraycopy(busChunk, 0, chunkBuf, 0, step);
                    }
                    if (uart != null) {
                        for (int i = 0; i < step; i++) {
                            uart.writeTxByte(chunkBuf[i] & 0xFF);
                        }
                    }
                    written += step;
                }
                setReturn(cpu, SBI_SUCCESS, written);
            } catch (TrapException e) {
                setReturn(cpu, SBI_ERR_INVALID_ADDRESS, 0L);
            }
        } else if (fid == 1L) {
            // sbi_debug_console_read(num_bytes, base_addr_lo, base_addr_hi)
            if (a2 != 0L || a0 < 0L) {
                setReturn(cpu, SBI_ERR_INVALID_ADDRESS, 0L);
                return;
            }
            if (a0 == 0L) {
                setReturn(cpu, SBI_SUCCESS, 0L);
                return;
            }
            RamMemory ram = cpu.getRam();
            if (ram == null) {
                setReturn(cpu, SBI_ERR_INVALID_ADDRESS, 0L);
                return;
            }
            long offset = a1 - ram.getBaseAddress();
            if (offset < 0L || a0 > ram.getSizeBytes() || offset > ram.getSizeBytes() - a0) {
                setReturn(cpu, SBI_ERR_INVALID_ADDRESS, 0L);
                return;
            }
            int maxRead = (int) Math.min(a0, (long) DBCN_MAX_CALL_BYTES);
            int readCount = 0;
            if (uart != null) {
                byte[] chunkBuf = new byte[Math.min(maxRead, DBCN_CHUNK_BYTES)];
                while (readCount < maxRead) {
                    int want = Math.min(chunkBuf.length, maxRead - readCount);
                    int got = 0;
                    while (got < want) {
                        int ch = uart.pollRxByte();
                        if (ch < 0) {
                            break;
                        }
                        chunkBuf[got++] = (byte) ch;
                    }
                    if (got == 0) {
                        break;
                    }
                    try {
                        ram.writeBytes(a1 + (long) readCount, chunkBuf, 0, got);
                    } catch (TrapException e) {
                        setReturn(cpu, SBI_ERR_INVALID_ADDRESS, 0L);
                        return;
                    }
                    readCount += got;
                    if (got < want) {
                        break;
                    }
                }
            }
            setReturn(cpu, SBI_SUCCESS, readCount);
        } else if (fid == 2L) {
            // sbi_debug_console_write_byte(byte)
            if (uart != null) {
                uart.writeTxByte((int) (a0 & 0xFFL));
            }
            setReturn(cpu, SBI_SUCCESS, 0L);
        } else {
            setReturn(cpu, SBI_ERR_NOT_SUPPORTED, 0L);
        }
    }

    private static boolean isRangeWithin(long addr, long len, long base, long size) {
        if (len <= 0L || size <= 0L || Long.compareUnsigned(len, size) > 0) {
            return false;
        }
        if (Long.compareUnsigned(addr, base) < 0) {
            return false;
        }
        long offset = addr - base;
        return Long.compareUnsigned(offset, size - len) <= 0;
    }

    private static boolean isRangeWithinPFlash(MemoryBus bus, long addr, long len) {
        if (!(bus instanceof PhysicalBus)) {
            return false;
        }
        List<MmioDevice> devices = ((PhysicalBus) bus).getDevices();
        for (int i = 0; i < devices.size(); i++) {
            MmioDevice dev = devices.get(i);
            if (dev instanceof PFlashCfi01Device && isRangeWithin(addr, len, dev.getBaseAddress(), dev.getSize())) {
                return true;
            }
        }
        return false;
    }

    private static long readMachineCsr(RiscVCpu cpu, int csr) {
        try {
            return cpu.getCsrs()
                .read(csr, 0L);
        } catch (TrapException e) {
            return 0L;
        }
    }

    private static void setReturn(RiscVCpu cpu, long error, long value) {
        cpu.setReg(RiscVCpu.REG_A0, error);
        cpu.setReg(RiscVCpu.REG_A1, value);
    }
}
