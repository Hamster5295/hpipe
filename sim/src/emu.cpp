#include "emu.h"
#include "debug.h"
#include "difftest.h"
#include "gdb.h"
#include "mem.h"
#include "peripheral.h"
#include <stdint.h>
#include <stdio.h>
#include <unistd.h>

extern "C" {
#include "gdbstub.h"
}

using namespace std;

#ifdef ENABLE_TRACE

#include "verilated_fst_c.h"

VerilatedFstC *tfp;
#define TRACE()                                                                \
  do {                                                                         \
    tfp->dump(ctx->time());                                                    \
  } while (0)

#else

#define TRACE()

#endif

// Internal states
VerilatedContext *ctx;
VHPipe *cpu;
bool inited = false;

// Return Value
bool trapped = false;
int ret = 0;

// Performances
int cycles = 0, branch = 0, branchMiss = 0;
uint64_t max_cycles = -1;

// Controls
bool halted = false, shutdown = false;

bool exec() {

  cpu->clock = 1;

  cpu->eval();
  ctx->timeInc(1);
  TRACE();

  cpu->clock = 0;

  read_resp_t read_resp = {};
  write_resp_t write_resp = {};

  // The signals will interact
  // So we give all first, then eval()
  cpu->io_inst_resp_valid = mem_inst_resp(&read_resp);
  cpu->io_inst_resp_bits_data = read_resp.data;
  cpu->io_inst_resp_bits_excp = read_resp.excp;

  cpu->io_read_resp_valid = mem_read_resp(&read_resp);
  cpu->io_read_resp_bits_data = read_resp.data;
  cpu->io_read_resp_bits_excp = read_resp.excp;

  cpu->io_write_resp_valid = mem_write_resp(&write_resp);
  cpu->io_write_resp_bits_excp = write_resp.excp;

  cpu->eval();
  if (cpu->io_inst_resp_valid && cpu->io_inst_resp_ready)
    mem_inst_step();
  if (cpu->io_read_resp_valid && cpu->io_read_resp_ready)
    mem_read_step();
  if (cpu->io_write_resp_valid && cpu->io_write_resp_ready)
    mem_write_step();

  if (cpu->io_inst_req_valid && inited) {
    cpu->io_inst_req_ready = mem_inst_req(cpu->io_inst_req_bits_addr);
  } else {
    cpu->io_inst_req_ready = false;
  }

  if (cpu->io_read_req_valid && inited) {
    cpu->io_read_req_ready = mem_read_req(cpu->io_read_req_bits_addr);
  } else {
    cpu->io_read_req_ready = false;
  }

  if (cpu->io_write_req_valid && inited) {
    cpu->io_write_req_ready =
        mem_write_req(cpu->io_write_req_bits_addr, cpu->io_write_req_bits_data,
                      cpu->io_write_req_bits_mask);
  } else {
    cpu->io_write_req_ready = false;
  }

  peripheral_step(cpu);

  if (cpu->io_sim_branch)
    branch++;
  if (cpu->io_sim_branchMiss)
    branchMiss++;

  cpu->eval();
  ctx->timeInc(1);
  TRACE();

  cycles++;

  return cpu->io_sim_retire_valid;
}

bool step(int n) {
  for (int i = 0; i < n; i++) {
    int cnt = 0;
    bool retire;
    do {
      retire = exec();
      if (cnt++ >= MAX_CYCLE_PER_INST) {
        ERR("No valid inst retired aftere %d cycles, stopping",
            MAX_CYCLE_PER_INST);
        return false;
      }
    } while (!retire);
    DBG("Step Retring 0x%08X", cpu->io_sim_retire_pc);
    DBG("Exec %d times", cnt);
  }

  if (cycles + n >= max_cycles) {
    INFO("Max cycles %lu reached, stopping", max_cycles);
    return false;
  }

  return true;
}

VHPipe *emu_cpu() { return cpu; }

