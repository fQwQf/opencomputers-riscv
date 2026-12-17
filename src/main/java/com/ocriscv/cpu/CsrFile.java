package com.ocriscv.cpu;

import java.nio.LongBuffer;
import java.util.concurrent.atomic.AtomicLongFieldUpdater;

import net.minecraft.nbt.NBTTagCompound;

/**
 * Control and Status Registers (CSRs) for RV64GC (Machine, Supervisor, User, and FP CSRs).
 */
public final class CsrFile {

    public static final int PRIV_U = 0;
    public static final int PRIV_S = 1;
    public static final int PRIV_M = 3;

    // Unprivileged Floating-Point CSRs
    public static final int CSR_FFLAGS = 0x001;
    public static final int CSR_FRM = 0x002;
    public static final int CSR_FCSR = 0x003;

    // Unprivileged Vector CSRs (RVV 1.0)
    public static final int CSR_VSTART = 0x008;
    public static final int CSR_VXSAT = 0x009;
    public static final int CSR_VXRM = 0x00A;
    public static final int CSR_VCSR = 0x00F;

    // Supervisor Trap Setup
    public static final int CSR_SSTATUS = 0x100;
    public static final int CSR_SIE = 0x104;
    public static final int CSR_STVEC = 0x105;
    public static final int CSR_SCOUNTEREN = 0x106;
    public static final int CSR_SENVCFG = 0x10A;

    // Supervisor Trap Handling
    public static final int CSR_SSCRATCH = 0x140;
    public static final int CSR_SEPC = 0x141;
    public static final int CSR_SCAUSE = 0x142;
    public static final int CSR_STVAL = 0x143;
    public static final int CSR_SIP = 0x144;

    // Supervisor Protection and Translation
    public static final int CSR_SATP = 0x180;

    // Machine Trap Setup
    public static final int CSR_MSTATUS = 0x300;
    public static final int CSR_MISA = 0x301;
    public static final int CSR_MEDELEG = 0x302;
    public static final int CSR_MIDELEG = 0x303;
    public static final int CSR_MIE = 0x304;
    public static final int CSR_MTVEC = 0x305;
    public static final int CSR_MCOUNTEREN = 0x306;
    public static final int CSR_MENVCFG = 0x30A;
    public static final int CSR_MCOUNTINHIBIT = 0x320;

    // Machine Trap Handling
    public static final int CSR_MSCRATCH = 0x340;
    public static final int CSR_MEPC = 0x341;
    public static final int CSR_MCAUSE = 0x342;
    public static final int CSR_MTVAL = 0x343;
    public static final int CSR_MIP = 0x344;

    // Machine Memory Protection (WARL stubs)
    public static final int CSR_PMPCFG0 = 0x3A0;
    public static final int CSR_PMPCFG3 = 0x3A3;
    public static final int CSR_PMPADDR0 = 0x3B0;
    public static final int CSR_PMPADDR15 = 0x3BF;

    // Machine Counters / Timers
    public static final int CSR_MCYCLE = 0xB00;
    public static final int CSR_MINSTRET = 0xB02;

    // Unprivileged Counter Shadows & Vector Read-Only CSRs
    public static final int CSR_CYCLE = 0xC00;
    public static final int CSR_TIME = 0xC01;
    public static final int CSR_INSTRET = 0xC02;
    public static final int CSR_VL = 0xC20;
    public static final int CSR_VTYPE = 0xC21;
    public static final int CSR_VLENB = 0xC22;

    /** Default invalid vector type (vill = 1) per RVV 1.0 reset state. */
    public static final long VTYPE_VILL = 0x8000_0000_0000_0000L;

    // Machine Information Registers (read-only)
    public static final int CSR_MVENDORID = 0xF11;
    public static final int CSR_MARCHID = 0xF12;
    public static final int CSR_MIMPID = 0xF13;
    public static final int CSR_MHARTID = 0xF14;
    public static final int CSR_MCONFIGPTR = 0xF15;

    /** MXL = 2 (64-bit) | Extensions: A (0), C (2), I (8), M (12). */
    public static final long MISA_RV64IMAC = (2L << 62) | (1L << 0) | (1L << 2) | (1L << 8) | (1L << 12);

    /** MXL = 2 (64-bit) | Extensions: A (0), C (2), D (3), F (5), I (8), M (12), S (18), U (20). */
    public static final long MISA_RV64GC = (2L << 62) | (1L << 0)
        | (1L << 2)
        | (1L << 3)
        | (1L << 5)
        | (1L << 8)
        | (1L << 12)
        | (1L << 18)
        | (1L << 20);

    /** RV64GC + V (bit 21: Vector Extension 1.0). */
    public static final long MISA_RV64GCV = MISA_RV64GC | (1L << 21);

    // mstatus / sstatus bit definitions
    public static final long MSTATUS_SIE = 1L << 1;
    public static final long MSTATUS_MIE = 1L << 3;
    public static final long MSTATUS_SPIE = 1L << 5;
    public static final long MSTATUS_MPIE = 1L << 7;
    public static final long MSTATUS_SPP = 1L << 8;
    public static final int MSTATUS_VS_SHIFT = 9;
    public static final long MSTATUS_VS_MASK = 3L << 9;
    public static final long MSTATUS_VS_OFF = 0L;
    public static final long MSTATUS_VS_INITIAL = 1L << 9;
    public static final long MSTATUS_VS_CLEAN = 2L << 9;
    public static final long MSTATUS_VS_DIRTY = 3L << 9;
    public static final int MSTATUS_MPP_SHIFT = 11;
    public static final long MSTATUS_MPP_MASK = 3L << 11;
    public static final long MSTATUS_MPP_MACHINE = 3L << 11;
    public static final int MSTATUS_FS_SHIFT = 13;
    public static final long MSTATUS_FS_MASK = 3L << 13;
    public static final long MSTATUS_FS_OFF = 0L;
    public static final long MSTATUS_FS_INITIAL = 1L << 13;
    public static final long MSTATUS_FS_CLEAN = 2L << 13;
    public static final long MSTATUS_FS_DIRTY = 3L << 13;
    public static final long MSTATUS_MPRV = 1L << 17;
    public static final long MSTATUS_SUM = 1L << 18;
    public static final long MSTATUS_MXR = 1L << 19;
    public static final long MSTATUS_TVM = 1L << 20;
    public static final long MSTATUS_TW = 1L << 21;
    public static final long MSTATUS_TSR = 1L << 22;
    public static final long MSTATUS_UXL_64 = 2L << 32;
    public static final long MSTATUS_SXL_64 = 2L << 34;
    public static final long MSTATUS_SD = 1L << 63;

