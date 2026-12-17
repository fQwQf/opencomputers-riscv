package com.ocriscv.platform;

import java.util.Arrays;

import net.minecraft.nbt.NBTTagCompound;

import com.ocriscv.cpu.CsrFile;
import com.ocriscv.cpu.NativeCpuBridge;
import com.ocriscv.cpu.NativeLoader;

/**
 * SiFive Platform-Level Interrupt Controller (PLIC) compatible with QEMU {@code virt} for 1..8
 * symmetric harts ({@code 2 * numHarts} contexts: context {@code 2*h} = hart {@code h} M-mode
 * {@code MEIP}, context {@code 2*h + 1} = hart {@code h} S-mode {@code SEIP}).
 *
 * <p>
 * When the native library is available, all PLIC register dispatch, priority/enable/threshold
 * arbitration, pending/claimed state and MMIO semantics run in the pure-C
 * {@code ocriscv_plic_t} core through {@link NativeCpuBridge}; this class is a thin Java/JNI
 * binding that only synchronizes MIP lines into attached {@link CsrFile}s and notifies
 * {@link HartWakeListener}s. A pure-Java implementation remains as a fallback on platforms
 * without the native library.
 *
 * <p>
 * Supports 63 external IRQ sources ({@code 1..63}, source 0 reserved; covers the PCIe INTx
 * lines {@code 32..35} of QEMU {@code virt}). Pending/enable registers span two 32-bit words per
 * context at {@code 0x002000 + ctx * 0x80}, and threshold/claim/complete sit at
 * {@code 0x200000 + ctx * 0x1000}.
 */
public final class PlicDevice implements MmioDevice {

    public static final long BASE_ADDR = 0x0C00_0000L;
    public static final long SIZE = 0x0400_0000L;

    public static final int NUM_SOURCES = 64;
    public static final int MAX_HARTS = 8;
    public static final int NUM_CONTEXTS = 2;
    public static final int CONTEXT_M = 0;
    public static final int CONTEXT_S = 1;

    public static final long PRIORITY_BASE = 0x0000_0000L;
    public static final long PENDING_OFFSET = 0x0000_1000L;
    public static final long PENDING_HI_OFFSET = 0x0000_1004L;
    public static final long ENABLE_BASE_OFFSET = 0x0000_2000L;
    public static final long ENABLE_CONTEXT_STRIDE = 0x0000_0080L;
    public static final long ENABLE_CTX0_OFFSET = 0x0000_2000L;
    public static final long ENABLE_CTX0_HI_OFFSET = 0x0000_2004L;
    public static final long ENABLE_CTX1_OFFSET = 0x0000_2080L;
    public static final long ENABLE_CTX1_HI_OFFSET = 0x0000_2084L;
    public static final long CONTEXT_BASE_OFFSET = 0x0020_0000L;
    public static final long CONTEXT_STRIDE = 0x0000_1000L;
    public static final long THRESHOLD_CTX0_OFFSET = 0x0020_0000L;
    public static final long CLAIM_CTX0_OFFSET = 0x0020_0004L;
    public static final long THRESHOLD_CTX1_OFFSET = 0x0020_1000L;
    public static final long CLAIM_CTX1_OFFSET = 0x0020_1004L;

    private static final String NBT_PRIORITIES = "plicPriorities";
    private static final String NBT_ENABLES = "plicEnables";
    private static final String NBT_THRESHOLDS = "plicThresholds";
    private static final String NBT_LEVELS = "plicLevels";
    private static final String NBT_PENDING = "plicPending";
    private static final String NBT_CLAIMED = "plicClaimed";
    private static final String NBT_ENABLES_HI = "plicEnablesHi";
    private static final String NBT_LEVELS_HI = "plicLevelsHi";
    private static final String NBT_PENDING_HI = "plicPendingHi";
    private static final String NBT_CLAIMED_HI = "plicClaimedHi";

    /** Optional callback notified whenever a hart's external interrupt lines change. */
    public interface HartWakeListener {

        void onHartIrq(int hartId, long setMipBits, long clearMipBits);
    }

    private final int numHarts;
    private final int numContexts;
    private final long nativeHandle;
    private final int[] priorities = new int[NUM_SOURCES];
    private final long[] enables;
    private final int[] thresholds;
    private final CsrFile[] attachedCsrs;
    private final boolean[] lastMeip;
    private final boolean[] lastSeip;

