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
    private static native String[] nativeFatList(long diskHandle, String path);
    private static native byte[] nativeFatReadFile(long diskHandle, String path, long maxBytes);
    private static native String[] nativeFirmwareScan(long diskHandle);
    private static native long[] nativeUefiLoadFromDisk(long machineHandle, long diskHandle, long loadAddr, String path);
}
