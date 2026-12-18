package com.ocriscv.platform;

import com.ocriscv.OcRiscVConfig;
import com.ocriscv.cpu.NativeLoader;

/**
 * JNI bridge exposing the pure-C platform/host-service core (libocriscv) to the Java mod.
 * All methods degrade safely to 0/null/false when the native library is unavailable so Java
 * callers can keep their portable fallback paths.
 */
public final class NativePlatformBridge {

    public static final int DISK_FORMAT_UNKNOWN = 0;
    public static final int DISK_FORMAT_RAW = 1;
    public static final int DISK_FORMAT_GZIP = 2;
    public static final int DISK_FORMAT_SVHD = 3;
    public static final int DISK_FORMAT_QCOW2 = 4;
    public static final int DISK_FORMAT_VHD = 5;
    public static final int DISK_FORMAT_VHDX = 6;
    public static final int DISK_FORMAT_VMDK = 7;
    public static final int DISK_FORMAT_VDI = 8;

    private static volatile boolean probed;
    private static volatile boolean available;

    private NativePlatformBridge() {}

    public static boolean isAvailable() {
        if (!OcRiscVConfig.enableNativeAccelerator) {
            return false;
        }
        if (!probed) {
            synchronized (NativePlatformBridge.class) {
                if (!probed) {
                    boolean ok = false;
                    try {
                        ok = NativeLoader.isAvailable() && nativeVersion() >= 1;
                    } catch (Throwable ignored) {
                        ok = false;
                    }
                    available = ok;
                    probed = true;
                }
            }
        }
        return available;
    }

