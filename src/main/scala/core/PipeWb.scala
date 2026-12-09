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

  val isStore = fromMem.valid && fromMem.mem.valid

  // Keep store state in registers.  In particular, io.busy must not depend
  // combinationally on write.resp or on the interrupt inputs, otherwise the
  // WB store path feeds the IF PC/request logic through the stall network.
  val sIdle :: sReq :: sWait :: sDone :: sSkip :: Nil = Enum(5)
  val storeState  = RegInit(sIdle)
  val isIdle      = storeState === sIdle
  val isReq       = storeState === sReq
  val isWait      = storeState === sWait
  val isDone      = storeState === sDone
  val isSkip      = storeState === sSkip
  val storeBusy   = isReq || isWait
  val storeExcpReg = RegZero(Bool())

  write.req.valid := isReq
  write.req.bits  := fromMem.mem.bits
  write.resp.ready := isWait

  when(isIdle) {
    storeExcpReg := false.B
    when(isStore) {
      when(trappedBeforeWb) {
        // Do not issue a request for a store that has already trapped.
        // Keep the launch state for one cycle so retire can advance.
        storeState := sSkip
      }.otherwise {
        storeState := sReq
      }
    }
  }
  when(isReq) {
    when(write.req.fire) {
      storeState := sWait
    }
  }
  when(isWait) {
    when(write.resp.fire) {
      storeExcpReg := write.resp.bits.excp
      storeState  := sDone
    }
  }
  when(isDone) {
    storeExcpReg := false.B
    storeState  := sIdle
  }
  when(isSkip) {
    storeExcpReg := false.B
    storeState  := sIdle
  }

  val storeExcp = isDone && storeExcpReg
  val holdStore  = isIdle && isStore

  // Trap
  val excpValid = fromMem.valid && (excp.valid || storeExcp)
  val excpCause =
    Mux(storeExcp, ExcpCode.StoreAmoAccessFault.asUInt, fromMem.excp.cause)

  // A store that traps in its launch cycle is retired from sSkip on the next
  // cycle.  Suppress the duplicate retirement/CSR action in the launch cycle.
  val trapped =
    ((excpValid || (fromMem.valid && intr && isIdle)) && !holdStore) ||
      (isSkip && trappedBeforeWb)
  val trapCause = Mux(intr, "x8000_0000".U | intrCause, excpCause)

  // Reg & Csr Write
  io.regWrite.addr :=
    Mux(fromMem.valid && fromMem.flags.writeRd && !trapped, fromMem.rd, 0.U)
  io.regWrite.data := fromMem.data

  io.csrWrite.addr :=
    Mux(fromMem.valid && fromMem.flags.csr && !trapped, fromMem.csrAddr, 0.U)
  io.csrWrite.data := fromMem.csrData

  // Excp
  when(excpValid && !holdStore) {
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
  retire.valid      := fromMem.valid &&
    (!isStore || trapped || isDone || isSkip)
  retire.pc         := fromMem.pc
  retire.inst       := fromMem.inst
  retire.trap.valid := trapped
  retire.trap.cause := trapCause
  retire.mret       := fromMem.flags.mret
  retire.ebreak     := fromMem.flags.ebreak

  // Hold a store in WB in the launch cycle.  The state itself is registered,
  // so interrupts/write responses cannot feed the IF stall path directly.
  io.busy := storeBusy || (isIdle && isStore)
}
