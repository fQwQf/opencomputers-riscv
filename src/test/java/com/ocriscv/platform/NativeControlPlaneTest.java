package com.ocriscv.platform;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Assume;
import org.junit.Test;

import com.ocriscv.cpu.CsrFile;
import com.ocriscv.cpu.NativeCpuBridge;
import com.ocriscv.cpu.NativeLoader;

/**
 * Consistency tests for the pure-C FDT/PLIC control-plane core and its thin Java/JNI binding.
 */
public class NativeControlPlaneTest {

    private static final class FdtNode {
        String name;
        final List<FdtNode> children = new ArrayList<FdtNode>();
        final List<String> propNames = new ArrayList<String>();
        final List<byte[]> propValues = new ArrayList<byte[]>();

        FdtNode find(String target) {
            if (target.equals(name)) {
                return this;
            }
            for (FdtNode c : children) {
                FdtNode r = c.find(target);
                if (r != null) {
                    return r;
                }
            }
            return null;
        }

        boolean hasProp(String p) {
            return propNames.contains(p);
        }

        byte[] prop(String p) {
            int i = propNames.indexOf(p);
            return i >= 0 ? propValues.get(i) : null;
        }

        long propU64(String p) {
            byte[] b = prop(p);
            return ByteBuffer.wrap(b).order(ByteOrder.BIG_ENDIAN).getLong();
        }

        int propU32(String p) {
            byte[] b = prop(p);
            return ByteBuffer.wrap(b).order(ByteOrder.BIG_ENDIAN).getInt();
        }

        String propString(String p) {
            byte[] b = prop(p);
            int len = 0;
            while (len < b.length && b[len] != 0) {
                len++;
            }
            return new String(b, 0, len, StandardCharsets.UTF_8);
        }
    }

    private static FdtNode parseFdt(byte[] blob) {
        if (blob == null || blob.length < 40) {
            throw new AssertionError("short/empty FDT");
        }
        ByteBuffer bb = ByteBuffer.wrap(blob).order(ByteOrder.BIG_ENDIAN);
        assertEquals((int) 0xD00D_FEEDL, bb.getInt(0));
        assertEquals(blob.length, bb.getInt(4));
        int offStruct = bb.getInt(8);
        int offStrings = bb.getInt(12);
        int offMem = bb.getInt(16);
        assertEquals(40, offMem);
        assertEquals(17, bb.getInt(20));
        assertEquals(16, bb.getInt(24));
        int strSize = bb.getInt(32);
        int structSize = bb.getInt(36);
        assertEquals(offStrings, offStruct + structSize);
        assertTrue(offStrings + strSize <= blob.length);
        ByteBuffer st = ByteBuffer.wrap(blob, offStruct, structSize).slice().order(ByteOrder.BIG_ENDIAN);
        FdtNode root = new FdtNode();
        root.name = "";
        List<FdtNode> stack = new ArrayList<FdtNode>();
        stack.add(root);
        while (st.hasRemaining()) {
            int tok = st.getInt();
            if (tok == 1) {
                int start = st.position();
                while (st.get() != 0) {
                    // scan name
                }
                int end = st.position() - 1;
                String name = new String(blob, offStruct + start, end - start, StandardCharsets.UTF_8);
                while ((st.position() & 3) != 0) {
                    st.get();
                }
                FdtNode n = new FdtNode();
                n.name = name;
                stack.get(stack.size() - 1).children.add(n);
                stack.add(n);
            } else if (tok == 2) {
                stack.remove(stack.size() - 1);
            } else if (tok == 3) {
                int len = st.getInt();
                int nameOff = st.getInt();
                byte[] val = new byte[len];
                st.get(val);
                while ((st.position() & 3) != 0) {
                    st.get();
                }
                int s = offStrings + nameOff;
                int e = s;
                while (e < offStrings + strSize && blob[e] != 0) {
                    e++;
                }
                String pname = new String(blob, s, e - s, StandardCharsets.UTF_8);
                FdtNode cur = stack.get(stack.size() - 1);
                if (!"rng-seed".equals(pname)) {
                    cur.propNames.add(pname);
                    cur.propValues.add(val);
                }
            } else if (tok == 9) {
                break;
            } else if (tok == 4) {
                continue;
            } else {
                throw new AssertionError("unknown FDT token " + tok);
            }
        }
        assertEquals(1, stack.size());
        return root;
    }

