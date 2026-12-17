package com.ocriscv.platform;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.ocriscv.cpu.CsrFile;
import com.ocriscv.cpu.RamMemory;
import com.ocriscv.cpu.RiscVCpu;

/**
 * Coverage for SBI v2.0 PMU, SUSP, and conformance edge cases (HSM/sPI/RFNC/SRST).
 */
public class SbiExtensionsTest {

    private static final class Fixture {

        final RamMemory ram;
        final PhysicalBus bus;
        final ClintDevice clint;
        final Uart16550Device uart;
        final SbiHandler sbi;
        final RiscVCpu cpu;

        Fixture() {
            this.ram = new RamMemory(RamMemory.RAM_BASE, 256 * 1024);
            this.bus = new PhysicalBus(ram);
            this.clint = new ClintDevice();
            this.uart = new Uart16550Device();
            this.sbi = new SbiHandler(clint, uart);
            this.cpu = new RiscVCpu(bus);
            this.cpu.reset(ram.getBaseAddress());
        }

        SbiHandler.Action call(long eid, long fid, long a0, long a1, long a2, long a3, long a4) {
            cpu.setReg(RiscVCpu.REG_A7, eid);
            cpu.setReg(RiscVCpu.REG_A6, fid);
            cpu.setReg(RiscVCpu.REG_A0, a0);
            cpu.setReg(RiscVCpu.REG_A1, a1);
            cpu.setReg(RiscVCpu.REG_A2, a2);
            cpu.setReg(RiscVCpu.REG_A3, a3);
            cpu.setReg(RiscVCpu.REG_A4, a4);
            return sbi.handle(cpu);
        }

        long callA0(long eid, long fid, long a0, long a1, long a2, long a3, long a4) {
            call(eid, fid, a0, a1, a2, a3, a4);
            return cpu.getReg(RiscVCpu.REG_A0);
        }

        long callA1(long eid, long fid, long a0, long a1, long a2, long a3, long a4) {
            call(eid, fid, a0, a1, a2, a3, a4);
            return cpu.getReg(RiscVCpu.REG_A1);
        }
    }

    private static final class RecordingHost implements SbiHandler.SmpHost {

        int numHarts = 2;
        int hartStartCalls;
        int hartSuspendCalls;
        int suspCalls;
        long lastSuspendType;
        long lastResumeAddr;
        long lastOpaque;
        long lastStartAddr;

        @Override
        public int getNumHarts() {
            return numHarts;
        }

        @Override
        public long hartStart(int callingHart, long targetHartId, long startAddr, long opaque) {
            hartStartCalls++;
            lastStartAddr = startAddr;
            return SbiHandler.SBI_SUCCESS;
        }

        @Override
        public long hartStop(int callingHart) {
            return SbiHandler.SBI_SUCCESS;
        }

        @Override
        public long hartGetStatus(long targetHartId) {
            return SbiHandler.HSM_STATE_STARTED;
        }

        @Override
        public long hartSuspend(int callingHart, long suspendType, long resumeAddr, long opaque) {
            hartSuspendCalls++;
            lastSuspendType = suspendType;
            lastResumeAddr = resumeAddr;
            lastOpaque = opaque;
            return SbiHandler.SBI_SUCCESS;
        }

        @Override
        public long sendIpi(int callingHart, long hartMask, long hartMaskBase) {
            return SbiHandler.SBI_SUCCESS;
        }

        @Override
        public long remoteFenceI(int callingHart, long hartMask, long hartMaskBase) {
            return SbiHandler.SBI_SUCCESS;
        }

        @Override
        public long remoteSfenceVma(int callingHart, long hartMask, long hartMaskBase, long startAddr, long size) {
            return SbiHandler.SBI_SUCCESS;
        }

        @Override
        public long suspSuspend(int callingHart, long suspendType, long resumeAddr, long opaque) {
            suspCalls++;
            lastSuspendType = suspendType;
            lastResumeAddr = resumeAddr;
            lastOpaque = opaque;
            return SbiHandler.SBI_SUCCESS;
        }
    }

