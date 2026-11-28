.option norvc
.section .text
.globl main
.type main, @function

main:
  li t0, 100
  li t1, 7
  li t2, 3
  li t3, -5
  li t4, 250

  li s0, 6
  li s1, 7
  mul s2, s0, s1
  addi zero, zero, 0
  mul s3, s0, s0
  li s4, 42
  bne s2, s4, fail_ctl_mul1
  li s4, 36
  bne s3, s4, fail_ctl_mul2

  div s2, t0, t1
  mul s3, t2, t3
  li s4, 14
  bne s2, s4, fail_ctl_div
  li s4, -15
  bne s3, s4, fail_ctl_mul3

  mul s2, t0, t1
  mul s3, t2, t3
  li s4, 700
  bne s2, s4, fail_mul1
  li s4, -15
  bne s3, s4, fail_mul2

  li s0, 0x10000
  li s1, 0x20000
  mulh s2, s0, s0
  mulh s3, s1, s1
  li s4, 1
  bne s2, s4, fail_mulh1
  li s4, 4
  bne s3, s4, fail_mulh2

  div s2, t0, t1
  div s3, t4, t1
  li s4, 14
  bne s2, s4, fail_div1
  li s4, 35
  bne s3, s4, fail_div2

  div s2, t0, t1
  rem s3, t0, t1
  li s4, 14
  bne s2, s4, fail_divrem1
  li s4, 2
  bne s3, s4, fail_divrem2

  rem s2, t0, t1
  rem s3, t4, t1
  li s4, 2
  bne s2, s4, fail_rem1
  li s4, 5
  bne s3, s4, fail_rem2

  li s0, -100
  div s2, s0, t1
  div s3, t4, t3
  li s4, -14
  bne s2, s4, fail_sdiv1
  li s4, -50
  bne s3, s4, fail_sdiv2

  li a0, 0
  ret

fail_ctl_mul1:
  li a0, 1
  ebreak
fail_ctl_mul2:
  li a0, 2
  ebreak
fail_ctl_div:
  li a0, 3
  ebreak
fail_ctl_mul3:
  li a0, 4
  ebreak
fail_mul1:
  li a0, 5
  ebreak
fail_mul2:
  li a0, 6
  ebreak
fail_mulh1:
  li a0, 7
  ebreak
fail_mulh2:
  li a0, 8
  ebreak
fail_div1:
  li a0, 9
  ebreak
fail_div2:
  li a0, 10
  ebreak
fail_divrem1:
  li a0, 11
  ebreak
fail_divrem2:
  li a0, 12
  ebreak
fail_rem1:
  li a0, 13
  ebreak
fail_rem2:
  li a0, 14
  ebreak
fail_sdiv1:
  li a0, 15
  ebreak
fail_sdiv2:
  li a0, 16
  ebreak

.size main, . - main