    public static long sysconCreate() {
        if (!isAvailable()) return 0L;
        try { return nativeSysconCreate(); } catch (Throwable t) { return 0L; }
    }
    public static void sysconDestroy(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeSysconDestroy(handle); } catch (Throwable ignored) {}
    }
    public static long sysconRead(long handle, long offset, int width) {
        if (handle == 0L || !isAvailable()) return 0L;
        try { return nativeSysconRead(handle, offset, width); } catch (Throwable t) { return 0L; }
    }
    public static void sysconWrite(long handle, long offset, int width, long value) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeSysconWrite(handle, offset, width, value); } catch (Throwable ignored) {}
    }
    public static void sysconReset(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeSysconReset(handle); } catch (Throwable ignored) {}
    }
    public static int sysconAction(long handle) {
        if (handle == 0L || !isAvailable()) return 0;
        try { return nativeSysconAction(handle); } catch (Throwable t) { return 0; }
    }
    public static void sysconClear(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeSysconClear(handle); } catch (Throwable ignored) {}
    }


    public static long[] gptAutoHealBackend(Object backend, long diskBytes, boolean readOnly) {
        if (!isAvailable() || backend == null || diskBytes < 0L) return null;
        try {
            return nativeGptAutoHealBackend(backend, diskBytes, readOnly);
        } catch (Throwable t) {
            return null;
        }
    }

    public static long pflashCreate(long baseAddr, int sizeBytes, boolean readOnly, int initialFill) {
        if (!isAvailable()) return 0L;
        try { return nativePflashCreate(baseAddr, sizeBytes, readOnly, initialFill); } catch (Throwable t) { return 0L; }
    }
    public static void pflashDestroy(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativePflashDestroy(handle); } catch (Throwable ignored) {}
    }
    public static long pflashRead(long handle, long offset, int width) {
        if (handle == 0L || !isAvailable()) return 0L;
        try { return nativePflashRead(handle, offset, width); } catch (Throwable t) { return 0L; }
    }
    public static void pflashWrite(long handle, long offset, int width, long value, Object listener) {
        if (handle == 0L || !isAvailable()) return;
        try { nativePflashWrite(handle, offset, width, value, listener); } catch (Throwable ignored) {}
    }
    public static void pflashReset(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativePflashReset(handle); } catch (Throwable ignored) {}
    }
    public static boolean pflashIsArrayMode(long handle) {
        if (handle == 0L || !isAvailable()) return true;
        try { return nativePflashIsArrayMode(handle); } catch (Throwable t) { return true; }
    }
    public static int pflashCfiMode(long handle) {
        if (handle == 0L || !isAvailable()) return 0;
        try { return nativePflashCfiMode(handle); } catch (Throwable t) { return 0; }
    }
    public static int pflashStatusRegister(long handle) {
        if (handle == 0L || !isAvailable()) return 0;
        try { return nativePflashStatusRegister(handle); } catch (Throwable t) { return 0; }
    }
    public static boolean pflashIsDirty(long handle) {
        if (handle == 0L || !isAvailable()) return false;
        try { return nativePflashIsDirty(handle); } catch (Throwable t) { return false; }
    }
    public static long pflashLastDirtyNanos(long handle) {
        if (handle == 0L || !isAvailable()) return 0L;
        try { return nativePflashLastDirtyNanos(handle); } catch (Throwable t) { return 0L; }
    }
    public static long pflashDirtyGeneration(long handle) {
        if (handle == 0L || !isAvailable()) return 0L;
        try { return nativePflashDirtyGeneration(handle); } catch (Throwable t) { return 0L; }
    }
    public static void pflashClearDirty(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativePflashClearDirty(handle); } catch (Throwable ignored) {}
    }
    public static boolean pflashClearDirtyIfGenerationMatches(long handle, long expectedGeneration) {
        if (handle == 0L || !isAvailable()) return false;
        try { return nativePflashClearDirtyIfGenerationMatches(handle, expectedGeneration); } catch (Throwable t) { return false; }
    }
    public static void pflashMarkDirty(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativePflashMarkDirty(handle); } catch (Throwable ignored) {}
    }
    public static int pflashAllocatedPageCount(long handle) {
        if (handle == 0L || !isAvailable()) return 0;
        try { return nativePflashAllocatedPageCount(handle); } catch (Throwable t) { return 0; }
    }
    public static long pflashCrc32(long handle) {
        if (handle == 0L || !isAvailable()) return 0L;
        try { return nativePflashCrc32(handle); } catch (Throwable t) { return 0L; }
    }
    public static boolean pflashIsPageUniform(long handle, int pageIndex) {
        if (handle == 0L || !isAvailable()) return true;
        try { return nativePflashIsPageUniform(handle, pageIndex); } catch (Throwable t) { return true; }
    }
    public static int pflashClassifyPage(long handle, int pageIndex) {
        if (handle == 0L || !isAvailable()) return -1;
        try { return nativePflashClassifyPage(handle, pageIndex); } catch (Throwable t) { return -1; }
    }
    public static boolean pflashReadRaw(long handle, long offset, byte[] dst, int dstOff, int len) {
        if (handle == 0L || dst == null || !isAvailable()) return false;
        try { return nativePflashReadRaw(handle, offset, dst, dstOff, len); } catch (Throwable t) { return false; }
    }
    public static boolean pflashPageMeta(long handle, byte[] fills, byte[] allocated) {
        if (handle == 0L || fills == null || allocated == null || !isAvailable()) return false;
        try { return nativePflashPageMeta(handle, fills, allocated); } catch (Throwable t) { return false; }
    }
    public static boolean pflashImportSparse(long handle, byte[][] pages, byte[] fills, boolean clearDirty,
        boolean allowReadOnly, Object listener) {
        if (handle == 0L || pages == null || fills == null || !isAvailable()) return false;
        try {
            return nativePflashImportSparse(handle, pages, fills, clearDirty, allowReadOnly, listener);
        } catch (Throwable t) {
            return false;
        }
    }
    public static long[] pflashGetState(long handle) {
        if (handle == 0L || !isAvailable()) return null;
        try { return nativePflashGetState(handle); } catch (Throwable t) { return null; }
    }
    public static void pflashSetState(long handle, long[] state) {
        if (handle == 0L || state == null || !isAvailable()) return;
        try { nativePflashSetState(handle, state); } catch (Throwable ignored) {}
    }

    public static long bochsCreate(int preferredWidth, int preferredHeight) {
        if (!isAvailable()) return 0L;
        try { return nativeBochsCreate(preferredWidth, preferredHeight); } catch (Throwable t) { return 0L; }
    }
    public static void bochsDestroy(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeBochsDestroy(handle); } catch (Throwable ignored) {}
    }
    public static long bochsMmioRead(long handle, long offset, int width) {
        if (handle == 0L || !isAvailable()) return 0L;
        try { return nativeBochsMmioRead(handle, offset, width); } catch (Throwable t) { return 0L; }
    }
    public static void bochsMmioWrite(long handle, long offset, int width, long value) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeBochsMmioWrite(handle, offset, width, value); } catch (Throwable ignored) {}
    }
    public static void bochsSetPreferredResolution(long handle, int width, int height) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeBochsSetPreferredResolution(handle, width, height); } catch (Throwable ignored) {}
    }
    public static void bochsReset(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeBochsReset(handle); } catch (Throwable ignored) {}
    }
    public static void bochsSetOsModeSet(long handle, boolean set) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeBochsSetOsModeSet(handle, set); } catch (Throwable ignored) {}
    }
    public static byte[] bochsCopyEdid(long handle) {
        if (handle == 0L || !isAvailable()) return null;
        try { return nativeBochsCopyEdid(handle); } catch (Throwable t) { return null; }
    }
    public static long[] bochsGetState(long handle) {
        if (handle == 0L || !isAvailable()) return null;
        try { return nativeBochsGetState(handle); } catch (Throwable t) { return null; }
    }
    public static void bochsSetState(long handle, long[] state) {
        if (handle == 0L || state == null || !isAvailable()) return;
        try { nativeBochsSetState(handle, state); } catch (Throwable ignored) {}
    }

    public static long[] gptRepairBackend(Object backend, long diskBytes, boolean readOnly,
        long sourceVirtualSizeBytes) {
        if (!isAvailable() || backend == null || diskBytes < 0L || sourceVirtualSizeBytes < 0L) return null;
        try {
            return nativeGptRepairBackend(backend, diskBytes, readOnly, sourceVirtualSizeBytes);
        } catch (Throwable t) {
            return null;
        }
    }

    public static long[] bootLinux(long machineHandle, byte[] kernel, byte[] initrd, String bootargs,
        int virtioBlkCount, int fdtFlags, long framebufferBase, int framebufferWidth, int framebufferHeight,
        int numHarts, byte[] rngSeed) {
        if (!isAvailable() || machineHandle == 0L || kernel == null || kernel.length == 0) return null;
        try {
            return nativeBootLinux(machineHandle, kernel, initrd, bootargs, virtioBlkCount, fdtFlags,
                framebufferBase, framebufferWidth, framebufferHeight, numHarts, rngSeed);
        } catch (Throwable t) {
            return null;
        }
    }

    public static byte[] nvramEncodeSparse(int flashSize, byte[] tagTable, byte[] literalPages) {
        if (!isAvailable() || tagTable == null || flashSize <= 0) return null;
        try {
            return nativeNvramEncode(flashSize, tagTable, literalPages != null ? literalPages : new byte[0]);
        } catch (Throwable t) {
            return null;
        }
    }
    public static byte[] nvramDecodeSparse(byte[] encoded, int flashSize, boolean requireFvhSignature) {
        if (!isAvailable() || encoded == null || flashSize <= 0) return null;
        try {
            return nativeNvramDecode(encoded, flashSize, requireFvhSignature);
        } catch (Throwable t) {
            return null;
        }
    }

    public static byte[] zlibCompressStored(byte[] src) {
        if (!isAvailable() || src == null) return null;
        try { return nativeZlibCompress(src); } catch (Throwable t) { return null; }
    }
    public static byte[] zlibDecompress(byte[] src, int maxOutBytes) {
        if (!isAvailable() || src == null || maxOutBytes <= 0) return null;
        try { return nativeZlibDecompress(src, maxOutBytes); } catch (Throwable t) { return null; }
    }

    public static long terminalCreate(int width, int height) {
        if (!isAvailable()) return 0L;
        try { return nativeTerminalCreate(width, height); } catch (Throwable t) { return 0L; }
    }
    public static void terminalDestroy(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeTerminalDestroy(handle); } catch (Throwable ignored) {}
    }
    public static void terminalReset(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeTerminalReset(handle); } catch (Throwable ignored) {}
    }
    public static void terminalFeed(long handle, byte[] data, int off, int len) {
        if (handle == 0L || data == null || !isAvailable()) return;
        try { nativeTerminalFeed(handle, data, off, len); } catch (Throwable ignored) {}
    }
    public static boolean terminalCell(long handle, int x, int y, long[] out) {
        if (handle == 0L || out == null || out.length < 4 || !isAvailable()) return false;
        try { return nativeTerminalCell(handle, x, y, out); } catch (Throwable t) { return false; }
    }
    public static long[] terminalState(long handle) {
        if (handle == 0L || !isAvailable()) return null;
        try { return nativeTerminalState(handle); } catch (Throwable t) { return null; }
    }
    public static String terminalTitle(long handle) {
        if (handle == 0L || !isAvailable()) return "";
        try { String s = nativeTerminalTitle(handle); return s != null ? s : ""; } catch (Throwable t) { return ""; }
    }
    public static byte[] terminalEncodeKey(long handle, int codepoint, int special, int mods) {
        if (handle == 0L || !isAvailable()) return null;
        try { return nativeTerminalEncodeKey(handle, codepoint, special, mods); } catch (Throwable t) { return null; }
    }
    public static byte[] terminalEncodeMouse(long handle, int button, int x, int y, boolean press, boolean release, int mods) {
        if (handle == 0L || !isAvailable()) return null;
        try { return nativeTerminalEncodeMouse(handle, button, x, y, press, release, mods); } catch (Throwable t) { return null; }
    }

    public static byte[] screenStreamEncode(int[] curPixels, int[] refPixels, int width, int height,
        boolean keyframe, boolean allowLossy, long[] infoOut) {
        if (!isAvailable() || curPixels == null) return null;
        try { return nativeScreenStreamEncode(curPixels, refPixels, width, height, keyframe, allowLossy, infoOut); } catch (Throwable t) { return null; }
    }
    public static boolean screenStreamValidate(byte[] payload, int width, int height) {
        if (!isAvailable() || payload == null) return false;
        try { return nativeScreenStreamValidate(payload, width, height); } catch (Throwable t) { return false; }
    }
    public static long[] screenStreamDecode(byte[] payload, int width, int height, int[] outPixels) {
        if (!isAvailable() || payload == null || outPixels == null) return null;
        try { return nativeScreenStreamDecode(payload, width, height, outPixels); } catch (Throwable t) { return null; }
    }

    public static long netStackCreate(boolean attachHostNetwork) {
        if (!isAvailable()) return 0L;
        try { return nativeNetStackCreate(attachHostNetwork); } catch (Throwable t) { return 0L; }
    }
    public static void netStackDestroy(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeNetStackDestroy(handle); } catch (Throwable ignored) {}
    }
    public static void netStackConfig(long handle, int guestIp, int gatewayIp, int mask, int dnsIp) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeNetStackConfig(handle, guestIp, gatewayIp, mask, dnsIp); } catch (Throwable ignored) {}
    }
    public static int netStackFeedFrame(long handle, byte[] frame, int len) {
        if (handle == 0L || frame == null || !isAvailable()) return 0;
        try { return nativeNetStackFeedFrame(handle, frame, len); } catch (Throwable t) { return 0; }
    }
    public static void netStackPoll(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeNetStackPoll(handle); } catch (Throwable ignored) {}
    }
    public static byte[] netStackPopFrame(long handle, int maxLen) {
        if (handle == 0L || maxLen <= 0 || !isAvailable()) return null;
        try { return nativeNetStackPopFrame(handle, maxLen); } catch (Throwable t) { return null; }
    }
    public static long[] netStackStats(long handle) {
        if (handle == 0L || !isAvailable()) return null;
        try { return nativeNetStackStats(handle); } catch (Throwable t) { return null; }
    }

    public static long[] gptRepairAfterDownload(byte[] diskImage, long sourceVirtualSizeBytes) {
        if (!isAvailable() || diskImage == null) return null;
        try { return nativeGptRepairBytes(diskImage, sourceVirtualSizeBytes); } catch (Throwable t) { return null; }
    }


    public static long rtcCreate() {
        if (!isAvailable()) return 0L;
        try { return nativeRtcCreate(); } catch (Throwable t) { return 0L; }
    }
    public static void rtcDestroy(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeRtcDestroy(handle); } catch (Throwable ignored) {}
    }
    public static void rtcSetNow(long handle, long nowNanos) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeRtcSetNow(handle, nowNanos); } catch (Throwable ignored) {}
    }
    public static long rtcRead(long handle, long offset, int width) {
        if (handle == 0L || !isAvailable()) return 0L;
        try { return nativeRtcRead(handle, offset, width); } catch (Throwable t) { return 0L; }
    }
    public static void rtcWrite(long handle, long offset, int width, long value) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeRtcWrite(handle, offset, width, value); } catch (Throwable ignored) {}
    }
    public static void rtcReset(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeRtcReset(handle); } catch (Throwable ignored) {}
    }
    public static void rtcTick(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeRtcTick(handle); } catch (Throwable ignored) {}
    }
    public static long rtcTimeOffset(long handle) {
        if (handle == 0L || !isAvailable()) return 0L;
        try { return nativeRtcTimeOffset(handle); } catch (Throwable t) { return 0L; }
    }
    public static boolean rtcAlarmRunning(long handle) {
        if (handle == 0L || !isAvailable()) return false;
        try { return nativeRtcAlarmRunning(handle); } catch (Throwable t) { return false; }
    }
    public static boolean rtcIrqEnabled(long handle) {
        if (handle == 0L || !isAvailable()) return false;
        try { return nativeRtcIrqEnabled(handle); } catch (Throwable t) { return false; }
    }
    public static boolean rtcIrqPending(long handle) {
        if (handle == 0L || !isAvailable()) return false;
        try { return nativeRtcIrqPending(handle); } catch (Throwable t) { return false; }
    }
    public static long[] rtcGetState(long handle) {
        if (handle == 0L || !isAvailable()) return null;
        try { return nativeRtcGetState(handle); } catch (Throwable t) { return null; }
    }
    public static void rtcSetState(long handle, long[] state) {
        if (handle == 0L || state == null || !isAvailable()) return;
        try { nativeRtcSetState(handle, state); } catch (Throwable ignored) {}
    }


    public static long fwcfgCreate(long machineHandle, int waitMs, boolean nographic, int numHarts) {
        if (!isAvailable() || machineHandle == 0L) return 0L;
        try { return nativeFwcfgCreate(machineHandle, waitMs, nographic, numHarts); } catch (Throwable t) { return 0L; }
    }
    public static void fwcfgDestroy(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeFwcfgDestroy(handle); } catch (Throwable ignored) {}
    }
    public static long fwcfgRead(long handle, long offset, int width) {
        if (handle == 0L || !isAvailable()) return 0L;
        try { return nativeFwcfgRead(handle, offset, width); } catch (Throwable t) { return 0L; }
    }
    public static void fwcfgWrite(long handle, long offset, int width, long value) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeFwcfgWrite(handle, offset, width, value); } catch (Throwable ignored) {}
    }
    public static void fwcfgReset(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeFwcfgReset(handle); } catch (Throwable ignored) {}
    }
    public static void fwcfgSetBootMenuWait(long handle, int waitMs) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeFwcfgSetBootMenuWait(handle, waitMs); } catch (Throwable ignored) {}
    }
    public static void fwcfgSetNographic(long handle, boolean nographic) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeFwcfgSetNographic(handle, nographic); } catch (Throwable ignored) {}
    }
    public static void fwcfgSetNumHarts(long handle, int numHarts) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeFwcfgSetNumHarts(handle, numHarts); } catch (Throwable ignored) {}
    }
    public static boolean fwcfgPutFile(long handle, String name, byte[] data) {
        if (handle == 0L || name == null || !isAvailable()) return false;
        try { return nativeFwcfgPutFile(handle, name, data); } catch (Throwable t) { return false; }
    }
    public static void fwcfgRemoveFile(long handle, String name) {
        if (handle == 0L || name == null || !isAvailable()) return;
        try { nativeFwcfgRemoveFile(handle, name); } catch (Throwable ignored) {}
    }
    public static int fwcfgSelector(long handle) {
        if (handle == 0L || !isAvailable()) return 0;
        try { return nativeFwcfgSelector(handle); } catch (Throwable t) { return 0; }
    }
    public static void fwcfgSetSelector(long handle, int selector) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeFwcfgSetSelector(handle, selector); } catch (Throwable ignored) {}
    }
    public static long fwcfgDataOffset(long handle) {
        if (handle == 0L || !isAvailable()) return 0L;
        try { return nativeFwcfgDataOffset(handle); } catch (Throwable t) { return 0L; }
    }
    public static void fwcfgSetDataOffset(long handle, long offset) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeFwcfgSetDataOffset(handle, offset); } catch (Throwable ignored) {}
    }
    public static long fwcfgDmaHigh(long handle) {
        if (handle == 0L || !isAvailable()) return 0L;
        try { return nativeFwcfgDmaHigh(handle); } catch (Throwable t) { return 0L; }
    }
    public static void fwcfgSetDmaHigh(long handle, long high) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeFwcfgSetDmaHigh(handle, high); } catch (Throwable ignored) {}
    }


    public static long uartCreate(long baseAddr) {
        if (!isAvailable()) return 0L;
        try { return nativeUartCreate(baseAddr); } catch (Throwable t) { return 0L; }
    }
    public static void uartDestroy(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeUartDestroy(handle); } catch (Throwable ignored) {}
    }
    public static long uartRead(long handle, long offset, int width) {
        if (handle == 0L || !isAvailable()) return 0L;
        try { return nativeUartRead(handle, offset, width); } catch (Throwable t) { return 0L; }
    }
    public static void uartWrite(long handle, long offset, int width, long value) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeUartWrite(handle, offset, width, value); } catch (Throwable ignored) {}
    }
    public static void uartReset(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeUartReset(handle); } catch (Throwable ignored) {}
    }
    public static void uartPushRxByte(long handle, int value) {
        if (handle == 0L || !isAvailable()) return;
        try { nativeUartPushRxByte(handle, value); } catch (Throwable ignored) {}
    }
    public static void uartPushRxBytes(long handle, byte[] data, int off, int len) {
        if (handle == 0L || data == null || !isAvailable()) return;
        try { nativeUartPushRxBytes(handle, data, off, len); } catch (Throwable ignored) {}
    }
    public static int uartPollRx(long handle) {
        if (handle == 0L || !isAvailable()) return -1;
        try { return nativeUartPollRx(handle); } catch (Throwable t) { return -1; }
    }
    public static byte[] uartDrainTx(long handle) {
        if (handle == 0L || !isAvailable()) return new byte[0];
        try { byte[] r = nativeUartDrainTx(handle); return r != null ? r : new byte[0]; } catch (Throwable t) { return new byte[0]; }
    }
    public static boolean uartHostWrite(long handle, byte[] data, int off, int len) {
        if (handle == 0L || data == null || !isAvailable()) return false;
        try { return nativeUartHostWrite(handle, data, off, len); } catch (Throwable t) { return false; }
    }
    public static boolean uartTakeQuery(long handle) {
        if (handle == 0L || !isAvailable()) return false;
        try { return nativeUartTakeQuery(handle); } catch (Throwable t) { return false; }
    }
    public static long uartStateVersion(long handle) {
        if (handle == 0L || !isAvailable()) return 0L;
        try { return nativeUartStateVersion(handle); } catch (Throwable t) { return 0L; }
    }
    public static int uartTxCount(long handle) {
        if (handle == 0L || !isAvailable()) return 0;
        try { return nativeUartTxCount(handle); } catch (Throwable t) { return 0; }
    }
    public static int uartRxCount(long handle) {
        if (handle == 0L || !isAvailable()) return 0;
        try { return nativeUartRxCount(handle); } catch (Throwable t) { return 0; }
    }
    public static int uartAvailableRxSpace(long handle) {
        if (handle == 0L || !isAvailable()) return 0;
        try { return nativeUartAvailableRxSpace(handle); } catch (Throwable t) { return 0; }
    }
    public static boolean uartFastTxSafe(long handle) {
        if (handle == 0L || !isAvailable()) return false;
        try { return nativeUartFastTxSafe(handle); } catch (Throwable t) { return false; }
    }
    public static boolean uartIrqAsserted(long handle) {
        if (handle == 0L || !isAvailable()) return false;
        try { return nativeUartIrqAsserted(handle); } catch (Throwable t) { return false; }
    }
    public static boolean uartRxIrqEnabled(long handle) {
        if (handle == 0L || !isAvailable()) return false;
        try { return nativeUartRxIrqEnabled(handle); } catch (Throwable t) { return false; }
    }
    public static int[] uartStateRegs(long handle) {
        if (handle == 0L || !isAvailable()) return null;
        try { return nativeUartStateRegs(handle); } catch (Throwable t) { return null; }
    }
    public static byte[] uartCopyRx(long handle) {
        if (handle == 0L || !isAvailable()) return null;
        try { return nativeUartCopyRx(handle); } catch (Throwable t) { return null; }
    }
    public static byte[] uartCopyTx(long handle) {
        if (handle == 0L || !isAvailable()) return null;
        try { return nativeUartCopyTx(handle); } catch (Throwable t) { return null; }
    }
    public static boolean uartImportState(long handle, int[] regs, byte[] rx, byte[] tx) {
        if (handle == 0L || !isAvailable()) return false;
        try { return nativeUartImportState(handle, regs, rx, tx); } catch (Throwable t) { return false; }
    }

    private static native int nativeVersion();

    public static long[] probeDisk(String path) {
        if (!isAvailable() || path == null) return null;
        try {
            long[] out = new long[3];
            int fmt = nativeDiskProbe(path, out);
            if (fmt < 0) return null;
            return new long[] { fmt & 0xFFFFFFFFL, out[0], out[1], out[2] };
        } catch (Throwable t) {
            return null;
        }
    }

    public static String diskFormatName(int format) {
        if (!isAvailable()) return null;
        try {
            return nativeDiskFormatName(format);
        } catch (Throwable t) {
            return null;
        }
    }

    public static long openDiskBackend(String path, boolean readOnly) {
        if (!isAvailable() || path == null) return 0L;
        try {
            return nativeDiskOpen(path, readOnly);
        } catch (Throwable t) {
            return 0L;
        }
    }

    public static long diskSize(long handle) {
        if (handle == 0L || !isAvailable()) return 0L;
        try {
            return nativeDiskSize(handle);
        } catch (Throwable t) {
            return 0L;
        }
    }

    public static int diskRead(long handle, long offset, byte[] dst, int dstOff, int len) {
        if (handle == 0L || !isAvailable()) return -1;
        try {
            return nativeDiskRead(handle, offset, dst, dstOff, len);
        } catch (Throwable t) {
            return -1;
        }
    }

    public static int diskWrite(long handle, long offset, byte[] src, int srcOff, int len) {
        if (handle == 0L || !isAvailable()) return -1;
        try {
            return nativeDiskWrite(handle, offset, src, srcOff, len);
        } catch (Throwable t) {
            return -1;
        }
    }

    public static void closeDiskBackend(long handle) {
        if (handle == 0L || !isAvailable()) return;
        try {
            nativeDiskClose(handle);
        } catch (Throwable ignored) {}
    }

    public static byte[] isoReadFile(String isoPath, String isoFile, int maxBytes) {
        if (!isAvailable() || isoPath == null || isoFile == null) return null;
        try {
            return nativeIsoReadFile(isoPath, isoFile, maxBytes);
        } catch (Throwable t) {
            return null;
        }
    }

    public static String[] isoList(String isoPath, String dir) {
        if (!isAvailable() || isoPath == null) return null;
        try {
            return nativeIsoList(isoPath, dir != null ? dir : "/");
        } catch (Throwable t) {
            return null;
        }
    }

    public static int adpcmEncodedSize(int frameSamplesPerCh, int channels) {
        if (!isAvailable()) return -1;
        try {
            return nativeAdpcmEncodedSize(frameSamplesPerCh, channels);
        } catch (Throwable t) {
            return -1;
        }
    }

    public static int adpcmEncodeInto(short[] pcm, int pcmOffset, int frameSamplesPerCh, int channels,
        byte[] outBuf, int outOffset) {
        if (!isAvailable()) return -1;
        try {
            return nativeAdpcmEncodeInto(pcm, pcmOffset, frameSamplesPerCh, channels, outBuf, outOffset);
        } catch (Throwable t) {
            return -1;
        }
    }

    public static byte[] adpcmEncode(short[] pcm, int pcmOffset, int frameSamplesPerCh, int channels) {
        if (!isAvailable()) return null;
        try {
            return nativeAdpcmEncode(pcm, pcmOffset, frameSamplesPerCh, channels);
        } catch (Throwable t) {
            return null;
        }
    }

    public static int adpcmDecode(byte[] inBuf, int inOffset, int inLen, int frameSamplesPerCh, int channels,
        short[] pcmOut, int pcmOffset) {
        if (!isAvailable()) return -1;
        try {
            return nativeAdpcmDecode(inBuf, inOffset, inLen, frameSamplesPerCh, channels, pcmOut, pcmOffset);
        } catch (Throwable t) {
            return -1;
        }
    }

    public static long[] pe32PlusInspect(byte[] data) {
        if (!isAvailable() || data == null) return null;
        try {
            return nativePe32PlusInspect(data);
        } catch (Throwable t) {
            return null;
        }
    }

    public static long[] pe32PlusLoad(long machineHandle, byte[] data, long loadAddr) {
        if (!isAvailable() || machineHandle == 0L || data == null) return null;
        try {
            return nativePe32PlusLoad(machineHandle, data, loadAddr);
        } catch (Throwable t) {
            return null;
        }
    }

    public static int fatProbeBackend(Object backend, long diskBytes, boolean readOnly) {
        if (!isAvailable() || backend == null || diskBytes < 512L) return -1;
        try {
            return nativeFatProbeBackend(backend, diskBytes, readOnly);
        } catch (Throwable t) {
            return -1;
        }
    }
    public static long[] fatStatBackend(Object backend, long diskBytes, boolean readOnly, String path) {
        if (!isAvailable() || backend == null || diskBytes < 512L || path == null) return null;
        try {
            return nativeFatStatBackend(backend, diskBytes, readOnly, path);
        } catch (Throwable t) {
            return null;
        }
    }
    public static String[] fatListBackend(Object backend, long diskBytes, boolean readOnly, String path) {
        if (!isAvailable() || backend == null || diskBytes < 512L || path == null) return null;
        try {
            return nativeFatListBackend(backend, diskBytes, readOnly, path);
        } catch (Throwable t) {
            return null;
        }
    }
    public static byte[] fatReadFileBackend(Object backend, long diskBytes, boolean readOnly, String path, long maxBytes) {
        if (!isAvailable() || backend == null || diskBytes < 512L || path == null || maxBytes < 0L) return null;
        try {
            return nativeFatReadFileBackend(backend, diskBytes, readOnly, path, maxBytes);
        } catch (Throwable t) {
            return null;
        }
    }

    public static String[] fatList(long diskHandle, String path) {
        if (!isAvailable() || diskHandle == 0L) return null;
        try {
            return nativeFatList(diskHandle, path);
        } catch (Throwable t) {
            return null;
        }
    }

    public static byte[] fatReadFile(long diskHandle, String path, long maxBytes) {
        if (!isAvailable() || diskHandle == 0L || path == null) return null;
        try {
            return nativeFatReadFile(diskHandle, path, maxBytes);
        } catch (Throwable t) {
            return null;
        }
    }

    public static String[] firmwareScanBackend(Object backend, long diskBytes, boolean readOnly) {
        if (!isAvailable() || backend == null || diskBytes < 512L) return null;
        try {
            return nativeFirmwareScanBackend(backend, diskBytes, readOnly);
        } catch (Throwable t) {
            return null;
        }
    }

    public static String[] firmwareScan(long diskHandle) {
        if (!isAvailable() || diskHandle == 0L) return null;
        try {
            return nativeFirmwareScan(diskHandle);
        } catch (Throwable t) {
            return null;
        }
    }

    public static long[] uefiLoadFromDisk(long machineHandle, long diskHandle, long loadAddr, String path) {
        if (!isAvailable() || machineHandle == 0L || diskHandle == 0L) return null;
        try {
            return nativeUefiLoadFromDisk(machineHandle, diskHandle, loadAddr, path);
        } catch (Throwable t) {
            return null;
        }
    }

    private static native int nativeDiskProbe(String path, long[] out);
    private static native String nativeDiskFormatName(int format);
    private static native long nativeDiskOpen(String path, boolean readOnly);
    private static native long nativeDiskSize(long handle);
    private static native int nativeDiskRead(long handle, long offset, byte[] dst, int dstOff, int len);
    private static native int nativeDiskWrite(long handle, long offset, byte[] src, int srcOff, int len);
    private static native void nativeDiskClose(long handle);
    private static native byte[] nativeIsoReadFile(String isoPath, String isoFile, int maxBytes);
    private static native String[] nativeIsoList(String isoPath, String dir);
    private static native int nativeAdpcmEncodedSize(int frameSamplesPerCh, int channels);
    private static native int nativeAdpcmEncodeInto(short[] pcm, int pcmOffset, int frameSamplesPerCh, int channels,
        byte[] outBuf, int outOffset);
    private static native byte[] nativeAdpcmEncode(short[] pcm, int pcmOffset, int frameSamplesPerCh, int channels);
    private static native int nativeAdpcmDecode(byte[] inBuf, int inOffset, int inLen, int frameSamplesPerCh,
        int channels, short[] pcmOut, int pcmOffset);
    private static native long[] nativePe32PlusInspect(byte[] data);
    private static native long[] nativePe32PlusLoad(long machineHandle, byte[] data, long loadAddr);
    private static native int nativeFatProbeBackend(Object backend, long diskBytes, boolean readOnly);
    private static native long[] nativeFatStatBackend(Object backend, long diskBytes, boolean readOnly, String path);
    private static native String[] nativeFatListBackend(Object backend, long diskBytes, boolean readOnly, String path);
    private static native byte[] nativeFatReadFileBackend(Object backend, long diskBytes, boolean readOnly, String path,
        long maxBytes);
    private static native String[] nativeFatList(long diskHandle, String path);
    private static native byte[] nativeFatReadFile(long diskHandle, String path, long maxBytes);
    private static native String[] nativeFirmwareScanBackend(Object backend, long diskBytes, boolean readOnly);
    private static native String[] nativeFirmwareScan(long diskHandle);
    private static native long[] nativeUefiLoadFromDisk(long machineHandle, long diskHandle, long loadAddr, String path);
    private static native long nativeSysconCreate();
    private static native void nativeSysconDestroy(long handle);
    private static native long nativeSysconRead(long handle, long offset, int width);
    private static native void nativeSysconWrite(long handle, long offset, int width, long value);
    private static native void nativeSysconReset(long handle);
    private static native int nativeSysconAction(long handle);
    private static native int nativeSysconClear(long handle);
    private static native long nativePflashCreate(long baseAddr, int sizeBytes, boolean readOnly, int initialFill);
    private static native void nativePflashDestroy(long handle);
    private static native long nativePflashRead(long handle, long offset, int width);
    private static native void nativePflashWrite(long handle, long offset, int width, long value, Object listener);
    private static native void nativePflashReset(long handle);
    private static native boolean nativePflashIsArrayMode(long handle);
    private static native int nativePflashCfiMode(long handle);
    private static native int nativePflashStatusRegister(long handle);
    private static native boolean nativePflashIsDirty(long handle);
    private static native long nativePflashLastDirtyNanos(long handle);
    private static native long nativePflashDirtyGeneration(long handle);
    private static native void nativePflashClearDirty(long handle);
    private static native boolean nativePflashClearDirtyIfGenerationMatches(long handle, long expectedGeneration);
    private static native void nativePflashMarkDirty(long handle);
    private static native int nativePflashAllocatedPageCount(long handle);
    private static native long nativePflashCrc32(long handle);
    private static native boolean nativePflashIsPageUniform(long handle, int pageIndex);
    private static native int nativePflashClassifyPage(long handle, int pageIndex);
    private static native boolean nativePflashReadRaw(long handle, long offset, byte[] dst, int dstOff, int len);
    private static native boolean nativePflashPageMeta(long handle, byte[] fills, byte[] allocated);
    private static native boolean nativePflashImportSparse(long handle, byte[][] pages, byte[] fills,
        boolean clearDirty, boolean allowReadOnly, Object listener);
    private static native long[] nativePflashGetState(long handle);
    private static native void nativePflashSetState(long handle, long[] state);
    private static native long nativeBochsCreate(int preferredWidth, int preferredHeight);
    private static native void nativeBochsDestroy(long handle);
    private static native long nativeBochsMmioRead(long handle, long offset, int width);
    private static native void nativeBochsMmioWrite(long handle, long offset, int width, long value);
    private static native void nativeBochsSetPreferredResolution(long handle, int width, int height);
    private static native void nativeBochsReset(long handle);
    private static native void nativeBochsSetOsModeSet(long handle, boolean set);
    private static native byte[] nativeBochsCopyEdid(long handle);
    private static native long[] nativeBochsGetState(long handle);
    private static native void nativeBochsSetState(long handle, long[] state);
    private static native long[] nativeGptRepairBackend(Object backend, long diskBytes, boolean readOnly,
        long sourceVirtualSizeBytes);
    private static native long[] nativeGptAutoHealBackend(Object backend, long diskBytes, boolean readOnly);
    private static native long[] nativeBootLinux(long machineHandle, byte[] kernel, byte[] initrd, String bootargs,
        int virtioBlkCount, int fdtFlags, long framebufferBase, int framebufferWidth, int framebufferHeight,
        int numHarts, byte[] rngSeed);
    private static native byte[] nativeNvramEncode(int flashSize, byte[] tagTable, byte[] literalPages);
    private static native byte[] nativeNvramDecode(byte[] encoded, int flashSize, boolean requireFvhSignature);
    private static native byte[] nativeZlibCompress(byte[] src);
    private static native byte[] nativeZlibDecompress(byte[] src, int maxOutBytes);
    private static native long nativeTerminalCreate(int width, int height);
    private static native void nativeTerminalDestroy(long handle);
    private static native void nativeTerminalReset(long handle);
    private static native void nativeTerminalFeed(long handle, byte[] data, int off, int len);
    private static native boolean nativeTerminalCell(long handle, int x, int y, long[] out);
    private static native long[] nativeTerminalState(long handle);
    private static native String nativeTerminalTitle(long handle);
    private static native byte[] nativeTerminalEncodeKey(long handle, int codepoint, int special, int mods);
    private static native byte[] nativeTerminalEncodeMouse(long handle, int button, int x, int y, boolean press, boolean release, int mods);
    private static native byte[] nativeScreenStreamEncode(int[] cur, int[] ref, int width, int height, boolean keyframe, boolean allowLossy, long[] infoOut);
    private static native boolean nativeScreenStreamValidate(byte[] payload, int width, int height);
    private static native long[] nativeScreenStreamDecode(byte[] payload, int width, int height, int[] outPixels);
    private static native long nativeNetStackCreate(boolean attachHostNetwork);
    private static native void nativeNetStackDestroy(long handle);
    private static native void nativeNetStackConfig(long handle, int guestIp, int gatewayIp, int mask, int dnsIp);
    private static native int nativeNetStackFeedFrame(long handle, byte[] frame, int len);
    private static native void nativeNetStackPoll(long handle);
    private static native byte[] nativeNetStackPopFrame(long handle, int maxLen);
    private static native long[] nativeNetStackStats(long handle);
    private static native long[] nativeGptRepairBytes(byte[] disk, long sourceVirtualSizeBytes);
    private static native long nativeRtcCreate();
    private static native void nativeRtcDestroy(long handle);
    private static native void nativeRtcSetNow(long handle, long nowNanos);
    private static native long nativeRtcRead(long handle, long offset, int width);
    private static native void nativeRtcWrite(long handle, long offset, int width, long value);
    private static native void nativeRtcReset(long handle);
    private static native void nativeRtcTick(long handle);
    private static native long nativeRtcTimeOffset(long handle);
    private static native boolean nativeRtcAlarmRunning(long handle);
    private static native boolean nativeRtcIrqEnabled(long handle);
    private static native boolean nativeRtcIrqPending(long handle);
    private static native long[] nativeRtcGetState(long handle);
    private static native void nativeRtcSetState(long handle, long[] state);
    private static native long nativeFwcfgCreate(long machineHandle, int waitMs, boolean nographic, int numHarts);
    private static native void nativeFwcfgDestroy(long handle);
    private static native long nativeFwcfgRead(long handle, long offset, int width);
    private static native void nativeFwcfgWrite(long handle, long offset, int width, long value);
    private static native void nativeFwcfgReset(long handle);
    private static native void nativeFwcfgSetBootMenuWait(long handle, int waitMs);
    private static native void nativeFwcfgSetNographic(long handle, boolean nographic);
    private static native void nativeFwcfgSetNumHarts(long handle, int numHarts);
    private static native boolean nativeFwcfgPutFile(long handle, String name, byte[] data);
    private static native void nativeFwcfgRemoveFile(long handle, String name);
    private static native int nativeFwcfgSelector(long handle);
    private static native void nativeFwcfgSetSelector(long handle, int selector);
    private static native long nativeFwcfgDataOffset(long handle);
    private static native void nativeFwcfgSetDataOffset(long handle, long offset);
    private static native long nativeFwcfgDmaHigh(long handle);
    private static native void nativeFwcfgSetDmaHigh(long handle, long high);
    private static native long nativeUartCreate(long baseAddr);
    private static native void nativeUartDestroy(long handle);
    private static native long nativeUartRead(long handle, long offset, int width);
    private static native void nativeUartWrite(long handle, long offset, int width, long value);
    private static native void nativeUartReset(long handle);
    private static native void nativeUartPushRxByte(long handle, int value);
    private static native void nativeUartPushRxBytes(long handle, byte[] data, int off, int len);
    private static native int nativeUartPollRx(long handle);
    private static native byte[] nativeUartDrainTx(long handle);
    private static native boolean nativeUartHostWrite(long handle, byte[] data, int off, int len);
    private static native boolean nativeUartTakeQuery(long handle);
    private static native long nativeUartStateVersion(long handle);
    private static native int nativeUartTxCount(long handle);
    private static native int nativeUartRxCount(long handle);
    private static native int nativeUartAvailableRxSpace(long handle);
    private static native boolean nativeUartFastTxSafe(long handle);
    private static native boolean nativeUartIrqAsserted(long handle);
    private static native boolean nativeUartRxIrqEnabled(long handle);
    private static native int[] nativeUartStateRegs(long handle);
    private static native byte[] nativeUartCopyRx(long handle);
    private static native byte[] nativeUartCopyTx(long handle);
    private static native boolean nativeUartImportState(long handle, int[] regs, byte[] rx, byte[] tx);
}
