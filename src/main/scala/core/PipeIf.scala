package hpipe

import chisel3._
import chisel3.util._
import chisel3.util.experimental.decode._
import hammer._
import hpipe.branch._
import hpipe.csr._
import hpipe.decode._
import hpipe.riscv.ExcpCode._
import hpipe.riscv.Insts._

class PcReqInfo(implicit p: HPipeParameters) extends Bundle {
  val pc    = Addr()
  val epoch = UInt(p.EpochWidth.W)
}

class PipeIfIO(implicit p: HPipeParameters) extends StageIO {
  val inst = new CoreReadPort

  val toId = Output(new If2IdIO)

  val branch = Flipped(Valid(new BranchInfo))

  val stall = Input(Bool())
  val trap  = Input(Bool())
  val mret  = Input(Bool())

  val csr = Input(new Csrs)
}

class PipeIf(implicit val p: HPipeParameters)
    extends StageModule(new PipeIfIO) {
  val req    = io.inst.req
  val resp   = io.inst.resp
  val toId   = io.toId
  val branch = io.branch
  val csr    = io.csr

  def align4(addr: UInt) = addr.head(p.XLEN - 2) ## 0.U(2.W)

  // State
  val sIdle :: sWfi :: Nil = Enum(2)
  val state                = RegInit(sIdle)
  val isIdle               = state === sIdle
  val isWfi                = state === sWfi

  val branchValid = branch.valid && branch.bits.redirect
  val stall       = io.stall || isWfi
  val flush       = io.trap || io.mret || branchValid

  // Pc
  val currentPred = WireZero(new InstBranchInfo)

  val pc       = RegInit(Addr(), p.ResetVector.U)
  val actualPc = Mux(currentPred.take, currentPred.target, pc)
  val stepPc   = align4(actualPc) +% 4.U

  val pred = Module(new BranchPredictor)
  pred.io.write := branch

  val nextPc = MuxIf(
    io.trap     -> io.csr.mtvec,
    io.mret     -> io.csr.mepc,
    branchValid -> branch.bits.redirectTarget,
    !req.fire   -> actualPc,
  )(stepPc)
  pc := nextPc

  // Req
  val sent = RegZero(Bool())
  sent := MuxIf(
    flush                  -> false.B,
    (req.fire ^ resp.fire) -> req.fire,
  )(sent)

  val reqEpoch     = RegZero(UInt(p.EpochWidth.W))
  val nextReqEpoch = reqEpoch +% Mux(req.fire || flush, 1.U, 0.U)
  reqEpoch := nextReqEpoch

  val realignReady = WireZero(Bool())
  req.valid     := (!sent || resp.fire) && realignReady
  req.bits.addr := align4(actualPc)

  val inflight = RegZero(new PcReqInfo)
  when(req.fire) {
    inflight.pc    := align4(actualPc)
    inflight.epoch := reqEpoch
  }
  pred.io.read.pc := Mux(req.fire, align4(actualPc), inflight.pc)

  // Resp
  val respEpoch = RegZero(UInt(p.EpochWidth.W))
  val respMatch = inflight.epoch === respEpoch

  respEpoch :=
    MuxIf(
      flush -> nextReqEpoch,
      ((resp.fire && respMatch) || (!realignReady && currentPred.take)) ->
        (respEpoch +% 1.U),
    )(respEpoch)

  // Realign
  val (valid, ready, inst, isC, instPc, instPred) = if (p.ExtC) {
    val realigner = Module(new InstRealigner)
    realigner.io.input.valid          := resp.valid && respMatch
    realigner.io.input.bits.inst      := resp.bits.data
    realigner.io.input.bits.req       := inflight
    realigner.io.input.bits.predUpper := pred.io.read.upper
    realigner.io.input.bits.predLower := pred.io.read.lower
    realigner.io.flush                := flush
    realigner.io.nextPc               := nextPc
    realigner.io.output.ready         := !io.stall

    val decomp = Module(new RvcDecompressor)
    decomp.io.in := realigner.io.output.bits.inst

    (
      realigner.io.output.valid,
      realigner.io.input.ready,

      Mux(
        realigner.io.output.bits.isC,
        decomp.io.out,
        realigner.io.output.bits.inst,
      ),
      realigner.io.output.bits.isC,
      realigner.io.output.bits.pc,
      realigner.io.output.bits.pred,
    )
  } else {
    val instPred = WireZero(new InstBranchInfo)
    instPred.take   := pred.io.read.lower.take
    instPred.target := pred.io.read.lower.target
    instPred.stepPc := inflight.pc +% 4.U
    (
      true.B,
      true.B,
      resp.bits.data,
      false.B,
      inflight.pc,
      instPred,
    )
  }
  currentPred      := instPred
  currentPred.take := valid && !io.stall && instPred.take
  realignReady     := ready

  resp.ready := ready || !respMatch

  // To Id
  toId.valid := valid
  toId.inst  := inst
  toId.isC   := isC
  toId.pc    := instPc
  toId.pred  := instPred

  toId.excp.valid := instPc.end(p.PcUnusedWidth).orR || resp.bits.excp
  toId.excp.cause := Mux(
    resp.bits.excp,
    InstAccessFault.asUInt,
    InstMisaligned.asUInt,
  )

  io.busy := !valid
}
