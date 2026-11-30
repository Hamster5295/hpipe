#ifndef __EMU_H
#define __EMU_H

#include "VHPipe.h"
#include <stdint.h>

#define MAX_CYCLE_PER_INST 48

#define RESET_VECTOR 0x80000000

#define REGS                                                                   \
  REG(0);                                                                      \
  REG(1);                                                                      \
  REG(2);                                                                      \
  REG(3);                                                                      \
  REG(4);                                                                      \
  REG(5);                                                                      \
  REG(6);                                                                      \
  REG(7);                                                                      \
  REG(8);                                                                      \
  REG(9);                                                                      \
  REG(10);                                                                     \
  REG(11);                                                                     \
  REG(12);                                                                     \
  REG(13);                                                                     \
  REG(14);                                                                     \
  REG(15);                                                                     \
  REG(16);                                                                     \
  REG(17);                                                                     \
  REG(18);                                                                     \
  REG(19);                                                                     \
  REG(20);                                                                     \
  REG(21);                                                                     \
  REG(22);                                                                     \
  REG(23);                                                                     \
  REG(24);                                                                     \
  REG(25);                                                                     \
  REG(26);                                                                     \
  REG(27);                                                                     \
  REG(28);                                                                     \
  REG(29);                                                                     \
  REG(30);

struct target_ops emu_init(char *fst, uint64_t max_cycles, bool difftest);
void emu_run(char *file);
void emu_shutdown();
int emu_cleanup();
int emu_get_cycles();

bool emu_step(int n);
void emu_trap(int result);
bool emu_is_trapped();
void emu_set_halt(bool halt);
bool emu_get_halt();

uint32_t emu_reg(int addr);
uint32_t emu_pc();

VHPipe *emu_cpu();

#endif