    private static final long MSTATUS_WRITE_MASK = MSTATUS_SIE | MSTATUS_MIE
        | MSTATUS_SPIE
        | MSTATUS_MPIE
        | MSTATUS_SPP
        | MSTATUS_VS_MASK
        | MSTATUS_MPP_MASK
        | MSTATUS_FS_MASK
        | MSTATUS_MPRV
        | MSTATUS_SUM
        | MSTATUS_MXR
        | MSTATUS_TVM
        | MSTATUS_TW
        | MSTATUS_TSR;

    private static final long SSTATUS_WRITE_MASK = MSTATUS_SIE | MSTATUS_SPIE
        | MSTATUS_SPP
        | MSTATUS_VS_MASK
        | MSTATUS_FS_MASK
        | MSTATUS_SUM
        | MSTATUS_MXR;

    private static final long SSTATUS_READ_MASK = SSTATUS_WRITE_MASK | MSTATUS_UXL_64 | MSTATUS_SD;

    private static final long DEFAULT_MSTATUS = MSTATUS_MPP_MACHINE | MSTATUS_FS_INITIAL
        | MSTATUS_UXL_64
        | MSTATUS_SXL_64;

    // Interrupt pending / enable bits (mip / mie / sip / sie / mideleg)
    public static final long MIP_SSIP = 1L << 1;
    public static final long MIP_MSIP = 1L << 3;
    public static final long MIP_STIP = 1L << 5;
    public static final long MIP_MTIP = 1L << 7;
    public static final long MIP_SEIP = 1L << 9;
    public static final long MIP_MEIP = 1L << 11;

    private static final long MIP_S_MASK = MIP_SSIP | MIP_STIP | MIP_SEIP;
    private static final long MIP_ALL_MASK = MIP_SSIP | MIP_MSIP | MIP_STIP | MIP_MTIP | MIP_SEIP | MIP_MEIP;

    /** Standard delegation when Host SBI emulates M-mode firmware for direct S-mode Linux boot. */
    private static final long HOST_SBI_MEDELEG = (1L << TrapException.CAUSE_INSN_MISALIGNED)
        | (1L << TrapException.CAUSE_INSN_ACCESS_FAULT)
        | (1L << TrapException.CAUSE_ILLEGAL_INSN)
        | (1L << TrapException.CAUSE_BREAKPOINT)
        | (1L << TrapException.CAUSE_LOAD_MISALIGNED)
        | (1L << TrapException.CAUSE_LOAD_ACCESS_FAULT)
        | (1L << TrapException.CAUSE_STORE_MISALIGNED)
        | (1L << TrapException.CAUSE_STORE_ACCESS_FAULT)
        | (1L << TrapException.CAUSE_ECALL_U)
        | (1L << TrapException.CAUSE_INSN_PAGE_FAULT)
        | (1L << TrapException.CAUSE_LOAD_PAGE_FAULT)
        | (1L << TrapException.CAUSE_STORE_PAGE_FAULT);

    private static final AtomicLongFieldUpdater<CsrFile> MIP_UPDATER = AtomicLongFieldUpdater
        .newUpdater(CsrFile.class, "mip");

    private int hartId;
    private long misa = MISA_RV64IMAC;
    private long mstatus = DEFAULT_MSTATUS;
    private long medeleg;
    private long mideleg;
    private long mie;
    private long mtvec;
    private long mcounteren;
    private long mscratch;
    private long mepc;
    private long mcause;
    private long mtval;
    private volatile long mip;
    private long mcycle;
    private long minstret;

    // Supervisor CSRs
    private long stvec;
    private long scounteren;
    private long sscratch;
    private long sepc;
    private long scause;
    private long stval;
    private long satp;

    // Floating-point control & status register (bits [7:5] = frm, bits [4:0] = fflags)
    private int fcsr;

    // RVV 1.0 vector CSRs
    private long vstart;
    private int vcsr;
    private long vl;
    private long vtype = VTYPE_VILL;

    /** Host-supplied wall/uptime clock (or CLINT mtime) returned by CSR_TIME. */
    private long timeValue;

    /** Live view over native rv64_cpu_t.jni_csrs (null in pure-Java mode). */
    private LongBuffer nativeView;