    @Test
    public void testPmuCountersAndEvents() throws Exception {
        Fixture f = new Fixture();
        assertEquals(1L, f.callA1(SbiHandler.EID_BASE, 3L, SbiHandler.EID_PMU, 0L, 0L, 0L, 0L));
        assertEquals(1L, f.callA1(SbiHandler.EID_BASE, 3L, SbiHandler.EID_SUSP, 0L, 0L, 0L, 0L));

        f.call(SbiHandler.EID_PMU, SbiHandler.PMU_FID_NUM_COUNTERS, 0L, 0L, 0L, 0L, 0L);
        assertEquals(SbiHandler.SBI_SUCCESS, f.cpu.getReg(RiscVCpu.REG_A0));
        assertEquals(SbiHandler.PMU_COUNTER_COUNT, f.cpu.getReg(RiscVCpu.REG_A1));

        f.call(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_GET_INFO, 0L, 0L, 0L, 0L, 0L);
        assertEquals(CsrFile.CSR_CYCLE | (63L << 12), f.cpu.getReg(RiscVCpu.REG_A1));
        f.call(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_GET_INFO, 1L, 0L, 0L, 0L, 0L);
        assertEquals(CsrFile.CSR_TIME | (63L << 12), f.cpu.getReg(RiscVCpu.REG_A1));
        f.call(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_GET_INFO, 2L, 0L, 0L, 0L, 0L);
        assertEquals(CsrFile.CSR_INSTRET | (63L << 12), f.cpu.getReg(RiscVCpu.REG_A1));
        f.call(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_GET_INFO, SbiHandler.PMU_FW_COUNTER_BASE, 0L, 0L, 0L, 0L);
        assertEquals((63L << 12) | (1L << 63), f.cpu.getReg(RiscVCpu.REG_A1));
        assertEquals(SbiHandler.SBI_ERR_INVALID_PARAM,
            f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_GET_INFO, SbiHandler.PMU_COUNTER_COUNT, 0L, 0L, 0L, 0L));

