package hpipe

import chisel3._
import chisel3.util._
import hammer._
import hpipe.branch.BranchReadResult

class InstRealignerInput(implicit p: HPipeParameters) extends Bundle {
  val req  = new PcReqInfo
  val inst = Inst()

  val predUpper = new BranchReadResult
  val predLower = new BranchReadResult
}

class InstRealignerOutput(implicit p: HPipeParameters) extends Bundle {
  val pc   = Addr()
  val inst = Inst()
  val isC  = Bool()
  val pred = new InstBranchInfo
}

class InstRealignerIO(implicit p: HPipeParameters) extends Bundle {
  val input  = Flipped(Decoupled(new InstRealignerInput))
  val flush  = Input(Bool())
  val nextPc = Input(Addr())

  val output = Decoupled(new InstRealignerOutput)
}

class InstRealigner(implicit p: HPipeParameters) extends Module {
  val io = IO(new InstRealignerIO)

  val input  = io.input
  val output = io.output
  val req    = input.bits.req

  val sIdle :: sUpperC :: sUpperI :: sUpperX :: Nil = Enum(4)

  val state    = RegInit(sIdle)
  val isIdle   = state === sIdle
  val isUpperC = state === sUpperC
  val isUpperI = state === sUpperI
  val isUpperX = state === sUpperX

  val instBuffer = RegZero(UInt((p.XLEN / 2).W))
  val pc         = RegZero(Addr())
  val pred       = RegZero(new BranchReadResult)

  val inst       = input.bits.inst
  val pcInMiddle = input.bits.req.pc(1)
  val endI       = inst.end(2).andR
  val midI       = inst.span(16, 2).andR

  input.ready      := output.ready
  output.valid     := input.valid
  output.bits.inst := input.bits.inst
  output.bits.isC  := false.B
  output.bits.pc   := input.bits.req.pc
  output.bits.pred := Zero(output.bits.pred)

  switch(state) {
    is(sIdle) {
      val isI  = endI
      val isIc = !endI && midI
      val isCc = !endI && !midI

      val stepPc = req.pc + Mux(output.bits.isC, 2.U, 4.U)

      input.ready      := output.ready
      output.valid     := input.valid
      output.bits.pc   := req.pc
      output.bits.inst := inst
      output.bits.isC  := !endI

      output.bits.pred.take   := input.bits.predLower.take
      output.bits.pred.target := input.bits.predLower.target
      output.bits.pred.stepPc := stepPc

      when(input.fire) {
        instBuffer := Mux(isIc || isCc, inst.head(16), 0.U)
        pc         := req.pc
        pred       := input.bits.predUpper

        val stateAfterPred = Mux(input.bits.predLower.target(1), sUpperX, sIdle)

        state := Mux(
          input.bits.predLower.take,
          stateAfterPred,
          Mux1H(Seq(
            isI  -> sIdle,
            isIc -> sUpperI,
            isCc -> sUpperC,
          )),
        )
      }
    }

    is(sUpperC) {

      input.ready      := false.B
      output.valid     := true.B
      output.bits.pc   := pc +% 2.U
      output.bits.inst := instBuffer.end(16)
      output.bits.isC  := true.B

      output.bits.pred.take   := pred.take
      output.bits.pred.target := pred.target
      output.bits.pred.stepPc := pc +% 4.U

      when(output.fire)(state :=
        Mux(pred.take && pred.target(1), sUpperX, sIdle))
    }

    is(sUpperI) {
      val isIi = midI
      val isCi = !midI

      input.ready      := output.ready
      output.valid     := input.valid
      output.bits.pc   := pc +% 2.U
      output.bits.inst := inst.end(16) ## instBuffer
      output.bits.isC  := false.B

      output.bits.pred.take   := pred.take
      output.bits.pred.target := pred.target
      output.bits.pred.stepPc := pc +% 6.U

      when(input.fire && output.fire)
      {
        instBuffer := inst.head(16)
        pc         := input.bits.req.pc
        pred       := input.bits.predUpper

        val stateAfterPred = Mux(pred.target(1), sUpperX, sIdle)

        state := Mux(
          pred.take,
          stateAfterPred,
          Mux1H(Seq(
            isIi -> sUpperI,
            isCi -> sUpperC,
          )),
        )
      }
    }

    is(sUpperX) {
      val isI = midI
      val isC = !midI

      input.ready      := output.ready
      output.valid     := input.valid && isC
      output.bits.pc   := input.bits.req.pc +% 2.U
      output.bits.inst := inst.head(16)
      output.bits.isC  := true.B

      output.bits.pred.take   := input.bits.predUpper.take && isC
      output.bits.pred.target := input.bits.predUpper.target
      output.bits.pred.stepPc := req.pc +% 4.U

      when(input.fire) {
        instBuffer := inst.head(16)
        pc         := input.bits.req.pc
        pred       := input.bits.predUpper

        val stateAfterPred = Mux(input.bits.predUpper.target(1), sUpperX, sIdle)
        state := Mux(
          output.bits.pred.take,
          stateAfterPred,
          Mux(isI, sUpperI, sIdle),
        )
      }
    }
  }

//   // Only occur after a jump
//   // Instructions are fetched 4-aligned, so we only care about the upper half
//   when(pcInMiddle) {
//     val isI = midI
//     val isC = !midI

//     input.ready    := output.ready
//     output.valid   := input.valid && isC
//     output.bits.pc :=
//       input.bits.req.pc.head(p.XLEN - 2) ## pcInMiddle ## 0.U(1.W)
//     output.bits.inst        := inst.head(16)
//     output.bits.isC         := true.B
//     output.bits.pred.stepPc := req.pc +% 4.U

//     when(input.fire) {
//       buffer := inst.head(16)
//       pc     := input.bits.req.pc
//       //   pred   := input.bits.req.pred

//       state := Mux(isI, sUpperI, sIdle)
//     }
//   }

  when(io.flush) {
    state      := Mux(io.nextPc(1), sUpperX, sIdle)
    instBuffer := 0.U
    pc         := 0.U
  }
}
