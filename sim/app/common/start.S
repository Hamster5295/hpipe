.section entry, "ax"
.globl _start
.type _start, @function

_start:
  mv s0, zero
  la sp, _stack_pointer
  call main
  li t0, 0xf0000000
  sb a0, 0(t0)

.size _start, . - _start