        // Hardware counter 0 (CPU cycles) configuration, start with initial value, and stop.
        assertEquals(SbiHandler.SBI_SUCCESS,
            f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_CFG_MATCH, 0L, 1L,
                SbiHandler.PMU_CFG_FLAG_CLEAR_VALUE, SbiHandler.PMU_HW_EVENT_CPU_CYCLES, 0L));
        assertEquals(0L, f.cpu.getReg(RiscVCpu.REG_A1));
        assertEquals(SbiHandler.SBI_SUCCESS,
            f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_START, 0L, 1L,
                SbiHandler.PMU_START_FLAG_SET_INIT_VALUE, 100L, 0L));
        // The ECALL itself retires once after the SBI call returns.
        assertEquals(101L, f.cpu.getCsrs().getMcycle());
        for (int i = 0; i < 5; i++) {
            f.cpu.getCsrs().incrementRetired();
        }
        assertEquals(106L, f.cpu.getCsrs().getMcycle());
        assertEquals(SbiHandler.SBI_SUCCESS,
            f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_STOP, 0L, 1L, 0L, 0L, 0L));
        assertEquals(SbiHandler.SBI_ERR_INVALID_PARAM,
            f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_FW_READ, 0L, 0L, 0L, 0L, 0L));

        // Hardware counter 2 (instructions).
        assertEquals(SbiHandler.SBI_SUCCESS,
            f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_CFG_MATCH, 0L, 1L << 2, 0L,
                SbiHandler.PMU_HW_EVENT_INSTRUCTIONS, 0L));
        assertEquals(2L, f.cpu.getReg(RiscVCpu.REG_A1));
        assertEquals(SbiHandler.SBI_SUCCESS,
            f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_START, 0L, 1L << 2,
                SbiHandler.PMU_START_FLAG_SET_INIT_VALUE, 7L, 0L));
        assertEquals(8L, f.cpu.getCsrs().getMinstret());
        for (int i = 0; i < 3; i++) {
            f.cpu.getCsrs().incrementRetired();
        }
        assertEquals(11L, f.cpu.getCsrs().getMinstret());
        assertEquals(SbiHandler.SBI_ERR_NOT_SUPPORTED,
            f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_CFG_MATCH, 0L, 1L, 0L, 5L, 0L));
        assertEquals(SbiHandler.SBI_ERR_INVALID_PARAM,
            f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_CFG_MATCH, 0L, 0L, 0L, 0L, 0L));
        assertEquals(SbiHandler.SBI_ERR_INVALID_PARAM,
            f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_CFG_MATCH, 0L, 1L << 12, 0L, 0L, 0L));
        assertEquals(SbiHandler.SBI_ERR_NOT_SUPPORTED,
            f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_SNAPSHOT_SET_SHMEM, 0L, 0L, 0L, 0L, 0L));

        // Firmware event SET_TIMER on the first firmware counter.
        long fwMask = (1L << SbiHandler.PMU_FW_COUNTER_COUNT) - 1L;
        long setTimerEvent = (SbiHandler.PMU_EVENT_TYPE_FW << SbiHandler.PMU_EVENT_TYPE_SHIFT)
            | SbiHandler.PMU_FW_EVENT_SET_TIMER;
        assertEquals(SbiHandler.SBI_SUCCESS,
            f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_CFG_MATCH, SbiHandler.PMU_FW_COUNTER_BASE, fwMask,
                SbiHandler.PMU_CFG_FLAG_CLEAR_VALUE | SbiHandler.PMU_CFG_FLAG_AUTO_START, setTimerEvent, 0L));
        long setTimerCounter = f.cpu.getReg(RiscVCpu.REG_A1);
        assertEquals(SbiHandler.PMU_FW_COUNTER_BASE, setTimerCounter);
        f.call(SbiHandler.EID_LEGACY_SET_TIMER, 0L, 100L, 0L, 0L, 0L, 0L);
        assertEquals(SbiHandler.SBI_SUCCESS, f.cpu.getReg(RiscVCpu.REG_A0));
        f.call(SbiHandler.EID_TIME, 0L, 200L, 0L, 0L, 0L, 0L);
        assertEquals(SbiHandler.SBI_SUCCESS, f.cpu.getReg(RiscVCpu.REG_A0));
        assertEquals(2L,
            f.callA1(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_FW_READ, setTimerCounter, 0L, 0L, 0L, 0L));

        // IPI sent/received firmware events.
        long ipiSentEvent = (SbiHandler.PMU_EVENT_TYPE_FW << SbiHandler.PMU_EVENT_TYPE_SHIFT)
            | SbiHandler.PMU_FW_EVENT_IPI_SENT;
        long ipiRecvEvent = (SbiHandler.PMU_EVENT_TYPE_FW << SbiHandler.PMU_EVENT_TYPE_SHIFT)
            | SbiHandler.PMU_FW_EVENT_IPI_RECEIVED;
        f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_CFG_MATCH, SbiHandler.PMU_FW_COUNTER_BASE, fwMask,
            SbiHandler.PMU_CFG_FLAG_CLEAR_VALUE | SbiHandler.PMU_CFG_FLAG_AUTO_START, ipiSentEvent, 0L);
        long sentCounter = f.cpu.getReg(RiscVCpu.REG_A1);
        f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_CFG_MATCH, SbiHandler.PMU_FW_COUNTER_BASE, fwMask,
            SbiHandler.PMU_CFG_FLAG_CLEAR_VALUE | SbiHandler.PMU_CFG_FLAG_AUTO_START, ipiRecvEvent, 0L);
        long recvCounter = f.cpu.getReg(RiscVCpu.REG_A1);
        assertEquals(SbiHandler.SBI_SUCCESS,
            f.callA0(SbiHandler.EID_SPI, 0L, 1L, 0L, 0L, 0L, 0L));
        assertEquals(1L, f.callA1(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_FW_READ, sentCounter, 0L, 0L, 0L, 0L));
        assertEquals(1L, f.callA1(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_FW_READ, recvCounter, 0L, 0L, 0L, 0L));

        // 64-bit firmware value split read, stop+reset frees the counter, SKIP_MATCH picks another.
        long fenceEvent = (SbiHandler.PMU_EVENT_TYPE_FW << SbiHandler.PMU_EVENT_TYPE_SHIFT)
            | SbiHandler.PMU_FW_EVENT_FENCE_I_SENT;
        assertEquals(SbiHandler.SBI_SUCCESS,
            f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_CFG_MATCH, SbiHandler.PMU_FW_COUNTER_BASE, fwMask,
                SbiHandler.PMU_CFG_FLAG_CLEAR_VALUE, fenceEvent, 0L));
        long fenceCounter = f.cpu.getReg(RiscVCpu.REG_A1);
        assertEquals(SbiHandler.SBI_SUCCESS,
            f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_START, fenceCounter, 1L,
                SbiHandler.PMU_START_FLAG_SET_INIT_VALUE, 0x1_0000_0002L, 0L));
        assertEquals(0x1_0000_0002L,
            f.callA1(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_FW_READ, fenceCounter, 0L, 0L, 0L, 0L));
        assertEquals(1L,
            f.callA1(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_FW_READ_HI, fenceCounter, 0L, 0L, 0L, 0L));
        assertEquals(SbiHandler.SBI_SUCCESS,
            f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_STOP, fenceCounter, 1L,
                SbiHandler.PMU_STOP_FLAG_RESET, 0L, 0L));
        assertEquals(0L,
            f.callA1(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_FW_READ, fenceCounter, 0L, 0L, 0L, 0L));

        // Reuse freed counter without SKIP_MATCH; SKIP_MATCH must choose another free counter.
        assertEquals(SbiHandler.SBI_SUCCESS,
            f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_CFG_MATCH, SbiHandler.PMU_FW_COUNTER_BASE, fwMask,
                0L, setTimerEvent, 0L));
        assertEquals(setTimerCounter, f.cpu.getReg(RiscVCpu.REG_A1));
        assertEquals(SbiHandler.SBI_SUCCESS,
            f.callA0(SbiHandler.EID_PMU, SbiHandler.PMU_FID_COUNTER_CFG_MATCH, SbiHandler.PMU_FW_COUNTER_BASE, fwMask,
                SbiHandler.PMU_CFG_FLAG_SKIP_MATCH, setTimerEvent, 0L));
        long secondSetTimerCounter = f.cpu.getReg(RiscVCpu.REG_A1);
        assertEquals(SbiHandler.SBI_SUCCESS, f.cpu.getReg(RiscVCpu.REG_A0));
        assertTrue(secondSetTimerCounter >= SbiHandler.PMU_FW_COUNTER_BASE
            && secondSetTimerCounter < SbiHandler.PMU_COUNTER_COUNT && secondSetTimerCounter != setTimerCounter);
    }

    @Test
    public void testHsmSuspConformanceAndPcOverride() throws Exception {
        Fixture f = new Fixture();
        long basePc = f.ram.getBaseAddress();
        long resumeAddr = basePc + 0x200L;

        f.cpu.setPc(basePc + 0x100L);
        f.cpu.setPrivilege(RiscVCpu.PRIV_S);
        assertEquals(SbiHandler.Action.CONTINUE,
            f.call(SbiHandler.EID_HSM, 3L, SbiHandler.SUSP_SUSPEND_TYPE_RETENTIVE, 0L, 0L, 0L, 0L));
        assertEquals(SbiHandler.SBI_SUCCESS, f.cpu.getReg(RiscVCpu.REG_A0));
        assertEquals(basePc + 0x104L, f.cpu.getPc());

        f.cpu.setPc(basePc + 0x100L);
        assertEquals(SbiHandler.Action.CONTINUE,
            f.call(SbiHandler.EID_HSM, 3L, SbiHandler.SUSP_SUSPEND_TYPE_NON_RETENTIVE, resumeAddr, 0x1234L, 0L, 0L));
        assertEquals(resumeAddr, f.cpu.getPc());
        assertEquals(RiscVCpu.PRIV_S, f.cpu.getPrivilege());
        assertEquals(0L, f.cpu.getReg(RiscVCpu.REG_A0));
        assertEquals(0x1234L, f.cpu.getReg(RiscVCpu.REG_A1));

        f.cpu.setPc(basePc + 0x100L);
        assertEquals(SbiHandler.SBI_ERR_NOT_SUPPORTED,
            f.callA0(SbiHandler.EID_HSM, 3L, 1L, 0L, 0L, 0L, 0L));
        assertEquals(SbiHandler.SBI_ERR_INVALID_PARAM,
            f.callA0(SbiHandler.EID_HSM, 3L, 0x1_0000_0000L, 0L, 0L, 0L, 0L));
        assertEquals(SbiHandler.SBI_ERR_INVALID_ADDRESS,
            f.callA0(SbiHandler.EID_HSM, 3L, SbiHandler.SUSP_SUSPEND_TYPE_NON_RETENTIVE, resumeAddr + 1L, 0L, 0L, 0L));
        assertEquals(SbiHandler.SBI_ERR_INVALID_ADDRESS,
            f.callA0(SbiHandler.EID_HSM, 3L, SbiHandler.SUSP_SUSPEND_TYPE_NON_RETENTIVE, basePc + 0x100000L, 0L, 0L, 0L));

        // SUSP extension: same retentive/non-retentive semantics and argument validation.
        f.cpu.setPc(basePc + 0x100L);
        assertEquals(SbiHandler.Action.CONTINUE,
            f.call(SbiHandler.EID_SUSP, 0L, SbiHandler.SUSP_SUSPEND_TYPE_RETENTIVE, 0L, 0L, 0L, 0L));
        assertEquals(SbiHandler.SBI_SUCCESS, f.cpu.getReg(RiscVCpu.REG_A0));
        assertEquals(basePc + 0x104L, f.cpu.getPc());

        f.cpu.setPc(basePc + 0x100L);
        assertEquals(SbiHandler.Action.CONTINUE,
            f.call(SbiHandler.EID_SUSP, 0L, SbiHandler.SUSP_SUSPEND_TYPE_NON_RETENTIVE, resumeAddr, 0x55L, 0L, 0L));
        assertEquals(resumeAddr, f.cpu.getPc());
        assertEquals(RiscVCpu.PRIV_S, f.cpu.getPrivilege());
        assertEquals(0x55L, f.cpu.getReg(RiscVCpu.REG_A1));
        assertEquals(SbiHandler.SBI_ERR_NOT_SUPPORTED,
            f.callA0(SbiHandler.EID_SUSP, 1L, 0L, 0L, 0L, 0L, 0L));
        assertEquals(SbiHandler.SBI_ERR_NOT_SUPPORTED,
            f.callA0(SbiHandler.EID_SUSP, 0L, 2L, 0L, 0L, 0L, 0L));

        RecordingHost host = new RecordingHost();
        f.sbi.setSmpHost(host);
        f.call(SbiHandler.EID_HSM, 3L, SbiHandler.SUSP_SUSPEND_TYPE_RETENTIVE, 0L, 7L, 0L, 0L);
        assertEquals(1, host.hartSuspendCalls);
        f.call(SbiHandler.EID_SUSP, 0L, SbiHandler.SUSP_SUSPEND_TYPE_RETENTIVE, 0L, 9L, 0L, 0L);
        assertEquals(1, host.suspCalls);
        assertEquals(9L, host.lastOpaque);

        // HSM start alignment is validated before reaching the host.
        assertEquals(SbiHandler.SBI_ERR_INVALID_ADDRESS,
            f.callA0(SbiHandler.EID_HSM, 0L, 1L, basePc + 2L, 0L, 0L, 0L));
        assertEquals(0, host.hartStartCalls);
        assertEquals(SbiHandler.SBI_ERR_INVALID_ADDRESS,
            f.callA0(SbiHandler.EID_HSM, 0L, 1L, 0L, 0L, 0L, 0L));
        assertEquals(0, host.hartStartCalls);
        assertEquals(SbiHandler.SBI_SUCCESS,
            f.callA0(SbiHandler.EID_HSM, 0L, 1L, basePc + 0x200L, 0L, 0L, 0L));
        assertEquals(1, host.hartStartCalls);

        // sPI/RFNC/sPI mask validation and RFNC ASID/HFENCE function IDs.
        assertEquals(SbiHandler.SBI_ERR_INVALID_PARAM,
            f.callA0(SbiHandler.EID_SPI, 0L, 1L, 5L, 0L, 0L, 0L));
        assertEquals(SbiHandler.SBI_SUCCESS,
            f.callA0(SbiHandler.EID_SPI, 0L, 1L << 2, 0L, 0L, 0L, 0L));
        assertEquals(SbiHandler.SBI_SUCCESS,
            f.callA0(SbiHandler.EID_SPI, 0L, 1L << 1, 0L, 0L, 0L, 0L));
        assertEquals(SbiHandler.SBI_ERR_INVALID_PARAM,
            f.callA0(SbiHandler.EID_RFNC, 1L, 1L, 5L, 0L, 0L, 0L));
        assertEquals(SbiHandler.SBI_SUCCESS,
            f.callA0(SbiHandler.EID_RFNC, 2L, 1L, 0L, 0L, 0L, 0x1234L));
        assertEquals(SbiHandler.FenceKind.SFENCE_VMA, f.sbi.consumeLastFenceKind());
        for (long fid = 3L; fid <= 6L; fid++) {
            assertEquals(SbiHandler.SBI_SUCCESS,
                f.callA0(SbiHandler.EID_RFNC, fid, 1L, 0L, 0L, 0L, 0x77L));
            assertEquals(SbiHandler.FenceKind.SFENCE_VMA, f.sbi.consumeLastFenceKind());
        }

        // SRST reset reason validation.
        assertEquals(SbiHandler.SBI_ERR_INVALID_PARAM,
            f.callA0(SbiHandler.EID_SRST, 0L, SbiHandler.SRST_TYPE_SHUTDOWN, 2L, 0L, 0L, 0L));
        assertEquals(SbiHandler.Action.SHUTDOWN,
            f.call(SbiHandler.EID_SRST, 0L, SbiHandler.SRST_TYPE_SHUTDOWN, SbiHandler.SRST_REASON_SYSTEM_FAILURE, 0L,
                0L, 0L));
    }
}