    private long irqLevels;
    private long irqPending;
    private long irqClaimed;
    private volatile long stateVersion = 1L;

    private volatile HartWakeListener wakeListener;

    public PlicDevice() {
        this(1);
    }

    public PlicDevice(int numHarts) {
        this.numHarts = Math.max(1, Math.min(MAX_HARTS, numHarts));
        this.numContexts = this.numHarts * 2;
        this.enables = new long[this.numContexts];
        this.thresholds = new int[this.numContexts];
        this.attachedCsrs = new CsrFile[this.numHarts];
        this.lastMeip = new boolean[this.numHarts];
        this.lastSeip = new boolean[this.numHarts];
        long handle = 0L;
        if (NativeLoader.isAvailable()) {
            try {
                handle = NativeCpuBridge.plicCreate(this.numHarts);
            } catch (UnsatisfiedLinkError | NullPointerException e) {
                handle = 0L;
            }
        }
        this.nativeHandle = handle;
    }

    private boolean useNative() {
        return nativeHandle != 0L;
    }

    @Override
    protected void finalize() throws Throwable {
        long h = nativeHandle;
        if (h != 0L) {
            try {
                NativeCpuBridge.plicDestroy(h);
            } catch (Throwable ignored) {
                // JVM shutdown or partially unloaded native library.
            }
        }
        super.finalize();
    }

    public int getNumHarts() {
        return numHarts;
    }

    public int getNumContexts() {
        return numContexts;
    }

    public void setHartWakeListener(HartWakeListener listener) {
        this.wakeListener = listener;
    }

    public long getStateVersion() {
        if (useNative()) {
            return NativeCpuBridge.plicStateVersion(nativeHandle);
        }
        return stateVersion;
    }

    @Override
    public long getBaseAddress() {
        return BASE_ADDR;
    }

    @Override
    public long getSize() {
        return SIZE;
    }

    public synchronized void attachCsrs(CsrFile csrs) {
        attachHartCsrs(0, csrs);
    }

    public synchronized void attachHartCsrs(int hartId, CsrFile csrs) {
        if (hartId < 0 || hartId >= numHarts) {
            return;
        }
        if (useNative()) {
            attachedCsrs[hartId] = csrs;
            NativeCpuBridge.plicNoteAttach(nativeHandle);
            if (csrs != null) {
                syncHartNativeLocked(hartId, false);
            }
            return;
        }
        attachedCsrs[hartId] = csrs;
        stateVersion++;
        if (csrs != null) {
            updateHartCsrsLocked(hartId, csrs, false);
        }
    }

    /**
     * Updates the level-triggered input state for IRQ source {@code irq} ({@code 1..63}).
     */
    public synchronized void setIrqLevel(int irq, boolean high) {
        if (irq < 1 || irq >= NUM_SOURCES) {
            return;
        }
        if (useNative()) {
            NativeCpuBridge.plicSetIrqLevel(nativeHandle, irq, high);
            syncAllNativeLocked(high);
            return;
        }
        long bit = 1L << irq;
        long oldLevels = irqLevels;
        long oldPending = irqPending;
        if (high) {
            irqLevels |= bit;
            if ((irqClaimed & bit) == 0L) {
                irqPending |= bit;
            }
        } else {
            irqLevels &= ~bit;
            irqPending &= ~bit;
        }
        if (irqLevels != oldLevels || irqPending != oldPending) {
            stateVersion++;
        }
        updateAllHartsLocked(high);
    }

    public synchronized boolean isIrqPending(int irq) {
        if (irq < 1 || irq >= NUM_SOURCES) {
            return false;
        }
        if (useNative()) {
            return NativeCpuBridge.plicIsIrqPending(nativeHandle, irq);
        }
        return (irqPending & (1L << irq)) != 0L;
    }

    public synchronized boolean hasPendingForContext(int ctx) {
        if (useNative()) {
            return NativeCpuBridge.plicHasPendingForContext(nativeHandle, ctx);
        }
        return findHighestPending(ctx) != 0;
    }

