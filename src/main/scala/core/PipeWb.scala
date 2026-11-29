package hpipe

import chisel3._
import chisel3.experimental.BundleLiterals.AddBundleLiteralConstructor
import chisel3.util._
import hammer._
import hpipe.csr._

class PipeWbIO(implicit p: HPipeParameters) extends StageIO {
  val fromMem  = Input(new Mem2WbIO)
  val regWrite = Flipped(new RegFileWritePort)
  val csrWrite = Flipped(new CsrWritePort)

  val csr    = Input(new Csrs)
  val retire = Output(new RetireInfo)
}

class PipeWb(implicit val p: HPipeParameters)
    extends StageModule(new PipeWbIO) {
  val fromMem = io.fromMem

  io.busy := false.B
  val excp = fromMem.excp

  // Interrupt
  val csr       = io.csr
  val mie       = csr.mstatus(3)
  val intrMask  = (csr.mie & csr.mip).end(16)
  val intr      = intrMask.orR && mie
  val intrCause = InvPriorityEncoder(intrMask)

  // Reg & Csr Write
  val trap = excp.valid || intr

  io.regWrite.addr :=
    Mux(fromMem.valid && fromMem.flags.writeRd && !trap, fromMem.rd, 0.U)
  io.regWrite.data := fromMem.data

  io.csrWrite.addr := Mux(fromMem.flags.csr && !trap, fromMem.csrAddr, 0.U)
  io.csrWrite.data := fromMem.csrData

  when(fromMem.valid && fromMem.excp.valid) {
    io.csrWrite.addr := CsrAddr.MTVAL
    io.csrWrite.data := MuxCase(
      0.U,
      Seq(
        (excp.cause === 0.U) -> fromMem.pc,
        (excp.cause === 1.U) -> fromMem.pc,
        (excp.cause === 4.U) -> fromMem.addr,
        (excp.cause === 5.U) -> fromMem.addr,
        (excp.cause === 6.U) -> fromMem.addr,
        (excp.cause === 7.U) -> fromMem.addr,
      ),
    )
  }

  val retire = io.retire
  retire.valid      := fromMem.valid
  retire.pc         := fromMem.pc
  retire.inst       := fromMem.inst
  retire.trap.valid := trap
  retire.trap.cause := Mux(intr, "x8000_0000".U | intrCause, fromMem.excp.cause)

  retire.mret   := fromMem.flags.mret
  retire.ebreak := fromMem.flags.ebreak
}
