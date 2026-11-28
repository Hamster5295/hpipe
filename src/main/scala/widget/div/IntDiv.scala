package hpipe.widget

import chisel3._
import chisel3.util._
import hammer._
import harith.uint.UIntSrt4Div
import hpipe._

class IntDivIO(width: Int) extends Bundle {
  val fire     = Input(Bool())
  val dividend = Input(UInt(width.W))
  val divisor  = Input(UInt(width.W))
  val signed   = Input(Bool())
  val clear    = Input(Bool())

  val busy      = Output(Bool())
  val done      = Output(Bool())
  val quotient  = Output(UInt(width.W))
  val remainder = Output(UInt(width.W))
}

class IntDiv(width: Int)(implicit p: HPipeParameters) extends Module {
  val io = IO(new IntDivIO(width))

  val inner = Module(new IntSrt4Div(width))
  io <> inner.io
}

trait IntDivBase {
  val io: IntDivIO
}
