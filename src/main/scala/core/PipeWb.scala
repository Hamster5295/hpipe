package hpipe

import chisel3._
import chisel3.util._
import hammer._
import hpipe.csr._
import hpipe.riscv.ExcpCode

class PipeWbIO(implicit p: HPipeParameters) extends StageIO {
  val write = new CoreWritePort

  val fromMem  = Input(new Mem2WbIO)
  val regWrite = Flipped(new RegFileWritePort)
  val csrWrite = Flipped(new CsrWritePort)

  val csr    = Input(new Csrs)
  val retire = Output(new RetireInfo)
}

class PipeWb(implicit val p: HPipeParameters)
    extends StageModule(new PipeWbIO) {
  val fromMem = io.fromMem
  val excp    = fromMem.excp

  // Interrupt
  val csr       = io.csr
  val mie       = csr.mstatus(3)
  val intrMask  = (csr.mie & csr.mip).end(16)
  val intr      = intrMask.orR && mie
  val intrCause = InvPriorityEncoder(intrMask)

  val trappedBeforeWb = excp.valid || intr

  // Store
  val write = io.write

  val isStore   = fromMem.valid && fromMem.mem.valid
  val storeBusy = RegZero(Bool())

  write.req.valid := isStore && !trappedBeforeWb && !storeBusy
  write.req.bits  := fromMem.mem.bits

  val storeStart = write.req.valid
  val storeEnd   = write.resp.fire

  when(!storeBusy)(storeBusy := write.req.fire)
    .otherwise(storeBusy := !write.resp.fire)

  write.resp.ready := storeBusy
  val storeExcp = write.resp.fire && write.resp.bits.excp

  // Trap
  val excpValid = fromMem.valid && (excp.valid || storeExcp)
  val excpCause =
    Mux(storeExcp, ExcpCode.StoreAmoAccessFault.asUInt, fromMem.excp.cause)

  val trapped   = excpValid || (fromMem.valid && intr && !storeBusy)
  val trapCause = Mux(intr, "x8000_0000".U | intrCause, excpCause)

  // Reg & Csr Write
  io.regWrite.addr :=
    Mux(fromMem.valid && fromMem.flags.writeRd && !trapped, fromMem.rd, 0.U)
  io.regWrite.data := fromMem.data

  io.csrWrite.addr :=
    Mux(fromMem.valid && fromMem.flags.csr && !trapped, fromMem.csrAddr, 0.U)
  io.csrWrite.data := fromMem.csrData

  // Excp
  when(excpValid) {
    io.csrWrite.addr := CsrAddr.MTVAL
    io.csrWrite.data := MuxCase(
      0.U,
      Seq(
        (fromMem.valid && storeExcp) -> fromMem.addr,
        (excp.cause === 0.U)         -> fromMem.pc,
        (excp.cause === 1.U)         -> fromMem.pc,
        (excp.cause === 4.U)         -> fromMem.addr,
        (excp.cause === 5.U)         -> fromMem.addr,
        (excp.cause === 6.U)         -> fromMem.addr,
        (excp.cause === 7.U)         -> fromMem.addr,
      ),
    )
  }

  val retire = io.retire
  retire.valid      := fromMem.valid && (!isStore || trapped || storeEnd)
  retire.pc         := fromMem.pc
  retire.inst       := fromMem.inst
  retire.trap.valid := trapped
  retire.trap.cause := trapCause
  retire.mret       := fromMem.flags.mret
  retire.ebreak     := fromMem.flags.ebreak

  io.busy := (storeStart || storeBusy) && !storeEnd
}
