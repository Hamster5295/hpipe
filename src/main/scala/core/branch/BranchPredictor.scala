package hpipe.branch

import chisel3._
import chisel3.util._
import hammer._
import hpipe._

class BranchReadResult(implicit p: HPipeParameters) extends Bundle {
  val target = Output(Addr())
  val take   = Output(Bool())
}

class BranchReadPort(implicit p: HPipeParameters) extends Bundle {
  val pc = Input(Addr())

  val upper = Output(new BranchReadResult)
  val lower = Output(new BranchReadResult)
}

class BranchPredictorIO(implicit p: HPipeParameters) extends Bundle {
  val read  = new BranchReadPort
  val write = Flipped(Valid(new BranchInfo))
}

class BranchPredictor(implicit p: HPipeParameters) extends Module {
  val io = IO(new BranchPredictorIO)

  val (btb, bht, ras) = if (p.Branch.Enabled) {
    val btb = Module(new TargetBuffer)
    btb.io.read.pc := io.read.pc
    btb.io.write   := io.write

    val bht = Module(new HistoryTable)
    bht.io.read.pc := io.read.pc
    bht.io.write   := io.write

    val ras = Module(new RetAddrStack)
    ras.io.write := io.write

    def predict(entry: Valid[TargetEntry], bhtTake: Bool) = {
      val uncondTake = entry.bits.flags.isUncond
      val rasTake    = entry.bits.flags.isRet && ras.io.read.valid

      val result = WireZero(new BranchReadResult)
      result.take   := entry.valid && (uncondTake || bhtTake || rasTake)
      result.target :=
        Mux(
          entry.bits.flags.isRet && ras.io.read.valid,
          ras.io.read.bits,
          entry.bits.target,
        )

      result
    }

    io.read.upper := predict(btb.io.read.upper, bht.io.read.upper)
    io.read.lower := predict(btb.io.read.lower, bht.io.read.lower)

    (btb, bht, ras)
  } else {
    io.read.upper := Zero(io.read.upper)
    io.read.lower := Zero(io.read.lower)

    (null, null, null)
  }
}
