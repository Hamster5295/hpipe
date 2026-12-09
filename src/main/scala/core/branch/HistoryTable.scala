package hpipe.branch

import chisel3._
import chisel3.util._
import hammer._
import hpipe._

class HistoryTableReadPort(implicit p: HPipeParameters) extends Bundle {
  val pc    = Input(Addr())
  val upper = Output(Bool())
  val lower = Output(Bool())
}

class HistoryTableIO(implicit p: HPipeParameters) extends Bundle {
  val read  = new HistoryTableReadPort
  val write = Flipped(Valid(new BranchInfo))
}

class HistoryTable(implicit p: HPipeParameters) extends Module {
  val io = IO(new HistoryTableIO)

  val param = p.Branch.HistTable

  def getTag(pc: UInt) = pc.end(log2Ceil(param.Depth))

  val entries = VecInit(Seq.tabulate(param.Depth) { i =>
    val cnter = Module(SaturateCounter(param.RecordWidth, 1))

    cnter.io.enable := io.write.valid &&
      io.write.bits.isBr &&
      !io.write.bits.flags.isUncond &&
      getTag(io.write.bits.pc.head(p.PcUsedWidth)) === i.U

    cnter.io.op       := io.write.bits.take
    cnter.io.set      := false.B
    cnter.io.setValue := 0.U
    cnter.io.value
  })

  val pc      = RegNxt(io.read.pc.head(p.PcUsedWidth))
  val pcUpper = getTag(pc.get(-1, 1) ## 1.U(1.W))
  val pcLower = getTag(pc.get(-1, 1) ## 0.U(1.W))

  io.read.upper := entries(pcUpper)
  io.read.lower := entries(pcLower)
}