    private static void assertTreesEqual(FdtNode a, FdtNode b, String path) {
        assertEquals("node name at " + path, a.name, b.name);
        assertEquals("property count at " + path + "/" + a.name, a.propNames.size(), b.propNames.size());
        assertEquals("property names at " + path + "/" + a.name, a.propNames, b.propNames);
        for (int i = 0; i < a.propNames.size(); i++) {
            String n = a.propNames.get(i);
            org.junit.Assert.assertArrayEquals("property " + path + "/" + a.name + "/" + n,
                a.propValues.get(i), b.propValues.get(i));
        }
        assertEquals("child count at " + path + "/" + a.name, a.children.size(), b.children.size());
        for (int i = 0; i < a.children.size(); i++) {
            assertTreesEqual(a.children.get(i), b.children.get(i), path + "/" + a.name);
        }
    }

    @Test
    public void testNativeFdtMatchesJavaFallbackAndEmitsControlPlaneNodes() throws Exception {
        Assume.assumeTrue("native library required", NativeLoader.isAvailable());
        DeviceTreeBuilder.Config c = new DeviceTreeBuilder.Config(0x8000_0000L, 128L << 20);
        c.initrdStart = 0x8800_0000L;
        c.initrdEnd = 0x8900_0000L;
        c.bootargs = "console=ttyS0 root=/dev/vda";
        c.virtioBlkCount = 2;
        c.virtioNetEnabled = true;
        c.virtioConsoleEnabled = true;
        c.virtioInputEnabled = true;
        c.virtioGpuEnabled = true;
        c.gfxAccelEnabled = true;
        c.ocBridgeEnabled = true;
        c.virtioScsiEnabled = true;
        c.virtioSoundEnabled = true;
        c.isaSb16Enabled = true;
        c.pflashEnabled = true;
        c.fwCfgEnabled = true;
        c.goldfishRtcEnabled = true;
        c.pciEcamEnabled = true;
        c.framebufferBase = 0x7000_0000L;
        c.framebufferWidth = 1024;
        c.framebufferHeight = 768;
        c.numHarts = 4;

        byte[] seed = new byte[64];
        for (int i = 0; i < seed.length; i++) {
            seed[i] = (byte) (i * 7 + 3);
        }
        int flags = 0x3F | 0x1F00 | 0x2000; // all optional devices + EDK2/PFlash/FwCfg/RTC/PCI bits below
        flags = (1 << 0) | (1 << 1) | (1 << 2) | (1 << 3) | (1 << 4) | (1 << 5) | (1 << 6) | (1 << 7) |
                (1 << 8) | (1 << 10) | (1 << 11) | (1 << 12) | (1 << 13);
        byte[] nativeBlob = NativeCpuBridge.buildFdt(c.ramBase, c.ramSize, c.initrdStart, c.initrdEnd,
            c.bootargs, c.virtioBlkCount, flags, c.framebufferBase, c.framebufferWidth,
            c.framebufferHeight, c.numHarts, seed);
        assertNotNull(nativeBlob);

        Method javaBuild = DeviceTreeBuilder.class.getDeclaredMethod("buildJava", DeviceTreeBuilder.Config.class);
        javaBuild.setAccessible(true);
        byte[] javaBlob = (byte[]) javaBuild.invoke(null, c);
        assertEquals(javaBlob.length, nativeBlob.length);
        FdtNode nativeTree = parseFdt(nativeBlob);
        FdtNode javaTree = parseFdt(javaBlob);
        assertTreesEqual(nativeTree, javaTree, "");

        FdtNode cpus = nativeTree.find("cpus");
        assertNotNull(cpus);
        assertEquals(64, cpus.propU32("riscv,cboz-block-size"));
        assertEquals(5, cpus.children.size());
        for (int h = 0; h < 4; h++) {
            assertNotNull("missing cpu@" + h, cpus.find("cpu@" + h));
        }
        assertNotNull(cpus.find("cpu-map"));
        FdtNode soc = nativeTree.find("soc");
        assertNotNull(soc);
        FdtNode pci = nativeTree.find("pci@30000000");
        assertNotNull(pci);
        assertTrue(pci.hasProp("ranges"));
        assertEquals(14 * 4, pci.prop("ranges").length);
        assertEquals("pci-host-ecam-generic", pci.propString("compatible"));
        FdtNode plic = nativeTree.find("plic@c000000");
        assertNotNull(plic);
        assertEquals(63, plic.propU32("riscv,ndev"));
        assertNotNull(nativeTree.find("serial@10000000"));
        assertNotNull(nativeTree.find("poweroff"));
        assertNotNull(nativeTree.find("reboot"));

        // Public build(Config) must take the native path and emit the same structure (rng-seed differs).
        byte[] viaPublic = DeviceTreeBuilder.build(c);
        assertTreesEqual(nativeTree, parseFdt(viaPublic), "");
    }

