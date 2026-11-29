package hpipe.riscv

import chisel3._
import chisel3.util._

object CsrOp extends ChiselEnum {
  val Rw     = Value(1.U)
  val Rs, Rc = Value
}
