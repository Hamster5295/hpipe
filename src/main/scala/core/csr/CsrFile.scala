package hpipe.csr

import chisel3._
import chisel3.util._
import hammer._
import hpipe._

class CsrReadPort(implicit p: HPipeParameters) extends Bundle {
  val addr = Input(CsrAddr())
  val data = Output(Word())
}

class CsrWritePort(implicit p: HPipeParameters) extends Bundle {
  val addr = Input(CsrAddr())
  val data = Input(Word())
}

class CsrTransformPort(implicit p: HPipeParameters) extends Bundle {
  val addr        = Input(CsrAddr())
  val data        = Input(Word())
  val result      = Output(Word())
  val implemented = Output(Bool())
}

class CsrFileIO(implicit val p: HPipeParameters) extends Bundle {
  val reads  = Vec(1, new CsrReadPort)
  val writes = Vec(1, new CsrWritePort)
//   val transforms = Vec(1, new CsrTransformPort)

  val interrupt = Input(new InterruptSource)

  val csrs = Output(new Csrs)

  // CSR Specific
  val retire = Input(new RetireInfo)
}

class CsrFile(implicit val p: HPipeParameters) extends Module {
  val io = IO(new CsrFileIO)

  val csr = Reg(new Csrs) // No RegInit here as it forces reset values

  io.reads.map(i => i.data := 0.U)
//   io.transforms.map(i => i.result := i.data)

  io.reads.map(r => r.data := Mux1H(csr.read(r)))
  io.writes.map(csr.write(_))
//   io.transforms.map(csr.transform(_))

  // Passthrough
  io.reads.map(r =>
    io.writes.map(w => when(r.addr === w.addr)(r.data := w.data)),
  )

  io.csrs := csr

  /// CSR Specific

  // mip
  val intr = io.interrupt
  csr.mip := (intr.external << 11) | (intr.timer << 7) | (intr.software << 3)

  // mstatus
  when(io.retire.mretValid)(csr.mstatus :=
    "b1_10001_000".U ## csr.mstatus(7) ## "b000".U(3.W))

  when(io.retire.trapValid)(csr.mstatus :=
    "b1_1000".U ## csr.mstatus(3) ## "b000_0000".U(7.W))

  // mepc
  when(io.retire.trapValid)(csr.mepc := io.retire.pc)

  // mcause
  when(io.retire.trapValid)(csr.mcause := io.retire.trap.cause)

  // cycle
  val cycleLong = (csr.cycleh ## csr.cycle) +% 1.U
  csr.cycle  := cycleLong.end(32)
  csr.cycleh := cycleLong.head(32)

  // instret
  val instretLong = (csr.instreth ## csr.instret) +% 1.U
  csr.instret  := Mux(io.retire.normalValid, instretLong.end(32), csr.instret)
  csr.instreth := Mux(io.retire.normalValid, instretLong.head(32), csr.instreth)

  csr.reset(reset)
}
