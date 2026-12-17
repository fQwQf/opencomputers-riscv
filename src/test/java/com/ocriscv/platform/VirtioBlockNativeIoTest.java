package com.ocriscv.platform;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.ocriscv.cpu.NativeCpuBridge;
import com.ocriscv.cpu.NativeExecutionSession;
import com.ocriscv.cpu.RamMemory;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import org.junit.Test;

/** Direct iovec VirtIO file <-> guest RAM path parity test. */
public class VirtioBlockNativeIoTest {
    @Test
    public void directFileReadWriteCrossesGuestPages() throws Exception {
        File tmp = Files.createTempFile("ocriscv-vblk-io", ".img").toFile();
        try {
            NativeExecutionSession session = new NativeExecutionSession(RamMemory.RAM_BASE, 1 << 20);
            RamMemory ram = new RamMemory(RamMemory.RAM_BASE, 1 << 20);
            ram.attachNativeSession(session);
            try (VirtioBlockDevice.FileBlockBackend backend =
                     new VirtioBlockDevice.FileBlockBackend(tmp, false, 1 << 20)) {
                long handle = ram.getNativeHandle();
                assertTrue(handle != 0L);
                int len = 0x400; // crosses a 64 KiB guest RAM page boundary at +0xFF00
                long guestWrite = RamMemory.RAM_BASE + 0x1000L;
                long guestRead = RamMemory.RAM_BASE + 0xFF00L;
                byte[] src = new byte[len];
                for (int i = 0; i < len; i++) src[i] = (byte) (i * 37 + 11);
                ram.writeBytes(guestWrite, src, 0, len);
                String path = tmp.getPath();
                assertEquals(len, NativeCpuBridge.virtioBlockWrite(handle, guestWrite, len, 4096L, path, false));
                byte[] fileBack = new byte[len];
                backend.read(4096L, fileBack, 0, len);
                assertArrayEquals(src, fileBack);

                byte[] diskData = new byte[len];
                for (int i = 0; i < len; i++) diskData[i] = (byte) (0xA5 ^ i);
                backend.write(8192L, diskData, 0, len);
                assertEquals(len, NativeCpuBridge.virtioBlockRead(handle, guestRead, len, 8192L, path, false));
                byte[] ramBack = new byte[len];
                ram.readBytes(guestRead, ramBack, 0, len);
                assertArrayEquals(diskData, ramBack);

                // Also check that direct IO can populate previously unallocated pages.
                long zeroGuest = RamMemory.RAM_BASE + 0x20000L;
                byte[] pattern = Arrays.copyOf(diskData, 256);
                backend.write(12288L, pattern, 0, pattern.length);
                assertEquals(pattern.length,
                    NativeCpuBridge.virtioBlockRead(handle, zeroGuest, pattern.length, 12288L, path, false));
                byte[] zeroBack = new byte[pattern.length];
                ram.readBytes(zeroGuest, zeroBack, 0, pattern.length);
                assertArrayEquals(pattern, zeroBack);
            } finally {
                ram.detachNativeHandle();
                session.close();
            }
        } finally {
            Files.deleteIfExists(tmp.toPath());
        }
    }
}
