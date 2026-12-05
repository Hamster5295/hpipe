#include "mem.h"
#include "debug.h"
#include "emu.h"
#include "peripheral.h"

uint8_t mem[MEM_SIZE];

/// Foundamental API

uint8_t *mem_ptr() { return mem; }

uint32_t mem_addr_trans(uint32_t addr) { return addr - RESET_VECTOR; }

uint32_t mem_read(uint32_t addr, bool *exception) {

  if (is_peripheral(addr)) {
    return peripheral_read(addr, exception);
  }

  uint32_t paddr = mem_addr_trans(addr);
  if (paddr >= MEM_SIZE) {
    ERR("Invalid memory read at 0x%08X: Out of range 0x%08X", addr,
        RESET_VECTOR + MEM_SIZE);
    *exception = true;
    return 0;
  }

  uint32_t result = mem[paddr + 3] << 24 | mem[paddr + 2] << 16 |
                    mem[paddr + 1] << 8 | mem[paddr];

  DBG("[Mem] R [0x%08X] -> 0x%08X", addr, result);

  return result;
}

void mem_write(uint32_t addr, uint32_t data, uint32_t mask, bool *exception) {

  if (is_peripheral(addr)) {
    for (int i = 0; i < 4; i++) {
      if ((mask >> i) & 0x1)
        peripheral_write(addr + i, 0xFF & (data >> i * 8), exception);
    }
    return;
  }

  uint32_t paddr = mem_addr_trans(addr);

  if (paddr >= MEM_SIZE) {
    ERR("Invalid memory write at 0x%08X: Out of range 0x%08X", addr,
        RESET_VECTOR + MEM_SIZE);
    *exception = true;
    return;
  }

  DBG("[Mem] W [0x%08X] <- 0x%08X", addr, data);

  for (int i = 0; i < 4; i++) {
    if ((mask >> i) & 0x1)
      mem[paddr + i] = 0xFF & (data >> i * 8);
  }
}

/// Memory Queue & Delays

#define MEM_INST_DELAY 1
#define MEM_READ_DELAY 1
#define MEM_WRITE_DELAY 1

read_resp_t inst_queue[MEM_INST_DELAY];
read_resp_t read_queue[MEM_READ_DELAY];
write_resp_t write_queue[MEM_WRITE_DELAY];

void read_queue_step(read_resp_t *queue, int delay) {
  for (int i = delay - 2; i >= 0; i--) {
    queue[i + 1] = queue[i];
  }
  queue[0].valid = false;
}

bool read_queue_req(read_resp_t *queue, uint32_t addr) {
  if (queue[0].valid)
    return false; // full

  bool excp;
  queue[0] = {.valid = true, .data = mem_read(addr, &excp), .excp = excp};
  return true;
}

bool read_queue_resp(read_resp_t *queue, int delay, read_resp_t *result) {
  if (!queue[delay - 1].valid)
    return false; // no output at queue head

  *result = queue[delay - 1];
  return true;
}

void write_queue_step(write_resp_t *queue, int delay) {
  for (int i = delay - 2; i >= 0; i--) {
    queue[i + 1] = queue[i];
  }
  queue[0].valid = false;
}

bool write_queue_req(write_resp_t *queue, uint32_t addr, uint32_t data,
                     uint32_t mask) {
  if (queue[0].valid)
    return false; // full

  bool excp;
  mem_write(addr, data, mask, &excp);
  queue[0] = {.valid = true, .excp = excp};
  return true;
}

bool write_queue_resp(write_resp_t *queue, int delay, write_resp_t *result) {
  if (!queue[delay - 1].valid)
    return false; // no output at queue head

  *result = queue[delay - 1];
  return true;
}

void mem_inst_step() { read_queue_step(inst_queue, MEM_INST_DELAY); }
bool mem_inst_req(uint32_t addr) { return read_queue_req(inst_queue, addr); }
bool mem_inst_resp(read_resp_t *result) {
  return read_queue_resp(inst_queue, MEM_INST_DELAY, result);
}

void mem_read_step() { read_queue_step(read_queue, MEM_READ_DELAY); }
bool mem_read_req(uint32_t addr) { return read_queue_req(read_queue, addr); }
bool mem_read_resp(read_resp_t *result) {
  return read_queue_resp(read_queue, MEM_READ_DELAY, result);
}

void mem_write_step() { write_queue_step(write_queue, MEM_WRITE_DELAY); }
bool mem_write_req(uint32_t addr, uint32_t data, uint32_t mask) {
  return write_queue_req(write_queue, addr, data, mask);
}
bool mem_write_resp(write_resp_t *result) {
  return write_queue_resp(write_queue, MEM_WRITE_DELAY, result);
}