void emu_run(char *file) {
  FILE *fp = fopen(file, "r");
  if (fp == NULL) {
    ERR("Image '%s' not found", file);
    ret = 1;
    return;
  }

  fseek(fp, 0L, SEEK_END);
  int size = ftell(fp);

  if (size > MEM_SIZE) {
    ERR("Image '%s' has size %d > mem size %d", file, size, MEM_SIZE);
    ret = 1;
    return;
  }

  fseek(fp, 0L, SEEK_SET);
  fread(mem_ptr(), size, 1, fp);
  INFO("Image Loaded");
  fclose(fp);

  if (diff_enabled()) {
    diff_mem_write(RESET_VECTOR, mem_ptr(), size);
    INFO("[DIFF] Memory Synchronized");
  }

  while (true) {
    if (!step(1) || shutdown) {
      ret = 1;
      break;
    }

    if (trapped)
      break;

    if (diff_enabled()) {
      if (diff_cmp()) {
        ret = 1;
        ERR("[DIFF] FAILED @pc=0x%08X", cpu->io_sim_retire_pc);
        break;
      }
      diff_step();
    }
  }

  INFO("Emulator Stopped");
}

struct target_ops emu_init(char *fst, uint64_t cycles, bool difftest) {
  ctx = new VerilatedContext;
  cpu = new VHPipe(ctx);

  max_cycles = cycles;

  if (difftest) {
    diff_init();
  }

#ifdef ENABLE_TRACE
  tfp = new VerilatedFstC;
  ctx->traceEverOn(true);
  cpu->trace(tfp, 99);

  fst = fst != NULL ? fst : (char *)"build/emu.fst";
  tfp->open(fst);
  INFO("FST waveform will be saved at '" ANSI_FG_WHITE "%s" ANSI_NONE "'", fst);
#endif

  // Reset
  cpu->reset = 0;
  exec();

  cpu->reset = 1;
  exec();

  cpu->reset = 0;
  inited = true;

  return gdb_get_ops();
}

void emu_shutdown() { shutdown = true; }

int emu_cleanup() {
  halted = true;
#ifdef ENABLE_TRACE
  ctx->timeInc(1);
  TRACE();
  tfp->flush();
  tfp->close();
#endif

  long csr_cycle =
      ((long)cpu->io_sim_csrs_cycleh << 32) | cpu->io_sim_csrs_cycle;
  long csr_instret =
      ((long)cpu->io_sim_csrs_instreth << 32) | cpu->io_sim_csrs_instret;
  INFO(ANSI_FG_WHITE "Inst per Cycle = %ld / %ld = %f" ANSI_NONE, csr_instret,
       csr_cycle, (float)csr_instret / csr_cycle);
  INFO(ANSI_FG_WHITE "Branch Miss    = %d / %d = %f" ANSI_NONE, branchMiss,
       branch, (float)branchMiss / branch);
  return ret;
}

int emu_get_cycles() { return cycles; }

bool emu_step(int n) { return step(n); }

void emu_trap(int code) {
  ret = code;
  trapped = true;

  if (code) {
    ERR("Simulation FAILED at 0x%08X", cpu->io_sim_retire_pc);
  } else
    INFO(ANSI_FG_GREEN "Simulation PASSED at 0x%08X" ANSI_NONE,
         cpu->io_sim_retire_pc);
}

bool emu_is_trapped() { return trapped; }

bool emu_get_halt() { return halted; }

void emu_set_halt(bool halt) { halted = halt; }

uint32_t emu_reg(int addr) {

  if (addr == 0) {
    return 0;
  }

  switch (addr) {
#define REG(no)                                                                \
  case (no + 1):                                                               \
    return cpu->io_sim_regs_##no;                                              \
    break

    REGS

#undef REG
  }

  return 0;
}

uint32_t emu_pc() { return cpu->io_sim_retire_pc; }
