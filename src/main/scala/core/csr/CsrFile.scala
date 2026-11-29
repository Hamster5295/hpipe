package hpipe.csr

import chisel3._
import chisel3.experimental.BundleLiterals.AddBundleLiteralConstructor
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
  val addr   = Input(CsrAddr())
  val data   = Input(Word())
  val result = Output(Word())
}

class CsrFileIO(implicit val p: HPipeParameters) extends Bundle {
  val reads      = Vec(1, new CsrReadPort)
  val writes     = Vec(1, new CsrWritePort)
  val transforms = Vec(1, new CsrTransformPort)

  val interrupt = Input(new InterruptSource)

  val csrs = Output(new Csrs)

  // CSR Specific
  val retire = Input(new RetireInfo)
}

class CsrFile(implicit val p: HPipeParameters) extends Module {
  val io = IO(new CsrFileIO)

  val csr = RegZero(new Csrs)
  csr.reset(reset.asBool)

  io.reads.map(i => i.data := 0.U)
  io.transforms.map(i => i.result := i.data)

  io.reads.map(csr.read(_))
  io.writes.map(csr.write(_))
  io.transforms.map(csr.transform(_))

  // Passthrough
  io.reads.map(r =>
    io.writes.map(w => when(r.addr === w.addr)(r.data := w.data)),
  )

  io.csrs := csr

  /// CSR Specific

  // mip
  val intr = io.interrupt
  csr.mip :=
    csr.mip | (intr.external << 11) | (intr.timer << 7) | (intr.software << 3)

  // mstatus
  csr.mstatus := Mux(
    io.retire.trapValid,
    "b1_1000".U ## csr.mstatus(3) ## "b000_0000".U, // MPIE = previous MIE
    csr.mstatus,
  )

  // mepc
  csr.mepc := Mux(io.retire.trapValid, io.retire.pc, csr.mepc)

  // mcause
  csr.mcause :=
    Mux(
      io.retire.trapValid,
      io.retire.trap.cause,
      csr.mcause,
    ) // 11 - ecall from M mode

  // cycle
  val cycleLong = (csr.cycleh ## csr.cycle) +% 1.U
  csr.cycle  := cycleLong.end(32)
  csr.cycleh := cycleLong.head(32)

  // instret
  val instretLong = (csr.instreth ## csr.instret) +% 1.U
  csr.instret  := Mux(io.retire.valid, instretLong.end(32), csr.instret)
  csr.instreth := Mux(io.retire.valid, instretLong.head(32), csr.instreth)
}
