#include "emu.h"
#include "peripheral.h"

void sim_write(uint32_t addr, uint8_t data) {
  if (addr == SIM_RESULT_BASE)
    emu_trap(data);
}

__attribute__((constructor)) void sim_init() {
  peripheral_t p = {.addr_h12 = SIM_RESULT_BASE >> 20,
                    .read = NULL,
                    .write = sim_write,
                    .step = NULL};
  peripheral_add(p);
}