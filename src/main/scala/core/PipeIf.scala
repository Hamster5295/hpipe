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
  val pc             = Addr()
  val pcInMiddle     = Bool()
  val epoch          = UInt(p.EpochWidth.W)
  val pred           = new BranchPredictInfo
  val predPcInMiddle = Bool()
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

  // Branch
  val branchValid = branch.valid && branch.bits.redirect

  // State
  val sIdle :: sWfi :: Nil = Enum(2)
  val state                = RegInit(sIdle)
  val isIdle               = state === sIdle
  val isWfi                = state === sWfi

  val stall = io.stall || isWfi
  val flush = io.trap || io.mret || branchValid

  // Pc
  val pc         = RegInit(Addr(), p.ResetVector.U)
  val stepPc     = align4(pc) +% 4.U
  val pcInMiddle = pc(1)

  val pred = Module(new BranchPredictor)
  pred.io.read.pc := align4(pc)
  pred.io.write   := branch

  val canPredict = WireZero(Bool())
  val predTake   = pred.io.read.take && canPredict && !pcInMiddle

  pc := MuxIf(
    io.trap     -> io.csr.mtvec,
    io.mret     -> io.csr.mepc,
    branchValid -> branch.bits.target,
    !req.fire   -> pc,
    predTake    -> pred.io.read.target,
  )(stepPc)

  // Req
  val sent = RegZero(Bool())
  sent := MuxIf(
    flush                  -> false.B,
    (req.fire ^ resp.fire) -> req.fire,
  )(sent)

  val reqEpoch     = RegZero(UInt(p.EpochWidth.W))
  val nextReqEpoch = Mux(req.fire, reqEpoch +% 1.U, reqEpoch)
  reqEpoch := nextReqEpoch

  val realignReady = WireZero(Bool())
  req.valid     := (!sent || resp.fire) && realignReady
  req.bits.addr := align4(pc)

  val inflight = RegZero(new PcReqInfo)
  when(req.fire) {
    inflight.pc             := align4(pc)
    inflight.pcInMiddle     := pcInMiddle
    inflight.epoch          := reqEpoch
    inflight.pred.stepPc    := 0.U // Unused, will be generated in realigner
    inflight.pred.take      := predTake
    inflight.pred.target    := pred.io.read.target
    inflight.predPcInMiddle := pred.io.read.pcInMiddle
  }

  // Resp
  val respEpoch = RegZero(UInt(p.EpochWidth.W))
  val respMatch = inflight.epoch === respEpoch

  respEpoch :=
    MuxIf(
      flush                    -> nextReqEpoch,
      (resp.fire && respMatch) -> (respEpoch +% 1.U),
    )(respEpoch)

  // Realign
  val (valid, ready, inst, isC, instPc, instPred, canPred) = if (p.ExtC) {
    val realigner = Module(new InstRealigner)
    realigner.io.input.valid     := resp.valid && respMatch
    realigner.io.input.bits.inst := resp.bits.data
    realigner.io.input.bits.req  := inflight
    realigner.io.flush           := flush
    realigner.io.output.ready    := !io.stall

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
      realigner.io.canPredict,
    )
  } else (
    true.B,
    true.B,
    resp.bits.data,
    false.B,
    inflight.pc,
    inflight.pred,
    true.B,
  )
  canPredict   := resp.valid && respMatch && canPred
  realignReady := ready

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