    /** Returns the current {@code MIP_MEIP | MIP_SEIP} mask pending for {@code hartId}. */
    public synchronized long getPendingMipBitsForHart(int hartId) {
        if (hartId < 0 || hartId >= numHarts) {
            return 0L;
        }
        if (useNative()) {
            return NativeCpuBridge.plicPendingMipBits(nativeHandle, hartId);
        }
        long bits = 0L;
        if (findHighestPending(hartId * 2) != 0) {
            bits |= CsrFile.MIP_MEIP;
        }
        if (findHighestPending(hartId * 2 + 1) != 0) {
            bits |= CsrFile.MIP_SEIP;
        }
        return bits;
    }

    private int findHighestPending(int ctx) {
        if (ctx < 0 || ctx >= numContexts) {
            return 0;
        }
        long eligible = irqPending & enables[ctx] & ~1L;
        if (eligible == 0L) {
            return 0;
        }
        int bestIrq = 0;
        int bestPri = thresholds[ctx];
        for (int irq = 1; irq < NUM_SOURCES; irq++) {
            if ((eligible & (1L << irq)) == 0L) {
                continue;
            }
            int prio = priorities[irq];
            if (prio != 0 && Integer.compareUnsigned(prio, bestPri) > 0) {
                bestPri = prio;
                bestIrq = irq;
            }
        }
        return bestIrq;
    }

    private int claim(int ctx) {
        int irq = findHighestPending(ctx);
        if (irq != 0) {
            long bit = 1L << irq;
            irqPending &= ~bit;
            irqClaimed |= bit;
            stateVersion++;
            updateAllHartsLocked(false);
        }
        return irq;
    }

    private void complete(int irq) {
        if (irq < 1 || irq >= NUM_SOURCES) {
            return;
        }
        long bit = 1L << irq;
        long oldClaimed = irqClaimed;
        long oldPending = irqPending;
        irqClaimed &= ~bit;
        boolean reasserted = (irqLevels & bit) != 0L;
        if (reasserted) {
            irqPending |= bit;
        }
        if (irqClaimed != oldClaimed || irqPending != oldPending) {
            stateVersion++;
        }
        updateAllHartsLocked(reasserted);
    }

    private void updateAllHartsLocked(boolean forceWakeIfPending) {
        for (int h = 0; h < numHarts; h++) {
            updateHartCsrsLocked(h, attachedCsrs[h], forceWakeIfPending);
        }
    }

    private void updateHartCsrsLocked(int hartId, CsrFile csrs, boolean forceWakeIfPending) {
        boolean meip = findHighestPending(hartId * 2) != 0;
        boolean seip = findHighestPending(hartId * 2 + 1) != 0;
        long setBits = (meip ? CsrFile.MIP_MEIP : 0L) | (seip ? CsrFile.MIP_SEIP : 0L);
        long clearBits = (meip ? 0L : CsrFile.MIP_MEIP) | (seip ? 0L : CsrFile.MIP_SEIP);
        if (csrs != null) {
            if (setBits != 0L) {
                csrs.setMipBits(setBits);
            }
            if (clearBits != 0L) {
                csrs.clearMipBits(clearBits);
            }
        }
        notifyHartIfNeeded(hartId, meip, seip, setBits, clearBits, forceWakeIfPending);
    }

    private void syncAllNativeLocked(boolean forceWakeIfPending) {
        for (int h = 0; h < numHarts; h++) {
            syncHartNativeLocked(h, forceWakeIfPending);
        }
    }

    private void syncHartNativeLocked(int hartId, boolean forceWakeIfPending) {
        boolean meip = NativeCpuBridge.plicHasPendingForContext(nativeHandle, hartId * 2);
        boolean seip = NativeCpuBridge.plicHasPendingForContext(nativeHandle, hartId * 2 + 1);
        long setBits = (meip ? CsrFile.MIP_MEIP : 0L) | (seip ? CsrFile.MIP_SEIP : 0L);
        long clearBits = (meip ? 0L : CsrFile.MIP_MEIP) | (seip ? 0L : CsrFile.MIP_SEIP);
        CsrFile csrs = attachedCsrs[hartId];
        if (csrs != null) {
            if (setBits != 0L) {
                csrs.setMipBits(setBits);
            }
            if (clearBits != 0L) {
                csrs.clearMipBits(clearBits);
            }
        }
        notifyHartIfNeeded(hartId, meip, seip, setBits, clearBits, forceWakeIfPending);
    }

