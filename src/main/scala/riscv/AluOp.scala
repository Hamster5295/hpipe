package hpipe.riscv

import chisel3._
import chisel3.util._

object AluOp extends ChiselEnum {
  val Add, Sll, Slt, Sltu, Xor, Srx, Or, And = Value
}