    public void attachNativeView(LongBuffer view) {
        if (view == null) {
            return;
        }
        view.put(NativeCpuBridge.CSR_IDX_MSTATUS, mstatus);
        view.put(NativeCpuBridge.CSR_IDX_MISA, misa);
        view.put(NativeCpuBridge.CSR_IDX_MEDELEG, medeleg);
        view.put(NativeCpuBridge.CSR_IDX_MIDELEG, mideleg);
        view.put(NativeCpuBridge.CSR_IDX_MIE, mie);
        view.put(NativeCpuBridge.CSR_IDX_MTVEC, mtvec);
        view.put(NativeCpuBridge.CSR_IDX_MCOUNTEREN, mcounteren);
        view.put(NativeCpuBridge.CSR_IDX_MSCRATCH, mscratch);
        view.put(NativeCpuBridge.CSR_IDX_MEPC, mepc);
        view.put(NativeCpuBridge.CSR_IDX_MCAUSE, mcause);
        view.put(NativeCpuBridge.CSR_IDX_MTVAL, mtval);
        view.put(NativeCpuBridge.CSR_IDX_MIP, mip);
        view.put(NativeCpuBridge.CSR_IDX_MCYCLE, mcycle);
        view.put(NativeCpuBridge.CSR_IDX_MINSTRET, minstret);
        view.put(NativeCpuBridge.CSR_IDX_STVEC, stvec);
        view.put(NativeCpuBridge.CSR_IDX_SCOUNTEREN, scounteren);
        view.put(NativeCpuBridge.CSR_IDX_SSCRATCH, sscratch);
        view.put(NativeCpuBridge.CSR_IDX_SEPC, sepc);
        view.put(NativeCpuBridge.CSR_IDX_SCAUSE, scause);
        view.put(NativeCpuBridge.CSR_IDX_STVAL, stval);
        view.put(NativeCpuBridge.CSR_IDX_SATP, satp);
        view.put(NativeCpuBridge.CSR_IDX_FCSR, fcsr & 0xFFL);
        view.put(NativeCpuBridge.CSR_IDX_TIME_VALUE, timeValue);
        view.put(NativeCpuBridge.CSR_IDX_VSTART, vstart);
        view.put(NativeCpuBridge.CSR_IDX_VCSR, vcsr & 0x7L);
        view.put(NativeCpuBridge.CSR_IDX_VL, vl);
        view.put(NativeCpuBridge.CSR_IDX_VTYPE, vtype);
        nativeView = view;
    }

    public void detachNativeView() {
        if (nativeView == null) {
            return;
        }
        this.mstatus = rawMstatus();
        this.misa = nativeView.get(NativeCpuBridge.CSR_IDX_MISA);
        this.medeleg = nativeView.get(NativeCpuBridge.CSR_IDX_MEDELEG) & ~(1L << TrapException.CAUSE_ECALL_M);
        this.mideleg = nativeView.get(NativeCpuBridge.CSR_IDX_MIDELEG) & MIP_S_MASK;
        this.mie = nativeView.get(NativeCpuBridge.CSR_IDX_MIE) & MIP_ALL_MASK;
        this.mtvec = nativeView.get(NativeCpuBridge.CSR_IDX_MTVEC) & ~2L;
        this.mcounteren = nativeView.get(NativeCpuBridge.CSR_IDX_MCOUNTEREN) & 0x7L;
        this.mscratch = nativeView.get(NativeCpuBridge.CSR_IDX_MSCRATCH);
        this.mepc = nativeView.get(NativeCpuBridge.CSR_IDX_MEPC) & ~1L;
        this.mcause = nativeView.get(NativeCpuBridge.CSR_IDX_MCAUSE);
        this.mtval = nativeView.get(NativeCpuBridge.CSR_IDX_MTVAL);
        this.mip = nativeView.get(NativeCpuBridge.CSR_IDX_MIP) & MIP_ALL_MASK;
        this.mcycle = nativeView.get(NativeCpuBridge.CSR_IDX_MCYCLE);
        this.minstret = nativeView.get(NativeCpuBridge.CSR_IDX_MINSTRET);
        this.stvec = nativeView.get(NativeCpuBridge.CSR_IDX_STVEC) & ~2L;
        this.scounteren = nativeView.get(NativeCpuBridge.CSR_IDX_SCOUNTEREN) & 0x7L;
        this.sscratch = nativeView.get(NativeCpuBridge.CSR_IDX_SSCRATCH);
        this.sepc = nativeView.get(NativeCpuBridge.CSR_IDX_SEPC) & ~1L;
        this.scause = nativeView.get(NativeCpuBridge.CSR_IDX_SCAUSE);
        this.stval = nativeView.get(NativeCpuBridge.CSR_IDX_STVAL);
        this.satp = nativeView.get(NativeCpuBridge.CSR_IDX_SATP);
        this.fcsr = (int) (nativeView.get(NativeCpuBridge.CSR_IDX_FCSR) & 0xFFL);
        this.timeValue = nativeView.get(NativeCpuBridge.CSR_IDX_TIME_VALUE);
        this.vstart = nativeView.get(NativeCpuBridge.CSR_IDX_VSTART) & 0xFFFFL;
        this.vcsr = (int) (nativeView.get(NativeCpuBridge.CSR_IDX_VCSR) & 0x7L);
        this.vl = nativeView.get(NativeCpuBridge.CSR_IDX_VL);
        this.vtype = nativeView.get(NativeCpuBridge.CSR_IDX_VTYPE);
        nativeView = null;
    }

    private long rawMstatus() {
        return nativeView != null ? nativeView.get(NativeCpuBridge.CSR_IDX_MSTATUS) : mstatus;
    }

    private void storeMstatusRaw(long value) {
        if (nativeView != null) {
            nativeView.put(NativeCpuBridge.CSR_IDX_MSTATUS, value);
        } else {
            this.mstatus = value;
        }
    }

    private long getState(int index, long fallback) {
        return nativeView != null ? nativeView.get(index) : fallback;
    }

    private void putState(int index, long value) {
        if (nativeView != null) {
            nativeView.put(index, value);
        }
    }