    private void notifyHartIfNeeded(int hartId, boolean meip, boolean seip, long setBits,
        long clearBits, boolean forceWakeIfPending) {
        boolean changed = (meip != lastMeip[hartId]) || (seip != lastSeip[hartId]);
        lastMeip[hartId] = meip;
        lastSeip[hartId] = seip;
        HartWakeListener listener = this.wakeListener;
        if (listener != null && (changed || (forceWakeIfPending && setBits != 0L))) {
            listener.onHartIrq(hartId, setBits, clearBits);
        }
    }

    /**
     * Synchronizes {@code MIP_MEIP} (context 0) and {@code MIP_SEIP} (context 1) into {@code csrs}.
     */
    public synchronized void updateCsrs(CsrFile csrs) {
        updateHartCsrs(0, csrs);
    }

    /**
     * Synchronizes {@code MIP_MEIP} (context {@code 2*hartId}) and {@code MIP_SEIP}
     * (context {@code 2*hartId + 1}) into {@code csrs}.
     */
    public synchronized void updateHartCsrs(int hartId, CsrFile csrs) {
        if (hartId < 0 || hartId >= numHarts || csrs == null) {
            return;
        }
        attachedCsrs[hartId] = csrs;
        if (useNative()) {
            syncHartNativeLocked(hartId, false);
            return;
        }
        updateHartCsrsLocked(hartId, csrs, false);
    }

    private boolean isContextClaimOffset(long offset) {
        if (offset < CONTEXT_BASE_OFFSET ||
            offset >= CONTEXT_BASE_OFFSET + (long) numContexts * CONTEXT_STRIDE) {
            return false;
        }
        long rel = offset - CONTEXT_BASE_OFFSET;
        return (rel % CONTEXT_STRIDE) == 4L;
    }

    @Override
    public synchronized int read8(long offset) {
        if (useNative()) {
            long aligned = offset & ~3L;
            int word = NativeCpuBridge.plicRead32(nativeHandle, aligned);
            if (word != 0 && isContextClaimOffset(aligned)) {
                syncAllNativeLocked(false);
            }
            int shift = (int) ((offset & 3L) * 8L);
            return (word >>> shift) & 0xFF;
        }
        int word = read32(offset & ~3L);
        int shift = (int) ((offset & 3L) * 8L);
        return (word >>> shift) & 0xFF;
    }

    @Override
    public synchronized int read16(long offset) {
        if (useNative()) {
            long aligned = offset & ~3L;
            int word = NativeCpuBridge.plicRead32(nativeHandle, aligned);
            if (word != 0 && isContextClaimOffset(aligned)) {
                syncAllNativeLocked(false);
            }
            int shift = (int) ((offset & 2L) * 8L);
            return (word >>> shift) & 0xFFFF;
        }
        int word = read32(offset & ~3L);
        int shift = (int) ((offset & 2L) * 8L);
        return (word >>> shift) & 0xFFFF;
    }

    @Override
    public synchronized int read32(long offset) {
        if (useNative()) {
            int v = NativeCpuBridge.plicRead32(nativeHandle, offset);
            if (v != 0 && isContextClaimOffset(offset)) {
                syncAllNativeLocked(false);
            }
            return v;
        }
        if (offset >= PRIORITY_BASE && offset < PRIORITY_BASE + (long) NUM_SOURCES * 4L && (offset & 3L) == 0L) {
            int irq = (int) (offset >>> 2);
            return irq == 0 ? 0 : priorities[irq];
        }
        if (offset == PENDING_OFFSET) {
            return (int) (irqPending & ~1L);
        }
        if (offset == PENDING_HI_OFFSET) {
            return (int) (irqPending >>> 32);
        }
        if (offset >= ENABLE_BASE_OFFSET && offset < ENABLE_BASE_OFFSET + (long) numContexts * ENABLE_CONTEXT_STRIDE) {
            long rel = offset - ENABLE_BASE_OFFSET;
            int ctx = (int) (rel / ENABLE_CONTEXT_STRIDE);
            long sub = rel % ENABLE_CONTEXT_STRIDE;
            if (sub == 0L) {
                return (int) (enables[ctx] & ~1L);
            }
            if (sub == 4L) {
                return (int) (enables[ctx] >>> 32);
            }
            return 0;
        }
        if (offset >= CONTEXT_BASE_OFFSET && offset < CONTEXT_BASE_OFFSET + (long) numContexts * CONTEXT_STRIDE) {
            long rel = offset - CONTEXT_BASE_OFFSET;
            int ctx = (int) (rel / CONTEXT_STRIDE);
            long sub = rel % CONTEXT_STRIDE;
            if (sub == 0L) {
                return thresholds[ctx];
            }
            if (sub == 4L) {
                return claim(ctx);
            }
            return 0;
        }
        return 0;
    }

