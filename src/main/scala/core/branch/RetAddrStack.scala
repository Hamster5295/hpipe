package hpipe.branch

import chisel3._
import chisel3.util._
import hammer._
import hpipe._

trait HasRetAddrStackParameter {
  implicit val p: HPipeParameters
  val config = p.Branch.RetAddrStack
}

class RetAddrStackIO(implicit p: HPipeParameters) extends Bundle {
  val target = Valid(Addr())

  val writeFlags  = Input(new BranchFlags)
  val writeEnable = Input(Bool())
  val writeTarget = Input(Addr())
}

class RetAddrStack(implicit val p: HPipeParameters) extends Module
    with HasRetAddrStackParameter {
  val io = IO(new RetAddrStackIO)

  val stack = Reg(Vec(config.Depth, Addr()))
  val ptr   = RegZero(UInt(config.PtrWidth.W))

  def isEmpty = ptr === 0.U
  def isFull  = ptr === (config.Depth - 1).U

  val stackTop = ptr -% 1.U
  io.target.valid := !isEmpty
  io.target.bits  := stack(stackTop)

  // Write
  val push = io.writeFlags.isCall
  val pop  = io.writeFlags.isRet
  stack(ptr) := io.writeTarget

  ptr := MuxIf(
    !io.writeEnable   -> ptr,
    (push && !isFull) -> (ptr +% 1.U),
    (pop && !isEmpty) -> (ptr -% 1.U),
  )(ptr)
}
