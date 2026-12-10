package hpipe

import chisel3._
import chisel3.util._
import hammer._
import hpipe.decode._
import hpipe.riscv.ExcpCode._
import hpipe.riscv.Insts._
import hpipe.riscv.InstType._

class PipeIdIO(implicit p: HPipeParameters) extends StageIO {
  val fromIf = Input(new If2IdIO)
  val toSg   = Output(new Id2SgIO)

  val csrRead = Output(CsrAddr())

  val feedForward = Output(new DestInfo)
}

class PipeId(implicit val p: HPipeParameters)
    extends StageModule(new PipeIdIO) {

  val fromIf = io.fromIf
  val toSg   = io.toSg

  val inst = fromIf.inst

  toSg.pc   := fromIf.pc
  toSg.inst := fromIf.inst
  toSg.pred := fromIf.pred

  val rs1Addr = inst(19, 15)
  val rs2Addr = inst(24, 20)
  val rdAddr  = inst(11, 7)

  // Decode
  val decoder = Module(new Decoder)
  decoder.io.inst := inst

  val decoded = decoder.io.result

  toSg.valid := fromIf.valid

  // Regs & Imm
  toSg.rs1Addr         := rs1Addr
  toSg.rs2Addr         := rs2Addr
  toSg.rdAddr          := rdAddr
  toSg.decoded         := decoded
  toSg.branch.isUncond := decoded.flags.jal
  toSg.branch.isCall   :=
    decoded.flags.jal && ((rdAddr === 1.U) || (rdAddr === 5.U))
  toSg.branch.isRet :=
    (decoded.flags.jal && decoded.useRs1ForAddr && !(rs1Addr === rdAddr) &&
      (rs1Addr === 1.U || rs1Addr === 5.U) && !inst(31, 20).orR)
  toSg.isC := fromIf.isC

  toSg.decoded.useRs1 := decoded.useRs1 && rs1Addr.orR
  toSg.decoded.useRs2 := decoded.useRs2 && rs2Addr.orR

  // Csr
  val csrAddr = Mux(decoded.flags.mret, CsrAddr.MSTATUS, inst.head(12))
  toSg.csrAddr := csrAddr
  io.csrRead   := csrAddr

  // Exception
  val excp = toSg.excp

  val ecall       = decoded.flags.ecall
  val ebreak      = decoded.flags.ebreak
  val invalidInst = !decoded.valid
  val hasExcp     = ecall || ebreak || invalidInst

  excp.valid := fromIf.valid && (fromIf.excp.valid || hasExcp)
  excp.cause := Mux(
    fromIf.excp.valid,
    fromIf.excp.cause,
    Mux1H(Seq(
      ecall       -> EcallFromM.asUInt,
      ebreak      -> BreakPoint.asUInt,
      invalidInst -> IllegalInst.asUInt,
      !hasExcp    -> 0.U,
    )),
  )

  // Valid & Ready
  io.busy := false.B

  // Feed forward to IF (BTB)
  val ff = io.feedForward
  ff.gpr.valid     := fromIf.valid && decoded.flags.writeRd
  ff.gpr.bits.addr := toSg.rdAddr
  ff.gpr.bits.data := DontCare
  ff.gpr.bits.isLd := DontCare

  ff.csr.valid     := fromIf.valid && decoded.flags.csr
  ff.csr.bits.addr := toSg.csrAddr
  ff.csr.bits.data := DontCare
}