    public void setFromNative(long[] b) {
        long prevMpp = rawMstatus() & MSTATUS_MPP_MASK;
        long ms = b[NativeCpuBridge.CSR_IDX_MSTATUS];
        long next = (ms & MSTATUS_WRITE_MASK) | MSTATUS_UXL_64 | MSTATUS_SXL_64;
        if (((next & MSTATUS_MPP_MASK) >>> MSTATUS_MPP_SHIFT) == 2L) {
            next = (next & ~MSTATUS_MPP_MASK) | prevMpp;
        }
        if ((next & MSTATUS_FS_MASK) == MSTATUS_FS_DIRTY || (next & MSTATUS_VS_MASK) == MSTATUS_VS_DIRTY) {
            next |= MSTATUS_SD;
        }
        storeMstatusRaw(next);
        setMisa(b[NativeCpuBridge.CSR_IDX_MISA]);
        setMedeleg(b[NativeCpuBridge.CSR_IDX_MEDELEG]);
        setMideleg(b[NativeCpuBridge.CSR_IDX_MIDELEG]);
        setMie(b[NativeCpuBridge.CSR_IDX_MIE]);
        setMtvec(b[NativeCpuBridge.CSR_IDX_MTVEC]);
        setMcounteren(b[NativeCpuBridge.CSR_IDX_MCOUNTEREN]);
        setMscratch(b[NativeCpuBridge.CSR_IDX_MSCRATCH]);
        setMepc(b[NativeCpuBridge.CSR_IDX_MEPC]);
        setMcause(b[NativeCpuBridge.CSR_IDX_MCAUSE]);
        setMtval(b[NativeCpuBridge.CSR_IDX_MTVAL]);
        setMip(b[NativeCpuBridge.CSR_IDX_MIP]);
        setMcycle(b[NativeCpuBridge.CSR_IDX_MCYCLE]);
        setMinstret(b[NativeCpuBridge.CSR_IDX_MINSTRET]);
        setStvec(b[NativeCpuBridge.CSR_IDX_STVEC]);
        setScounteren(b[NativeCpuBridge.CSR_IDX_SCOUNTEREN]);
        setSscratch(b[NativeCpuBridge.CSR_IDX_SSCRATCH]);
        setSepc(b[NativeCpuBridge.CSR_IDX_SEPC]);
        setScause(b[NativeCpuBridge.CSR_IDX_SCAUSE]);
        setStval(b[NativeCpuBridge.CSR_IDX_STVAL]);
        setSatp(b[NativeCpuBridge.CSR_IDX_SATP]);
        setFcsrRaw((int) (b[NativeCpuBridge.CSR_IDX_FCSR] & 0xFFL));
        setTimeValue(b[NativeCpuBridge.CSR_IDX_TIME_VALUE]);
        setVstartRaw(b[NativeCpuBridge.CSR_IDX_VSTART]);
        setVcsrRaw((int) (b[NativeCpuBridge.CSR_IDX_VCSR] & 0x7L));
        setVl(b[NativeCpuBridge.CSR_IDX_VL]);
        setVtype(b[NativeCpuBridge.CSR_IDX_VTYPE]);
    }

    public void reset() {
        if (nativeView != null) {
            nativeView.put(NativeCpuBridge.CSR_IDX_MISA, MISA_RV64IMAC);
            nativeView.put(NativeCpuBridge.CSR_IDX_MSTATUS, DEFAULT_MSTATUS);
            nativeView.put(NativeCpuBridge.CSR_IDX_MEDELEG, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_MIDELEG, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_MIE, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_MTVEC, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_MCOUNTEREN, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_MSCRATCH, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_MEPC, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_MCAUSE, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_MTVAL, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_MIP, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_MCYCLE, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_MINSTRET, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_STVEC, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_SCOUNTEREN, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_SSCRATCH, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_SEPC, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_SCAUSE, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_STVAL, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_SATP, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_FCSR, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_VSTART, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_VCSR, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_VL, 0L);
            nativeView.put(NativeCpuBridge.CSR_IDX_VTYPE, VTYPE_VILL);
        } else {
            misa = MISA_RV64IMAC;
            mstatus = DEFAULT_MSTATUS;
            medeleg = 0L;
            mideleg = 0L;
            mie = 0L;
            mtvec = 0L;
            mcounteren = 0L;
            mscratch = 0L;
            mepc = 0L;
            mcause = 0L;
            mtval = 0L;
            mip = 0L;
            mcycle = 0L;
            minstret = 0L;
            stvec = 0L;
            scounteren = 0L;
            sscratch = 0L;
            sepc = 0L;
            scause = 0L;
            stval = 0L;
            satp = 0L;
            fcsr = 0;
            vstart = 0L;
            vcsr = 0;
            vl = 0L;
            vtype = VTYPE_VILL;
        }
    }

    public void configureHostSbiDelegation() {
        setMedeleg(HOST_SBI_MEDELEG);
        setMideleg(MIP_S_MASK);
        setMcounteren(0x7L);
    }

    public void incrementRetired() {
        setMcycle(getMcycle() + 1L);
        setMinstret(getMinstret() + 1L);
    }

    public void setTimeValue(long timeValue) {
        if (nativeView != null) {
            nativeView.put(NativeCpuBridge.CSR_IDX_TIME_VALUE, timeValue);
        } else {
            this.timeValue = timeValue;
        }
    }

    public long getTimeValue() {
        return getState(NativeCpuBridge.CSR_IDX_TIME_VALUE, timeValue);
    }

    public int getHartId() {
        return hartId;
    }

    public void setHartId(int hartId) {
        this.hartId = Math.max(0, hartId);
    }

    public long getMisa() {
        return getState(NativeCpuBridge.CSR_IDX_MISA, misa);
    }

