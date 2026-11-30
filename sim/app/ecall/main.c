#include "common.h"
#include "hprintf.h"
#include "intrinsic.h"

// A trap handler never returns through the compiler-generated epilogue, so the
// frame has to be unwound by hand before executing MRET.
void handler_body(void) {
  hprintf("This is handler!\n");

  int cause = 0;
  CSRRW(cause, mcause, cause);
  hprintf("mcause = %d\n", cause);
}

__attribute__((naked, aligned(4))) void handler(void) {
  asm volatile(
      "addi sp, sp, -16\n"
      "sw ra, 12(sp)\n"
      "sw a0, 8(sp)\n"
      "call handler_body\n"
      "lw a0, 8(sp)\n"
      "lw ra, 12(sp)\n"
      "addi sp, sp, 16\n"
      "csrr t0, mepc\n"
      "addi t0, t0, 4\n"
      "csrw mepc, t0\n"
      "mret\n");
}

int main() {
  CSRW(mtvec, handler);
  ECALL();
  hprintf("Back to main! \n");
  return 0;
}
