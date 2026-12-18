package com.ocriscv.storage.disk;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import com.ocriscv.platform.NativePlatformBridge;
import com.ocriscv.platform.SparseDiskBlockBackend;

/**
 * Streaming disk-image reader backed by the pure-C container core in libocriscv.
 * Mirrors the Java readers' conversion semantics (64 KiB chunks, sparse zero skipping,
 * cancellation and pause support) and is used by {@link VirtualDiskImageFactory} when the
 * native library is available.
 */
final class NativeDiskImageReader implements VirtualDiskImageReader {

    private final DiskImageFormat format;
    private final long virtualSizeBytes;
    private long handle;

    NativeDiskImageReader(File file, DiskImageFormat format, long handle, long virtualSizeBytes) {
        this.format = format;
        this.handle = handle;
        this.virtualSizeBytes = virtualSizeBytes;
    }

    @Override
    public DiskImageFormat getFormat() {
        return format;
    }

    @Override
    public long getVirtualSizeBytes() {
        return virtualSizeBytes;
    }

    @Override
    public boolean isExactSize() {
        return format != DiskImageFormat.GZIP;
    }

    @Override
    public void convertToSparseBackend(SparseDiskBlockBackend dst, long maxTargetBytes, ProgressCallback cb,
        AtomicBoolean cancelFlag, BooleanSupplier pauseCheck) throws IOException {
        if (dst == null) {
            throw new IllegalArgumentException("dst must not be null");
        }
        long effectiveLimit = Math.min(maxTargetBytes, dst.getSizeBytes());
        if (virtualSizeBytes > effectiveLimit) {
            throw new IOException(
                "Image virtual size (" + virtualSizeBytes + " bytes) exceeds target HDD capacity (" + effectiveLimit + " bytes)");
        }
        if (handle == 0L) {
            throw new IOException("Native disk image handle is closed");
        }
        byte[] scratch = new byte[VirtualDiskIO.CHUNK_SIZE];
        long written = 0L;
        long done = 0L;
        while (done < virtualSizeBytes) {
            if (cancelFlag != null && cancelFlag.get()) {
                throw new DownloadCancelledException();
            }
            if (pauseCheck != null) {
                while (pauseCheck.getAsBoolean()) {
                    if (cancelFlag != null && cancelFlag.get()) {
                        throw new DownloadCancelledException();
                    }
                    try {
                        Thread.sleep(50L);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Interrupted while paused", ie);
                    }
                }
            }
            int step = (int) Math.min((long) scratch.length, virtualSizeBytes - done);
            int n = NativePlatformBridge.diskRead(handle, done, scratch, 0, step);
            if (n != step) {
                throw new IOException("Native disk image read failed at offset " + done);
            }
            if (!VirtualDiskIO.isAllZero(scratch, 0, step)) {
                dst.write(done, scratch, 0, step);
                written += step;
            }
            done += step;
            if (cb != null) {
                cb.onProgress(done, virtualSizeBytes, written);
            }
        }
    }

    @Override
    public void close() throws IOException {
        long h = handle;
        handle = 0L;
        if (h != 0L) {
            NativePlatformBridge.closeDiskBackend(h);
        }
    }
}