    @Test
    public void testNativePlicDispatchMipSyncAndSnapshot() throws Exception {
        Assume.assumeTrue("native library required", NativeLoader.isAvailable());
        Field handleField = PlicDevice.class.getDeclaredField("nativeHandle");
        handleField.setAccessible(true);

        PlicDevice plic = new PlicDevice(2);
        assertTrue("PlicDevice must use native handle when JNI available",
            handleField.getLong(plic) != 0L);
        CsrFile[] csrs = { new CsrFile(), new CsrFile() };
        plic.attachHartCsrs(0, csrs[0]);
        plic.attachHartCsrs(1, csrs[1]);
        final AtomicInteger wakes = new AtomicInteger();
        final long[] lastSet = { 0L };
        final long[] lastClear = { 0L };
        plic.setHartWakeListener(new PlicDevice.HartWakeListener() {
            @Override
            public void onHartIrq(int hartId, long setBits, long clearBits) {
                wakes.incrementAndGet();
                lastSet[0] = setBits;
                lastClear[0] = clearBits;
            }
        });

        plic.write32(5 * 4, 3);
        plic.write32(6 * 4, 7);
        plic.write32(0x2080L, (1 << 5) | (1 << 6));
        plic.write32(0x201000L, 1);
        long v0 = plic.getStateVersion();
        plic.setIrqLevel(5, true);
        plic.setIrqLevel(6, true);
        assertTrue(plic.getStateVersion() > v0);
        assertTrue(plic.isIrqPending(5));
        assertTrue(plic.isIrqPending(6));
        assertTrue(plic.hasPendingForContext(1));
        assertEquals(CsrFile.MIP_SEIP, plic.getPendingMipBitsForHart(0));
        assertEquals(CsrFile.MIP_SEIP, csrs[0].getMip() & CsrFile.MIP_SEIP);
        assertEquals(0L, csrs[1].getMip() & (CsrFile.MIP_MEIP | CsrFile.MIP_SEIP));
        assertTrue(wakes.get() > 0);
        assertTrue((lastSet[0] & CsrFile.MIP_SEIP) != 0L);

        assertEquals(6, plic.read32(0x201004L));
        assertFalse(plic.isIrqPending(6));
        assertTrue(plic.isIrqPending(5));
        assertEquals(CsrFile.MIP_SEIP, csrs[0].getMip() & CsrFile.MIP_SEIP);
        assertEquals(5, plic.read32(0x201004L));
        assertEquals(0L, csrs[0].getMip() & CsrFile.MIP_SEIP);

        // Complete while level still high must re-assert pending and re-notify SEIP.
        plic.write32(0x201004L, 6);
        assertTrue(plic.isIrqPending(6));
        assertEquals(CsrFile.MIP_SEIP, csrs[0].getMip() & CsrFile.MIP_SEIP);
        assertTrue((lastSet[0] & CsrFile.MIP_SEIP) != 0L);

        plic.setIrqLevel(6, false);
        assertFalse(plic.isIrqPending(6));
        assertEquals(0L, csrs[0].getMip() & CsrFile.MIP_SEIP);
        assertTrue((lastClear[0] & CsrFile.MIP_SEIP) != 0L);

        // Unsigned priority comparison in C core.
        plic.write32(4 * 4, 0xffff_ffff);
        plic.write32(0x2080L, (1 << 4) | (1 << 5));
        plic.write32(0x201000L, 0);
        plic.setIrqLevel(4, true);
        assertEquals(4, plic.read32(0x201004L));

        // Byte/halfword MMIO merge semantics.
        plic.write8(7 * 4 + 1, 0x12);
        plic.write8(7 * 4 + 3, 0x34);
        int p7 = plic.read32(7 * 4);
        assertEquals(0x12, (p7 >>> 8) & 0xff);
        assertEquals(0x34, (p7 >>> 24) & 0xff);
        assertEquals(0x1200, plic.read16(7 * 4) & 0xff00);

        // Complete the still-high claimed source 5 so it is pending again before snapshotting.
        plic.write32(0x201004L, 5);
        assertTrue(plic.isIrqPending(5));

        // NBT save/load round-trip through the native core.
        NBTTagCompound nbt = new NBTTagCompound();
        plic.save(nbt);
        PlicDevice restored = new PlicDevice(2);
        CsrFile rc = new CsrFile();
        restored.attachHartCsrs(0, rc);
        restored.load(nbt);
        assertEquals(plic.getStateVersion() > 0L, restored.getStateVersion() > 0L);
        assertEquals(plic.read32(5 * 4), restored.read32(5 * 4));
        assertEquals(plic.read32(7 * 4), restored.read32(7 * 4));
        assertTrue(restored.isIrqPending(5));
        assertTrue((rc.getMip() & CsrFile.MIP_SEIP) != 0L);

        restored.reset();
        assertEquals(0, restored.read32(5 * 4));
        assertFalse(restored.isIrqPending(5));
        assertEquals(0L, rc.getMip() & (CsrFile.MIP_MEIP | CsrFile.MIP_SEIP));
    }
}
