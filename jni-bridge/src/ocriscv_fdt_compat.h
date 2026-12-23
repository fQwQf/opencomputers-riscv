/* Mod-side compatibility aliases for the pre-rebrand FDT builder. */
#ifndef OCRISCV_FDT_COMPAT_H
#define OCRISCV_FDT_COMPAT_H
#include "aerovm.h"
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

typedef aerovm_fdt_config_t ocriscv_fdt_config_t;
typedef aerovm_machine_t ocriscv_machine_t;
typedef aerovm_isa_config_t ocriscv_isa_config_t;
typedef aerovm_device_t ocriscv_device_t;
typedef struct ocriscv_fdt_writer ocriscv_fdt_writer_t;

#define OCRISCV_EXT_ZICBOZ          AEROVM_EXT_ZICBOZ
#define OCRISCV_FDT_VIRTIO_NET      AEROVM_FDT_VIRTIO_NET
#define OCRISCV_FDT_VIRTIO_CONSOLE  AEROVM_FDT_VIRTIO_CONSOLE
#define OCRISCV_FDT_VIRTIO_INPUT    AEROVM_FDT_VIRTIO_INPUT
#define OCRISCV_FDT_VIRTIO_GPU      AEROVM_FDT_VIRTIO_GPU
#define OCRISCV_FDT_GFX_ACCEL       AEROVM_FDT_GFX_ACCEL
#define OCRISCV_FDT_OC_BRIDGE       AEROVM_FDT_IPC_BRIDGE
#define OCRISCV_FDT_VIRTIO_SCSI     AEROVM_FDT_VIRTIO_SCSI
#define OCRISCV_FDT_VIRTIO_SOUND    AEROVM_FDT_VIRTIO_SOUND
#define OCRISCV_FDT_ISA_SB16        AEROVM_FDT_ISA_SB16
#define OCRISCV_FDT_EDK2            AEROVM_FDT_EDK2
#define OCRISCV_FDT_PFLASH          AEROVM_FDT_PFLASH
#define OCRISCV_FDT_FW_CFG          AEROVM_FDT_FW_CFG
#define OCRISCV_FDT_GOLDFISH_RTC    AEROVM_FDT_GOLDFISH_RTC
#define OCRISCV_FDT_PCI_ECAM        AEROVM_FDT_PCI_ECAM

#define ocriscv_num_harts                   aerovm_num_harts
#define ocriscv_is_hart_isa_customized      aerovm_is_hart_isa_customized
#define ocriscv_get_hart_isa                aerovm_get_hart_isa
#define ocriscv_format_isa_string           aerovm_format_isa_string
#define ocriscv_format_mmu_type             aerovm_format_mmu_type
#define ocriscv_machine_device_count        aerovm_machine_device_count
#define ocriscv_machine_device_at           aerovm_machine_device_at
#define ocriscv_machine_memory_region_count aerovm_machine_memory_region_count
#define ocriscv_machine_memory_region_at    aerovm_machine_memory_region_at

uint8_t *mod_fdt_build(const aerovm_fdt_config_t *c, size_t *out_len);
#endif
