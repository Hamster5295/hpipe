    .section .text
    .globl main
main:
    la      a0, digits
    la      a3, outbuf
    li      a2, 10
    li      t2, 1000

outer:
    li      a1, 0x12345678
    la      a0, digits
    la      a3, outbuf
    li      t1, 10

inner:
    lbu     a4, 0(a0)
    divu    a1, a1, a2
    sb      a4, 0(a3)
    addi    a0, a0, 1
    addi    a3, a3, 1
    addi    t1, t1, -1
    bnez    t1, inner

    bnez    a1, fail
    addi    t2, t2, -1
    bnez    t2, outer

    li      a0, 0
    call    stop

fail:
    li      a0, 1
    call    stop

    .section .rodata
digits:
    .ascii "0123456789abcdef"

    .section .bss
    .balign 4
outbuf:
    .space 32