    public void setMisa(long misa) {
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_MISA, misa); else this.misa = misa;
    }

    public long getMstatus() {
        long ms = rawMstatus();
        long next = (ms & MSTATUS_WRITE_MASK) | MSTATUS_UXL_64 | MSTATUS_SXL_64;
        if ((next & MSTATUS_FS_MASK) == MSTATUS_FS_DIRTY || (next & MSTATUS_VS_MASK) == MSTATUS_VS_DIRTY) {
            next |= MSTATUS_SD;
        }
        return next;
    }

    public void setMstatus(long value) {
        long prevMpp = rawMstatus() & MSTATUS_MPP_MASK;
        long next = (value & MSTATUS_WRITE_MASK) | MSTATUS_UXL_64 | MSTATUS_SXL_64;
        if (((next & MSTATUS_MPP_MASK) >>> MSTATUS_MPP_SHIFT) == 2L) {
            next = (next & ~MSTATUS_MPP_MASK) | prevMpp;
        }
        if ((next & MSTATUS_FS_MASK) == MSTATUS_FS_DIRTY || (next & MSTATUS_VS_MASK) == MSTATUS_VS_DIRTY) {
            next |= MSTATUS_SD;
        }
        storeMstatusRaw(next);
    }

    public boolean isFpEnabled() {
        return (getMstatus() & MSTATUS_FS_MASK) != MSTATUS_FS_OFF;
    }

    public void markFpDirty() {
        storeMstatusRaw((rawMstatus() & ~MSTATUS_FS_MASK) | MSTATUS_FS_DIRTY | MSTATUS_SD);
    }

    public boolean isVectorEnabled() {
        return (getMstatus() & MSTATUS_VS_MASK) != MSTATUS_VS_OFF;
    }

    public void markVectorDirty() {
        storeMstatusRaw((rawMstatus() & ~MSTATUS_VS_MASK) | MSTATUS_VS_DIRTY | MSTATUS_SD);
    }

    public long getMedeleg() {
        return getState(NativeCpuBridge.CSR_IDX_MEDELEG, medeleg) & ~(1L << TrapException.CAUSE_ECALL_M);
    }

    public void setMedeleg(long value) {
        long v = value & ~(1L << TrapException.CAUSE_ECALL_M);
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_MEDELEG, v); else this.medeleg = v;
    }

    public long getMideleg() {
        return getState(NativeCpuBridge.CSR_IDX_MIDELEG, mideleg) & MIP_S_MASK;
    }

    public void setMideleg(long value) {
        long v = value & MIP_S_MASK;
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_MIDELEG, v); else this.mideleg = v;
    }

    public long getMie() {
        return getState(NativeCpuBridge.CSR_IDX_MIE, mie) & MIP_ALL_MASK;
    }

    public void setMie(long value) {
        long v = value & MIP_ALL_MASK;
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_MIE, v); else this.mie = v;
    }

    public long getMip() {
        return getState(NativeCpuBridge.CSR_IDX_MIP, mip) & MIP_ALL_MASK;
    }

    public void setMip(long value) {
        long v = value & MIP_ALL_MASK;
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_MIP, v); else this.mip = v;
    }

    public void setMipBits(long mask) {
        long bits = mask & MIP_ALL_MASK;
        if (bits == 0L) {
            return;
        }
        if (nativeView != null) {
            synchronized (nativeView) {
                long cur = nativeView.get(NativeCpuBridge.CSR_IDX_MIP);
                nativeView.put(NativeCpuBridge.CSR_IDX_MIP, cur | bits);
            }
            return;
        }
        while (true) {
            long cur = this.mip;
            long next = cur | bits;
            if (next == cur || MIP_UPDATER.compareAndSet(this, cur, next)) {
                return;
            }
        }
    }

    public void clearMipBits(long mask) {
        long bits = mask & MIP_ALL_MASK;
        if (bits == 0L) {
            return;
        }
        if (nativeView != null) {
            synchronized (nativeView) {
                long cur = nativeView.get(NativeCpuBridge.CSR_IDX_MIP);
                nativeView.put(NativeCpuBridge.CSR_IDX_MIP, cur & ~bits);
            }
            return;
        }
        while (true) {
            long cur = this.mip;
            long next = cur & ~bits;
            if (next == cur || MIP_UPDATER.compareAndSet(this, cur, next)) {
                return;
            }
        }
    }

    public long getMtvec() {
        return getState(NativeCpuBridge.CSR_IDX_MTVEC, mtvec) & ~2L;
    }

    public void setMtvec(long value) {
        long v = value & ~2L;
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_MTVEC, v); else this.mtvec = v;
    }

    public long getMcounteren() {
        return getState(NativeCpuBridge.CSR_IDX_MCOUNTEREN, mcounteren) & 0x7L;
    }

    public void setMcounteren(long value) {
        long v = value & 0x7L;
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_MCOUNTEREN, v); else this.mcounteren = v;
    }

    public long getMscratch() {
        return getState(NativeCpuBridge.CSR_IDX_MSCRATCH, mscratch);
    }

    public void setMscratch(long value) {
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_MSCRATCH, value); else this.mscratch = value;
    }

    public long getMepc() {
        return getState(NativeCpuBridge.CSR_IDX_MEPC, mepc) & ~1L;
    }

    public void setMepc(long value) {
        long v = value & ~1L;
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_MEPC, v); else this.mepc = v;
    }

    public long getMcause() {
        return getState(NativeCpuBridge.CSR_IDX_MCAUSE, mcause);
    }

    public void setMcause(long value) {
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_MCAUSE, value); else this.mcause = value;
    }

    public long getMtval() {
        return getState(NativeCpuBridge.CSR_IDX_MTVAL, mtval);
    }

    public void setMtval(long value) {
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_MTVAL, value); else this.mtval = value;
    }

    public long getStvec() {
        return getState(NativeCpuBridge.CSR_IDX_STVEC, stvec) & ~2L;
    }

    public void setStvec(long value) {
        long v = value & ~2L;
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_STVEC, v); else this.stvec = v;
    }

    public long getScounteren() {
        return getState(NativeCpuBridge.CSR_IDX_SCOUNTEREN, scounteren) & 0x7L;
    }

    public void setScounteren(long value) {
        long v = value & 0x7L;
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_SCOUNTEREN, v); else this.scounteren = v;
    }

    public long getSscratch() {
        return getState(NativeCpuBridge.CSR_IDX_SSCRATCH, sscratch);
    }

    public void setSscratch(long value) {
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_SSCRATCH, value); else this.sscratch = value;
    }

    public long getSepc() {
        return getState(NativeCpuBridge.CSR_IDX_SEPC, sepc) & ~1L;
    }

    public void setSepc(long value) {
        long v = value & ~1L;
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_SEPC, v); else this.sepc = v;
    }

    public long getScause() {
        return getState(NativeCpuBridge.CSR_IDX_SCAUSE, scause);
    }

    public void setScause(long value) {
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_SCAUSE, value); else this.scause = value;
    }

    public long getStval() {
        return getState(NativeCpuBridge.CSR_IDX_STVAL, stval);
    }

    public void setStval(long value) {
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_STVAL, value); else this.stval = value;
    }

    public long getSatp() {
        return getState(NativeCpuBridge.CSR_IDX_SATP, satp);
    }

    public void setSatp(long value) {
        int mode = (int) ((value >>> 60) & 0xFL);
        long next;
        if (mode == Mmu.SATP_MODE_BARE) {
            next = value & 0x0FFF_FFFF_FFFFL;
        } else if (mode == Mmu.SATP_MODE_SV39) {
            next = (((long) mode) << 60) | (value & 0x0FFF_FFFF_FFFFL) | (value & 0x0FFF_F000_0000_0000L);
        } else {
            return;
        }
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_SATP, next); else this.satp = next;
    }

    public int getFflags() {
        return (int) (getFcsr() & 0x1F);
    }

    public void setFflags(int flags) {
        setFcsr((getFcsr() & ~0x1F) | (flags & 0x1F));
    }

    public void accrueFflags(int flags) {
        int masked = flags & 0x1F;
        if (masked != 0) {
            setFcsr(getFcsr() | masked);
        }
    }

    public int getFrm() {
        return (getFcsr() >>> 5) & 0x7;
    }

    public void setFrm(int frm) {
        setFcsr((getFcsr() & 0x1F) | ((frm & 0x7) << 5));
    }

    public int getFcsr() {
        return (int) (getState(NativeCpuBridge.CSR_IDX_FCSR, fcsr) & 0xFFL);
    }

    public void setFcsr(int value) {
        setFcsrRaw(value);
        markFpDirty();
    }

    public void setFcsrRaw(int value) {
        int v = value & 0xFF;
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_FCSR, v); else this.fcsr = v;
    }

    public long getVstart() {
        return getState(NativeCpuBridge.CSR_IDX_VSTART, vstart) & 0xFFFFL;
    }

    public void setVstart(long value) {
        setVstartRaw(value);
        markVectorDirty();
    }

    public void setVstartRaw(long value) {
        long v = value & 0xFFFFL;
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_VSTART, v); else this.vstart = v;
    }

    public int getVcsr() {
        return (int) (getState(NativeCpuBridge.CSR_IDX_VCSR, vcsr) & 0x7L);
    }

    public void setVcsr(int value) {
        setVcsrRaw(value);
        markVectorDirty();
    }

    public void setVcsrRaw(int value) {
        int v = value & 0x7;
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_VCSR, v); else this.vcsr = v;
    }

    public int getVxsat() {
        return getVcsr() & 0x1;
    }

    public void setVxsat(int value) {
        setVcsr((getVcsr() & ~0x1) | (value & 0x1));
    }

    public int getVxrm() {
        return (getVcsr() >>> 1) & 0x3;
    }

    public void setVxrm(int value) {
        setVcsr((getVcsr() & 0x1) | ((value & 0x3) << 1));
    }

    public long getVl() {
        return getState(NativeCpuBridge.CSR_IDX_VL, vl);
    }

    public void setVl(long value) {
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_VL, value); else this.vl = value;
    }

    public long getVtype() {
        return getState(NativeCpuBridge.CSR_IDX_VTYPE, vtype);
    }

    public void setVtype(long value) {
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_VTYPE, value); else this.vtype = value;
    }

    public long getMcycle() {
        return getState(NativeCpuBridge.CSR_IDX_MCYCLE, mcycle);
    }

    public void setMcycle(long value) {
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_MCYCLE, value); else this.mcycle = value;
    }

    public long getMinstret() {
        return getState(NativeCpuBridge.CSR_IDX_MINSTRET, minstret);
    }

    public void setMinstret(long value) {
        if (nativeView != null) nativeView.put(NativeCpuBridge.CSR_IDX_MINSTRET, value); else this.minstret = value;
    }

    public static boolean isReadOnly(int csr) {
        return ((csr >>> 10) & 0x3) == 0x3;
    }

    public long read(int csr, long pc) throws TrapException {
        return read(csr, pc, PRIV_M);
    }

    public void write(int csr, long value, long pc) throws TrapException {
        write(csr, value, pc, PRIV_M);
    }

    public long read(int csr, long pc, int priv) throws TrapException {
        checkPrivilege(csr, pc, priv);

        if ((csr >= CSR_PMPCFG0 && csr <= CSR_PMPCFG3) || (csr >= CSR_PMPADDR0 && csr <= CSR_PMPADDR15)) {
            return 0L;
        }

        switch (csr) {
            case CSR_FFLAGS:
                checkFpAccess(csr, pc);
                return getFcsr() & 0x1F;
            case CSR_FRM:
                checkFpAccess(csr, pc);
                return (getFcsr() >>> 5) & 0x7L;
            case CSR_FCSR:
                checkFpAccess(csr, pc);
                return getFcsr();

            case CSR_VSTART:
                checkVectorAccess(csr, pc);
                return getVstart();
            case CSR_VXSAT:
                checkVectorAccess(csr, pc);
                return getVxsat();
            case CSR_VXRM:
                checkVectorAccess(csr, pc);
                return getVxrm();
            case CSR_VCSR:
                checkVectorAccess(csr, pc);
                return getVcsr();
            case CSR_VL:
                checkVectorAccess(csr, pc);
                return getVl();
            case CSR_VTYPE:
                checkVectorAccess(csr, pc);
                return getVtype();
            case CSR_VLENB:
                checkVectorAccess(csr, pc);
                return VectorUnit.VLENB;

            case CSR_SSTATUS:
                return getMstatus() & SSTATUS_READ_MASK;
            case CSR_SIE:
                return getMie() & getMideleg();
            case CSR_STVEC:
                return getStvec();
            case CSR_SCOUNTEREN:
                return getScounteren();
            case CSR_SENVCFG:
                return 0L;
            case CSR_SSCRATCH:
                return getSscratch();
            case CSR_SEPC:
                return getSepc();
            case CSR_SCAUSE:
                return getScause();
            case CSR_STVAL:
                return getStval();
            case CSR_SIP:
                return getMip() & getMideleg();
            case CSR_SATP:
                if (priv == PRIV_S && (getMstatus() & MSTATUS_TVM) != 0L) {
                    throw new TrapException(
                        TrapException.CAUSE_ILLEGAL_INSN,
                        csr,
                        String.format("TVM traps SATP read in S-mode at pc=0x%016x", pc));
                }
                return getSatp();

            case CSR_MVENDORID:
                return 0L;
            case CSR_MARCHID:
                return 0x4F43_5256L;
            case CSR_MIMPID:
                return 0x0001_0000L;
            case CSR_MHARTID:
                return hartId & 0xFFFF_FFFFL;
            case CSR_MCONFIGPTR:
                return 0L;
            case CSR_MSTATUS:
                return getMstatus();
            case CSR_MISA:
                return getMisa();
            case CSR_MEDELEG:
                return getMedeleg();
            case CSR_MIDELEG:
                return getMideleg();
            case CSR_MIE:
                return getMie();
            case CSR_MTVEC:
                return getMtvec();
            case CSR_MCOUNTEREN:
                return getMcounteren();
            case CSR_MENVCFG:
            case CSR_MCOUNTINHIBIT:
                return 0L;
            case CSR_MSCRATCH:
                return getMscratch();
            case CSR_MEPC:
                return getMepc();
            case CSR_MCAUSE:
                return getMcause();
            case CSR_MTVAL:
                return getMtval();
            case CSR_MIP:
                return getMip();
            case CSR_MCYCLE:
                return getMcycle();
            case CSR_MINSTRET:
                return getMinstret();
            case CSR_CYCLE:
                checkCounterAccess(0, csr, pc, priv);
                return getMcycle();
            case CSR_TIME:
                checkCounterAccess(1, csr, pc, priv);
                return getTimeValue();
            case CSR_INSTRET:
                checkCounterAccess(2, csr, pc, priv);
                return getMinstret();
            default:
                throw new TrapException(
                    TrapException.CAUSE_ILLEGAL_INSN,
                    csr,
                    String.format("Read from unsupported CSR 0x%03x at pc=0x%016x", csr, pc));
        }
    }

    public void write(int csr, long value, long pc, int priv) throws TrapException {
        checkPrivilege(csr, pc, priv);
        if (isReadOnly(csr)) {
            throw new TrapException(
                TrapException.CAUSE_ILLEGAL_INSN,
                csr,
                String.format("Write to read-only CSR 0x%03x at pc=0x%016x", csr, pc));
        }

        if ((csr >= CSR_PMPCFG0 && csr <= CSR_PMPCFG3) || (csr >= CSR_PMPADDR0 && csr <= CSR_PMPADDR15)) {
            return;
        }

        switch (csr) {
            case CSR_FFLAGS:
                checkFpAccess(csr, pc);
                setFflags((int) value);
                break;
            case CSR_FRM:
                checkFpAccess(csr, pc);
                setFrm((int) value);
                break;
            case CSR_FCSR:
                checkFpAccess(csr, pc);
                setFcsr((int) value);
                break;

            case CSR_VSTART:
                checkVectorAccess(csr, pc);
                setVstart(value);
                break;
            case CSR_VXSAT:
                checkVectorAccess(csr, pc);
                setVxsat((int) value);
                break;
            case CSR_VXRM:
                checkVectorAccess(csr, pc);
                setVxrm((int) value);
                break;
            case CSR_VCSR:
                checkVectorAccess(csr, pc);
                setVcsr((int) value);
                break;

            case CSR_SSTATUS:
                setMstatus((getMstatus() & ~SSTATUS_WRITE_MASK) | (value & SSTATUS_WRITE_MASK));
                break;
            case CSR_SIE:
                setMie((getMie() & ~getMideleg()) | (value & getMideleg()));
                break;
            case CSR_STVEC:
                setStvec(value);
                break;
            case CSR_SCOUNTEREN:
                setScounteren(value);
                break;
            case CSR_SENVCFG:
                break;
            case CSR_SSCRATCH:
                setSscratch(value);
                break;
            case CSR_SEPC:
                setSepc(value);
                break;
            case CSR_SCAUSE:
                setScause(value);
                break;
            case CSR_STVAL:
                setStval(value);
                break;
            case CSR_SIP: {
                long writableMask = getMideleg() & MIP_SSIP;
                if (writableMask != 0L) {
                    long maskedVal = value & writableMask;
                    if (nativeView != null) {
                        synchronized (nativeView) {
                            long cur = nativeView.get(NativeCpuBridge.CSR_IDX_MIP);
                            nativeView.put(NativeCpuBridge.CSR_IDX_MIP, (cur & ~writableMask) | maskedVal);
                        }
                    } else {
                        while (true) {
                            long cur = this.mip;
                            long next = (cur & ~writableMask) | maskedVal;
                            if (next == cur || MIP_UPDATER.compareAndSet(this, cur, next)) {
                                break;
                            }
                        }
                    }
                }
                break;
            }
            case CSR_SATP:
                if (priv == PRIV_S && (getMstatus() & MSTATUS_TVM) != 0L) {
                    throw new TrapException(
                        TrapException.CAUSE_ILLEGAL_INSN,
                        csr,
                        String.format("TVM traps SATP write in S-mode at pc=0x%016x", pc));
                }
                setSatp(value);
                break;

            case CSR_MSTATUS:
                setMstatus(value);
                break;
            case CSR_MISA:
                break;
            case CSR_MEDELEG:
                setMedeleg(value);
                break;
            case CSR_MIDELEG:
                setMideleg(value);
                break;
            case CSR_MIE:
                setMie(value);
                break;
            case CSR_MTVEC:
                setMtvec(value);
                break;
            case CSR_MCOUNTEREN:
                setMcounteren(value);
                break;
            case CSR_MENVCFG:
            case CSR_MCOUNTINHIBIT:
                break;
            case CSR_MSCRATCH:
                setMscratch(value);
                break;
            case CSR_MEPC:
                setMepc(value);
                break;
            case CSR_MCAUSE:
                setMcause(value);
                break;
            case CSR_MTVAL:
                setMtval(value);
                break;
            case CSR_MIP:
                setMip(value);
                break;
            case CSR_MCYCLE:
                setMcycle(value);
                break;
            case CSR_MINSTRET:
                setMinstret(value);
                break;
            default:
                throw new TrapException(
                    TrapException.CAUSE_ILLEGAL_INSN,
                    csr,
                    String.format("Write to unsupported CSR 0x%03x at pc=0x%016x", csr, pc));
        }
    }

    private void checkPrivilege(int csr, long pc, int priv) throws TrapException {
        int requiredPriv = (csr >>> 8) & 0x3;
        if (priv < requiredPriv) {
            throw new TrapException(
                TrapException.CAUSE_ILLEGAL_INSN,
                csr,
                String.format(
                    "Insufficient privilege (%d < %d) for CSR 0x%03x at pc=0x%016x",
                    priv,
                    requiredPriv,
                    csr,
                    pc));
        }
    }

    private void checkFpAccess(int csr, long pc) throws TrapException {
        if (!isFpEnabled()) {
            throw new TrapException(
                TrapException.CAUSE_ILLEGAL_INSN,
                csr,
                String.format("FP CSR 0x%03x accessed with mstatus.FS=0 at pc=0x%016x", csr, pc));
        }
    }

    private void checkVectorAccess(int csr, long pc) throws TrapException {
        if (!isVectorEnabled()) {
            throw new TrapException(
                TrapException.CAUSE_ILLEGAL_INSN,
                csr,
                String.format("Vector CSR 0x%03x accessed with mstatus.VS=0 at pc=0x%016x", csr, pc));
        }
    }

    private void checkCounterAccess(int bit, int csr, long pc, int priv) throws TrapException {
        long mask = 1L << bit;
        long mcounter = getMcounteren();
        if (priv == PRIV_S && (mcounter & mask) == 0L) {
            throw new TrapException(
                TrapException.CAUSE_ILLEGAL_INSN,
                csr,
                String.format("Counter CSR 0x%03x disabled by mcounteren in S-mode at pc=0x%016x", csr, pc));
        }
        if (priv == PRIV_U && ((mcounter & mask) == 0L || (getScounteren() & mask) == 0L)) {
            throw new TrapException(
                TrapException.CAUSE_ILLEGAL_INSN,
                csr,
                String.format("Counter CSR 0x%03x disabled in U-mode at pc=0x%016x", csr, pc));
        }
    }

    public void save(NBTTagCompound nbt) {
        nbt.setLong("misa", getMisa());
        nbt.setLong("mstatus", getMstatus());
        nbt.setLong("medeleg", getMedeleg());
        nbt.setLong("mideleg", getMideleg());
        nbt.setLong("mie", getMie());
        nbt.setLong("mtvec", getMtvec());
        nbt.setLong("mcounteren", getMcounteren());
        nbt.setLong("mscratch", getMscratch());
        nbt.setLong("mepc", getMepc());
        nbt.setLong("mcause", getMcause());
        nbt.setLong("mtval", getMtval());
        nbt.setLong("mip", getMip());
        nbt.setLong("mcycle", getMcycle());
        nbt.setLong("minstret", getMinstret());
        nbt.setLong("stvec", getStvec());
        nbt.setLong("scounteren", getScounteren());
        nbt.setLong("sscratch", getSscratch());
        nbt.setLong("sepc", getSepc());
        nbt.setLong("scause", getScause());
        nbt.setLong("stval", getStval());
        nbt.setLong("satp", getSatp());
        nbt.setInteger("fcsr", getFcsr());
        nbt.setLong("vstart", getVstart());
        nbt.setInteger("vcsr", getVcsr());
        nbt.setLong("vl", getVl());
        nbt.setLong("vtype", getVtype());
        nbt.setLong("timeValue", getTimeValue());
        if (hartId != 0) {
            nbt.setInteger("hartId", hartId);
        }
    }

    public void load(NBTTagCompound nbt) {
        setMisa(nbt.hasKey("misa") ? nbt.getLong("misa") : MISA_RV64IMAC);
        if (nbt.hasKey("mstatus")) {
            setMstatus(nbt.getLong("mstatus"));
        } else {
            storeMstatusRaw(DEFAULT_MSTATUS);
        }
        setMedeleg(nbt.getLong("medeleg"));
        setMideleg(nbt.getLong("mideleg"));
        setMie(nbt.getLong("mie"));
        setMtvec(nbt.getLong("mtvec"));
        setMcounteren(nbt.getLong("mcounteren"));
        setMscratch(nbt.getLong("mscratch"));
        setMepc(nbt.getLong("mepc"));
        setMcause(nbt.getLong("mcause"));
        setMtval(nbt.getLong("mtval"));
        setMip(nbt.getLong("mip"));
        setMcycle(nbt.getLong("mcycle"));
        setMinstret(nbt.getLong("minstret"));
        setStvec(nbt.getLong("stvec"));
        setScounteren(nbt.getLong("scounteren"));
        setSscratch(nbt.getLong("sscratch"));
        setSepc(nbt.getLong("sepc"));
        setScause(nbt.getLong("scause"));
        setStval(nbt.getLong("stval"));
        setSatp(0L);
        if (nbt.hasKey("satp")) {
            setSatp(nbt.getLong("satp"));
        }
        setFcsrRaw(nbt.getInteger("fcsr") & 0xFF);
        setVstartRaw(nbt.getLong("vstart") & 0xFFFFL);
        setVcsrRaw(nbt.getInteger("vcsr") & 0x7);
        long loadedVl = nbt.getLong("vl");
        setVl((loadedVl < 0L || loadedVl > (long) VectorUnit.VLEN) ? (long) VectorUnit.VLEN : loadedVl);
        setVtype(nbt.hasKey("vtype") ? nbt.getLong("vtype") : VTYPE_VILL);
        setTimeValue(nbt.getLong("timeValue"));
        if (nbt.hasKey("hartId")) {
            hartId = Math.max(0, nbt.getInteger("hartId"));
        }
    }
}