    @Override
    public synchronized long read64(long offset) {
        if (useNative()) {
            long lo = read32(offset) & 0xFFFF_FFFFL;
            long hi = read32(offset + 4L) & 0xFFFF_FFFFL;
            return lo | (hi << 32);
        }
        long lo = read32(offset) & 0xFFFF_FFFFL;
        long hi = read32(offset + 4L) & 0xFFFF_FFFFL;
        return lo | (hi << 32);
    }

    @Override
    public synchronized void write8(long offset, int value) {
        long aligned = offset & ~3L;
        int shift = (int) ((offset & 3L) * 8L);
        int mask = ~(0xFF << shift);
        int merged = (read32(aligned) & mask) | ((value & 0xFF) << shift);
        write32(aligned, merged);
    }

    @Override
    public synchronized void write16(long offset, int value) {
        long aligned = offset & ~3L;
        int shift = (int) ((offset & 2L) * 8L);
        int mask = ~(0xFFFF << shift);
        int merged = (read32(aligned) & mask) | ((value & 0xFFFF) << shift);
        write32(aligned, merged);
    }

    @Override
    public synchronized void write32(long offset, int value) {
        if (useNative()) {
            NativeCpuBridge.plicWrite32(nativeHandle, offset, value);
            if (offset < (long) NUM_SOURCES * 4L && (offset & 3L) == 0L) {
                int irq = (int) (offset >>> 2);
                if (irq > 0) {
                    syncAllNativeLocked(false);
                }
                return;
            }
            if (offset >= ENABLE_BASE_OFFSET &&
                offset < ENABLE_BASE_OFFSET + (long) numContexts * ENABLE_CONTEXT_STRIDE) {
                long rel = offset - ENABLE_BASE_OFFSET;
                int ctx = (int) (rel / ENABLE_CONTEXT_STRIDE);
                long sub = rel % ENABLE_CONTEXT_STRIDE;
                if (sub == 0L || sub == 4L) {
                    syncHartNativeLocked(ctx >>> 1, false);
                }
                return;
            }
            if (offset >= CONTEXT_BASE_OFFSET &&
                offset < CONTEXT_BASE_OFFSET + (long) numContexts * CONTEXT_STRIDE) {
                long rel = offset - CONTEXT_BASE_OFFSET;
                int ctx = (int) (rel / CONTEXT_STRIDE);
                long sub = rel % CONTEXT_STRIDE;
                if (sub == 0L) {
                    syncHartNativeLocked(ctx >>> 1, false);
                } else if (sub == 4L && value >= 1 && value < NUM_SOURCES) {
                    boolean forceWake = NativeCpuBridge.plicIsIrqLevel(nativeHandle, value);
                    syncAllNativeLocked(forceWake);
                }
            }
            return;
        }
        if (offset >= PRIORITY_BASE && offset < PRIORITY_BASE + (long) NUM_SOURCES * 4L && (offset & 3L) == 0L) {
            int irq = (int) (offset >>> 2);
            if (irq > 0) {
                if (priorities[irq] != value) {
                    priorities[irq] = value;
                    stateVersion++;
                }
                updateAllHartsLocked(false);
            }
            return;
        }
        if (offset >= ENABLE_BASE_OFFSET && offset < ENABLE_BASE_OFFSET + (long) numContexts * ENABLE_CONTEXT_STRIDE) {
            long rel = offset - ENABLE_BASE_OFFSET;
            int ctx = (int) (rel / ENABLE_CONTEXT_STRIDE);
            long sub = rel % ENABLE_CONTEXT_STRIDE;
            if (sub == 0L || sub == 4L) {
                long word = value & 0xFFFF_FFFFL;
                long oldEnable = enables[ctx];
                if (sub == 4L) {
                    enables[ctx] = (oldEnable & 0x0000_0000_FFFF_FFFFL) | (word << 32);
                } else {
                    enables[ctx] = (oldEnable & 0xFFFF_FFFF_0000_0000L) | (word & ~1L);
                }
                if (enables[ctx] != oldEnable) {
                    stateVersion++;
                }
                int hartId = ctx >>> 1;
                updateHartCsrsLocked(hartId, attachedCsrs[hartId], false);
            }
            return;
        }
        if (offset >= CONTEXT_BASE_OFFSET && offset < CONTEXT_BASE_OFFSET + (long) numContexts * CONTEXT_STRIDE) {
            long rel = offset - CONTEXT_BASE_OFFSET;
            int ctx = (int) (rel / CONTEXT_STRIDE);
            long sub = rel % CONTEXT_STRIDE;
            if (sub == 0L) {
                if (thresholds[ctx] != value) {
                    thresholds[ctx] = value;
                    stateVersion++;
                }
                int hartId = ctx >>> 1;
                updateHartCsrsLocked(hartId, attachedCsrs[hartId], false);
            } else if (sub == 4L) {
                complete(value);
            }
        }
    }

