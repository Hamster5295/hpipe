package hpipe

import chisel3._
import chisel3.util._
import hammer._

class InstRealignerInput(implicit p: HPipeParameters) extends Bundle {
  val req  = new PcReqInfo
  val inst = Inst()
}

class InstRealignerOutput(implicit p: HPipeParameters) extends Bundle {
  val pc   = Addr()
  val inst = Inst()
  val isC  = Bool()
  val pred = new BranchPredictInfo
}

class InstRealignerIO(implicit p: HPipeParameters) extends Bundle {
  val input = Flipped(Decoupled(new InstRealignerInput))
  val flush = Input(Bool())

  val output     = Decoupled(new InstRealignerOutput)
  val canPredict = Output(Bool())
}

class InstRealigner(implicit p: HPipeParameters) extends Module {
  val io = IO(new InstRealignerIO)

  val input  = io.input
  val output = io.output
  val req    = input.bits.req

  val sIdle :: sPartial :: sSplit :: sSplitDone :: Nil = Enum(4)

  val state       = RegInit(sIdle)
  val isIdle      = state === sIdle
  val isPartial   = state === sPartial
  val isSplit     = state === sSplit
  val isSplitDone = state === sSplitDone

  val buffer = RegZero(UInt((p.XLEN / 2).W))
  val pc     = RegZero(Addr())
  val pred   = RegZero(new BranchPredictInfo)

  val inst       = input.bits.inst
  val pcInMiddle = input.bits.req.pcInMiddle
  val endI       = inst.end(2).andR
  val midI       = inst.span(16, 2).andR

  input.ready      := output.ready
  output.valid     := input.valid
  output.bits.inst := input.bits.inst
  output.bits.isC  := false.B
  output.bits.pc   := input.bits.req.pc
  output.bits.pred := input.bits.req.pred

  // Redirection is not allowed when a 32bit inst is splitted
  io.canPredict := true.B

  switch(state) {
    is(sIdle) {
      val isI  = endI
      val isIc = !endI && midI
      val isCc = !endI && !midI

      val flushUpper = req.pred.take && !req.predPcInMiddle

      input.ready             := output.ready
      output.valid            := input.valid
      output.bits.pc          := req.pc
      output.bits.inst        := inst
      output.bits.isC         := !endI
      output.bits.pred.stepPc := req.pc + Mux(output.bits.isC, 2.U, 4.U)

      when(input.fire) {
        buffer := Mux(isIc || isCc, inst.head(16), 0.U)
        pc     := req.pc
        pred   := req.pred

        io.canPredict := !isIc

        state := Mux(
          flushUpper,
          sIdle,
          Mux1H(Seq(
            isI  -> sIdle,
            isIc -> sSplit,
            isCc -> sPartial,
          )),
        )
      }
    }

    is(sPartial) {
      input.ready             := false.B
      output.valid            := true.B
      output.bits.pc          := pc +% 2.U
      output.bits.inst        := buffer.end(16)
      output.bits.isC         := true.B
      output.bits.pred        := pred
      output.bits.pred.stepPc := pc +% 4.U // pc + 2 + 2 (must be 2bit)

      when(output.fire)(state := sIdle)
    }

    is(sSplit) {
      val isIi = midI
      val isCi = !midI

      input.ready             := output.ready
      output.valid            := input.valid
      output.bits.pc          := pc +% 2.U
      output.bits.inst        := inst.end(16) ## buffer
      output.bits.isC         := false.B
      output.bits.pred        := pred
      output.bits.pred.stepPc := pc +% 6.U // pc + 2 + 4 (must be 4bit)

      when(input.fire && output.fire)
      {
        buffer := inst.head(16)
        pc     := input.bits.req.pc
        pred   := input.bits.req.pred

        io.canPredict := !isIi

        state := Mux1H(Seq(
          isIi -> sSplit,
          isCi -> sPartial,
        ))
      }
    }
  }

  // Only occur after a jump
  // Instructions are fetched 4-aligned, so we only care about the upper half
  when(pcInMiddle) {
    val isI = midI
    val isC = !midI

    input.ready    := output.ready
    output.valid   := input.valid && isC
    output.bits.pc := input.bits.req.pc.head(p.XLEN - 2) ##
      input.bits.req.pcInMiddle ## 0.U(1.W)
    output.bits.inst        := inst.head(16)
    output.bits.isC         := true.B
    output.bits.pred.stepPc := req.pc +% 4.U

    when(input.fire) {
      buffer := inst.head(16)
      pc     := input.bits.req.pc
      pred   := input.bits.req.pred

      state := Mux(isI, sSplit, sIdle)
    }
  }

  when(io.flush) {
    state  := sIdle
    buffer := 0.U
    pc     := 0.U
  }
}
