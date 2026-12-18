package com.ocriscv.platform;

import net.minecraft.nbt.NBTTagCompound;

/**
 * SiFive Test / Syscon poweroff &amp; reboot MMIO device compatible with QEMU {@code virt}.
 *
 * <p>
 * Writing {@code 0x5555} (or {@code 0x3333}) in the low 16 bits at offset 0 requests shutdown;
 * writing {@code 0x7777} requests reboot.
 */
public final class SysconDevice implements MmioDevice {

    public static final long BASE_ADDR = 0x0010_0000L;
    public static final long SIZE = 0x1000L;

    public static final int ACTION_NONE = 0;
    public static final int ACTION_SHUTDOWN = 1;
    public static final int ACTION_REBOOT = 2;

    public static final int FINISHER_FAIL = 0x3333;
    public static final int FINISHER_PASS = 0x5555;
    public static final int FINISHER_RESET = 0x7777;

    private static final String NBT_ACTION = "sysconAction";

    private volatile int requestedAction = ACTION_NONE;
    private final long nativeHandle = NativePlatformBridge.sysconCreate();

    private boolean useNative() {
        return nativeHandle != 0L;
    }

    @Override
    public long getBaseAddress() {
        return BASE_ADDR;
    }

    @Override
    public long getSize() {
        return SIZE;
    }

    public int getRequestedAction() {
        if (useNative()) {
            return NativePlatformBridge.sysconAction(nativeHandle);
        }
        return requestedAction;
    }

    public synchronized void clearRequestedAction() {
        if (useNative()) {
            NativePlatformBridge.sysconClear(nativeHandle);
        }
        requestedAction = ACTION_NONE;
    }

    private synchronized void handleCommand(int value) {
        int code = value & 0xFFFF;
        if (code == FINISHER_PASS || code == FINISHER_FAIL) {
            requestedAction = ACTION_SHUTDOWN;
        } else if (code == FINISHER_RESET) {
            requestedAction = ACTION_REBOOT;
        }
    }

    @Override
    public int read8(long offset) {
        return useNative() ? (int) (NativePlatformBridge.sysconRead(nativeHandle, offset, 1) & 0xFFL) : 0;
    }

    @Override
    public int read16(long offset) {
        return useNative() ? (int) (NativePlatformBridge.sysconRead(nativeHandle, offset, 2) & 0xFFFFL) : 0;
    }

    @Override
    public int read32(long offset) {
        return useNative() ? (int) NativePlatformBridge.sysconRead(nativeHandle, offset, 4) : 0;
    }

    @Override
    public long read64(long offset) {
        return useNative() ? NativePlatformBridge.sysconRead(nativeHandle, offset, 8) : 0L;
    }

    @Override
    public void write8(long offset, int value) {
        if (useNative()) {
            NativePlatformBridge.sysconWrite(nativeHandle, offset, 1, value & 0xFFL);
            return;
        }
        // Syscon commands are 16/32-bit writes.
    }

    @Override
    public void write16(long offset, int value) {
        if (useNative()) {
            NativePlatformBridge.sysconWrite(nativeHandle, offset, 2, value & 0xFFFFL);
            return;
        }
        if (offset == 0L) {
            handleCommand(value);
        }
    }

    @Override
    public void write32(long offset, int value) {
        if (useNative()) {
            NativePlatformBridge.sysconWrite(nativeHandle, offset, 4, value & 0xFFFFFFFFL);
            return;
        }
        if (offset == 0L) {
            handleCommand(value);
        }
    }

    @Override
    public void write64(long offset, long value) {
        if (useNative()) {
            NativePlatformBridge.sysconWrite(nativeHandle, offset, 8, value);
            return;
        }
        if (offset == 0L) {
            handleCommand((int) value);
        }
    }

    @Override
    public synchronized void reset() {
        if (useNative()) {
            NativePlatformBridge.sysconReset(nativeHandle);
        }
        requestedAction = ACTION_NONE;
    }

    @Override
    public synchronized void save(NBTTagCompound nbt) {
        nbt.setInteger(NBT_ACTION, getRequestedAction());
    }

    @Override
    public synchronized void load(NBTTagCompound nbt) {
        int action = nbt.getInteger(NBT_ACTION);
        requestedAction = action;
        if (useNative()) {
            NativePlatformBridge.sysconReset(nativeHandle);
            if (action == ACTION_SHUTDOWN) {
                NativePlatformBridge.sysconWrite(nativeHandle, 0L, 2, FINISHER_PASS);
            } else if (action == ACTION_REBOOT) {
                NativePlatformBridge.sysconWrite(nativeHandle, 0L, 2, FINISHER_RESET);
            }
        }
    }
}
