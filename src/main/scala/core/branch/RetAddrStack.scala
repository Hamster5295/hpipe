package hpipe.branch

import chisel3._
import chisel3.util._
import hammer._
import hpipe._

class RetAddrStackWritePort(implicit p: HPipeParameters) extends Bundle {
  val target = Addr()
  val flags  = new BranchFlags
}

class RetAddrStackIO(implicit p: HPipeParameters) extends Bundle {
  val read  = Valid(Addr())
  val write = Flipped(Valid(new BranchInfo))
}

class RetAddrStack(implicit p: HPipeParameters) extends Module {
  val io = IO(new RetAddrStackIO)

  val param = p.Branch.RetAddrStack
  require(isPow2(param.Depth), "The depth of RAS should be power of 2!")

  val mem = SyncReadMem(param.Depth, Addr())
  val ptr = RegZero(UInt((log2Ceil(param.Depth) + 1).W))

  def isEmpty = ptr === 0.U
  def isFull  = ptr.msb()

  io.read.valid := RegNxt(!isEmpty)
  io.read.bits  := mem.read(ptr -% 1.U)

  val push = io.write.bits.flags.isCall && !isFull
  val pop  = io.write.bits.flags.isRet && !isEmpty

  ptr := MuxIf(
    !io.write.valid -> ptr,
    push            -> (ptr +% 1.U),
    pop             -> (ptr -% 1.U),
  )(ptr)

  when(io.write.valid && push)(mem.write(ptr, io.write.bits.stepPc))
}