    @Override
    public synchronized void write64(long offset, long value) {
        if (useNative()) {
            write32(offset, (int) value);
            write32(offset + 4L, (int) (value >>> 32));
            return;
        }
        write32(offset, (int) value);
        write32(offset + 4L, (int) (value >>> 32));
    }

    @Override
    public synchronized void reset() {
        if (useNative()) {
            NativeCpuBridge.plicReset(nativeHandle);
            Arrays.fill(lastMeip, false);
            Arrays.fill(lastSeip, false);
            for (int h = 0; h < numHarts; h++) {
                if (attachedCsrs[h] != null) {
                    attachedCsrs[h].clearMipBits(CsrFile.MIP_MEIP | CsrFile.MIP_SEIP);
                }
            }
            return;
        }
        Arrays.fill(priorities, 0);
        Arrays.fill(enables, 0L);
        Arrays.fill(thresholds, 0);
        Arrays.fill(lastMeip, false);
        Arrays.fill(lastSeip, false);
        irqLevels = 0L;
        irqPending = 0L;
        irqClaimed = 0L;
        for (int h = 0; h < numHarts; h++) {
            if (attachedCsrs[h] != null) {
                attachedCsrs[h].clearMipBits(CsrFile.MIP_MEIP | CsrFile.MIP_SEIP);
            }
        }
        stateVersion++;
    }

    @Override
    public synchronized void save(NBTTagCompound nbt) {
        if (useNative()) {
            int[] pri = new int[NUM_SOURCES];
            int[] enLo = new int[numContexts];
            int[] enHi = new int[numContexts];
            int[] th = new int[numContexts];
            long[] irq = new long[3];
            NativeCpuBridge.plicExportState(nativeHandle, pri, enLo, enHi, th, irq);
            nbt.setIntArray(NBT_PRIORITIES, pri);
            nbt.setIntArray(NBT_ENABLES, enLo);
            nbt.setIntArray(NBT_ENABLES_HI, enHi);
            nbt.setIntArray(NBT_THRESHOLDS, th);
            nbt.setInteger(NBT_LEVELS, (int) irq[0]);
            nbt.setInteger(NBT_PENDING, (int) irq[1]);
            nbt.setInteger(NBT_CLAIMED, (int) irq[2]);
            nbt.setInteger(NBT_LEVELS_HI, (int) (irq[0] >>> 32));
            nbt.setInteger(NBT_PENDING_HI, (int) (irq[1] >>> 32));
            nbt.setInteger(NBT_CLAIMED_HI, (int) (irq[2] >>> 32));
            return;
        }
        nbt.setIntArray(NBT_PRIORITIES, Arrays.copyOf(priorities, priorities.length));
        int[] enLo = new int[numContexts];
        int[] enHi = new int[numContexts];
        for (int i = 0; i < numContexts; i++) {
            enLo[i] = (int) enables[i];
            enHi[i] = (int) (enables[i] >>> 32);
        }
        // Low words keep the pre-0.19 (31-source) NBT layout so older builds can still read the snapshot.
        nbt.setIntArray(NBT_ENABLES, enLo);
        nbt.setIntArray(NBT_ENABLES_HI, enHi);
        nbt.setIntArray(NBT_THRESHOLDS, Arrays.copyOf(thresholds, thresholds.length));
        nbt.setInteger(NBT_LEVELS, (int) irqLevels);
        nbt.setInteger(NBT_PENDING, (int) irqPending);
        nbt.setInteger(NBT_CLAIMED, (int) irqClaimed);
        nbt.setInteger(NBT_LEVELS_HI, (int) (irqLevels >>> 32));
        nbt.setInteger(NBT_PENDING_HI, (int) (irqPending >>> 32));
        nbt.setInteger(NBT_CLAIMED_HI, (int) (irqClaimed >>> 32));
    }

