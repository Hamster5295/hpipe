package hpipe

import chisel3._
import chisel3.util._
import hammer._
import hpipe.csr._
import hpipe.sim._
import hpipe.widget.RegStage

class HPipeIO(implicit val p: HPipeParameters) extends Bundle {
  val inst  = new CoreReadPort
  val read  = new CoreReadPort
  val write = new CoreWritePort

  val interrupt = Input(new InterruptSource)

  val sim = if (p.Sim) Some(Output(new SimInterface)) else None
}

class HPipe(implicit val p: HPipeParameters) extends Module {
  val io = IO(new HPipeIO)

  val pipeIf  = Module(new PipeIf)
  val pipeId  = Module(new PipeId)
  val pipeSg  = Module(new PipeSg)
  val pipeEx  = Module(new PipeEx)
  val pipeMem = Module(new PipeMem)
  val pipeWb  = Module(new PipeWb)

  val pipes =
    Seq(pipeIf, pipeId, pipeSg, pipeEx, pipeMem, pipeWb).reverse
  val pipeBusyMask = pipes.map(_.io.busy).asUInt

  val regFile = Module(new RegFile)
  val csrFile = Module(new CsrFile)

  // Ports
  pipeIf.io.inst <> io.inst
  pipeMem.io.read <> io.read
  pipeWb.io.write <> io.write

  // RegFile
  pipeSg.io.rs1Read <> regFile.io.reads(0)
  pipeSg.io.rs2Read <> regFile.io.reads(1)
  regFile.io.writes := pipeWb.io.regWrite

  // CSR
  pipeIf.io.csr            := csrFile.io.csrs
  csrFile.io.reads(0).addr := pipeId.io.csrRead
  pipeSg.io.csrRead        := csrFile.io.reads(0).data
  pipeEx.io.csrTransform <> csrFile.io.transforms(0)
  pipeWb.io.csrWrite <> csrFile.io.writes(0)
  pipeWb.io.csr := csrFile.io.csrs

  csrFile.io.interrupt := io.interrupt
  csrFile.io.retire    := pipeWb.io.retire

  // Feed Forward
  pipeSg.io.feedForwardEx  := pipeEx.io.feedForward
  pipeSg.io.feedForwardMem := pipeMem.io.feedForward

  // Branch
  val branch = pipeMem.io.branch
  pipeIf.io.branch := branch

  val redirect = branch.valid && branch.bits.redirect

  // Stall
  pipeIf.io.stall  := pipeBusyMask.end(5).orR
  pipeEx.io.stall  := pipeMem.io.busy || pipeWb.io.busy
  pipeMem.io.stall := pipeWb.io.busy

  // Trap
  val trap = pipeWb.io.retire.trapValid
  pipeIf.io.mret := pipeWb.io.retire.mretValid
  pipeIf.io.trap := trap

  // Flush
  val flush = pipeWb.io.retire.flushValid
  pipeEx.io.flush  := flush || redirect
  pipeMem.io.flush := flush

  pipeId.io.fromIf := RegStage(
    pipeIf.io.toId,
    !pipeBusyMask.end(5).orR,
    (pipeIf.io.busy && !pipeBusyMask.end(4).orR) || redirect || flush,
  )
  pipeSg.io.fromId := RegStage(
    pipeId.io.toSg,
    !pipeBusyMask.end(4).orR,
    (pipeId.io.busy && !pipeBusyMask.end(3).orR) || redirect || flush,
  )
  pipeEx.io.fromSg := RegStage(
    pipeSg.io.toEx,
    !pipeBusyMask.end(3).orR,
    (pipeSg.io.busy && !pipeBusyMask.end(2).orR) || redirect || flush,
  )
  pipeMem.io.fromEx := RegStage(
    pipeEx.io.toMem,
    !pipeBusyMask.end(2).orR,
    (pipeEx.io.busy && !pipeBusyMask.end(1)) || redirect || flush,
  )
  pipeWb.io.fromMem := RegStage(
    pipeMem.io.toWb,
    !pipeBusyMask.end(1),
    pipeMem.io.busy || flush,
  )

  // Sim
  if (p.Sim) {
    val sim = Module(new SimDebugger(this))

    val si = io.sim.get
    si.retire     := pipeWb.io.retire
    si.regs       := regFile.io.regs
    si.csrs       := csrFile.io.csrs
    si.branch     := branch.valid
    si.branchMiss := redirect

    if (p.Chiperf) {
      val chiperf = Module(new ChiperfLogger(this, sim))
    }
  }
}
