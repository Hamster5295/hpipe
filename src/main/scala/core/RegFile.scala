package hpipe

import chisel3._
import chisel3.util._
import hammer._

class RegFileReadPort(implicit val p: HPipeParameters) extends Bundle {
  val addr = Input(XRegAddr())
  val data = Output(Word())
}

class RegFileWritePort(implicit val p: HPipeParameters) extends Bundle {
  val addr = Input(XRegAddr())
  val data = Input(Word())
}

class RegFileIO(implicit val p: HPipeParameters) extends Bundle {
  val reads  = Vec(2, new RegFileReadPort)
  val writes = new RegFileWritePort

  val regs = Output(Vec(p.XLEN - 1, Word()))
}

class RegFile(implicit val p: HPipeParameters) extends Module {
  val io   = IO(new RegFileIO)
  val regs = RegZero(Vec(p.XLEN - 1, Word()))

  io.regs := regs
  io.reads.map { r =>
    val readTable = regs.zipWithIndex.map { case (reg, idx) =>
      val addr = (idx + 1).U
      (r.addr === addr, reg)
    } :+ (r.addr === 0.U, 0.U)

    r.data := Mux(
      io.writes.addr === r.addr && r.addr =/= 0.U,
      io.writes.data,
      Mux1H(readTable),
    )
  }

  regs.zipWithIndex.map { case (reg, idx) =>
    val addr = (idx + 1).U
    reg := Mux(io.writes.addr === addr, io.writes.data, reg)
  }
}