    @Override
    public synchronized void load(NBTTagCompound nbt) {
        if (useNative()) {
            int[] pri = new int[NUM_SOURCES];
            int[] savedPrios = nbt.getIntArray(NBT_PRIORITIES);
            if (savedPrios != null) {
                System.arraycopy(savedPrios, 0, pri, 0, Math.min(savedPrios.length, pri.length));
                pri[0] = 0;
            }
            int[] enLo = new int[numContexts];
            int[] enHi = new int[numContexts];
            int[] savedEnables = nbt.getIntArray(NBT_ENABLES);
            int[] savedEnablesHi = nbt.getIntArray(NBT_ENABLES_HI);
            if (savedEnables != null) {
                for (int i = 0; i < Math.min(savedEnables.length, numContexts); i++) {
                    enLo[i] = savedEnables[i];
                }
            }
            if (savedEnablesHi != null) {
                for (int i = 0; i < Math.min(savedEnablesHi.length, numContexts); i++) {
                    enHi[i] = savedEnablesHi[i];
                }
            }
            int[] th = new int[numContexts];
            int[] savedThresholds = nbt.getIntArray(NBT_THRESHOLDS);
            if (savedThresholds != null) {
                System.arraycopy(savedThresholds, 0, th, 0, Math.min(savedThresholds.length, th.length));
            }
            long levels = combineWords(nbt.getInteger(NBT_LEVELS), nbt.getInteger(NBT_LEVELS_HI));
            long pending = combineWords(nbt.getInteger(NBT_PENDING), nbt.getInteger(NBT_PENDING_HI));
            long claimed = combineWords(nbt.getInteger(NBT_CLAIMED), nbt.getInteger(NBT_CLAIMED_HI));
            NativeCpuBridge.plicImportState(nativeHandle, pri, enLo, enHi, th, levels, pending, claimed);
            Arrays.fill(lastMeip, false);
            Arrays.fill(lastSeip, false);
            syncAllNativeLocked(false);
            return;
        }
        Arrays.fill(priorities, 0);
        int[] savedPrios = nbt.getIntArray(NBT_PRIORITIES);
        if (savedPrios != null) {
            System.arraycopy(savedPrios, 0, priorities, 0, Math.min(savedPrios.length, priorities.length));
            priorities[0] = 0;
        }
        Arrays.fill(enables, 0L);
        int[] savedEnables = nbt.getIntArray(NBT_ENABLES);
        int[] savedEnablesHi = nbt.getIntArray(NBT_ENABLES_HI);
        if (savedEnables != null) {
            for (int i = 0; i < Math.min(savedEnables.length, enables.length); i++) {
                enables[i] = savedEnables[i] & 0xFFFF_FFFFL & ~1L;
            }
        }
        if (savedEnablesHi != null) {
            for (int i = 0; i < Math.min(savedEnablesHi.length, enables.length); i++) {
                enables[i] |= (savedEnablesHi[i] & 0xFFFF_FFFFL) << 32;
            }
        }
        Arrays.fill(thresholds, 0);
        int[] savedThresholds = nbt.getIntArray(NBT_THRESHOLDS);
        if (savedThresholds != null) {
            System.arraycopy(savedThresholds, 0, thresholds, 0, Math.min(savedThresholds.length, thresholds.length));
        }
        Arrays.fill(lastMeip, false);
        Arrays.fill(lastSeip, false);
        irqLevels = combineWords(nbt.getInteger(NBT_LEVELS), nbt.getInteger(NBT_LEVELS_HI));
        irqPending = combineWords(nbt.getInteger(NBT_PENDING), nbt.getInteger(NBT_PENDING_HI));
        irqClaimed = combineWords(nbt.getInteger(NBT_CLAIMED), nbt.getInteger(NBT_CLAIMED_HI));
        stateVersion++;
        updateAllHartsLocked(false);
    }

    private static long combineWords(int lo, int hi) {
        return ((lo & 0xFFFF_FFFFL) | ((hi & 0xFFFF_FFFFL) << 32)) & ~1L;
    }
}
