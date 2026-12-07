package hpipe

import chisel3._
import chisel3.util._
import hammer._
import hpipe.BranchOp._
import hpipe.arith._
import hpipe.csr._
import hpipe.riscv.AluOp
import hpipe.riscv.AluOp._
import hpipe.riscv.CsrOp._
import hpipe.riscv.ExcpCode._

class PipeExIO(implicit p: HPipeParameters) extends StageIO {
  val fromSg = Input(new Sg2ExIO)
  val toMem  = Output(new Ex2MemIO)

  val csrTransform = Flipped(new CsrTransformPort)

  val feedForward = Output(new DestInfo)
  val branch      = Valid(new BranchInfo)

  val stall = Input(Bool())
  val flush = Input(Bool())
}

class PipeEx(implicit val p: HPipeParameters)
    extends StageModule(new PipeExIO) {
  val fromSg = io.fromSg

  // The addr for branch & mem insts
  val addr = fromSg.addrBase +% fromSg.imm

  // ALU
  val alu = Module(new ArithUnit)
  alu.io.src1 := fromSg.src1
  alu.io.src2 := fromSg.src2
  alu.io.op   := Mux(
    fromSg.flags.isMem || fromSg.flags.jal,
    Add,
    fromSg.funct.asTypeOf(AluOp()),
  )
  alu.io.inv := fromSg.flags.aluInv

  // Mul & Div
  val mdu        = Module(new MulDivUnit)
  val mulDivBusy =
    Mux(fromSg.valid && fromSg.flags.muldiv, mdu.io.busy, false.B)
  val mulDivFire = (!io.stall && !mulDivBusy) && fromSg.valid

  mdu.io.src1  := fromSg.src1
  mdu.io.src2  := fromSg.src2
  mdu.io.op    := fromSg.funct
  mdu.io.fire  := fromSg.flags.muldiv && mulDivFire
  mdu.io.flush := io.flush

  // csr
  val csrTr   = io.csrTransform
  val csrData = MuxIf(
    (fromSg.funct.end(2) === Rs.asUInt) -> (fromSg.src1 | fromSg.csrSrc),
    (fromSg.funct.end(2) === Rc.asUInt) -> ((~fromSg.src1) & fromSg.csrSrc),
  )(fromSg.src1)

  csrTr.addr := fromSg.csrAddr
  csrTr.data := csrData
  val csrResult = csrTr.result

  val result = MuxIf(
    fromSg.flags.csr    -> fromSg.csrSrc,
    fromSg.flags.muldiv -> mdu.io.result,
  )(alu.io.result)

  // Branch - dedicated comparators bypass ALU for shorter critical path
  val brAddr = Mux(fromSg.isJalr, addr.get(-1, 1) ## 0.U(1.W), addr)

  val pred   = io.fromSg.pred
  val brEq   = fromSg.src1 === fromSg.src2
  val brLt   = fromSg.src1.asSInt < fromSg.src2.asSInt
  val brLtu  = fromSg.src1 < fromSg.src2
  val brTake = fromSg.flags.branch && MuxLookup(fromSg.funct, false.B)(Seq(
    EQ.asUInt  -> brEq,
    NE.asUInt  -> !brEq,
    LT.asUInt  -> brLt,
    GE.asUInt  -> !brLt,
    LTU.asUInt -> brLtu,
    GEU.asUInt -> !brLtu,
  ))

  // Parallel: target mismatch computed independently of brTake comparison
  val actualTake     = brTake || fromSg.flags.jal
  val targetMismatch = brAddr =/= pred.target
  val branchMiss     =
    (actualTake ^ pred.take) | (actualTake & pred.take & targetMismatch)

  val realTarget = Mux(actualTake, brAddr, pred.stepPc)

  val isBranch    = fromSg.flags.branch || fromSg.flags.jal
  val branchValid = fromSg.valid &&
    (isBranch || pred.take) && !io.stall
  val redirect = branchValid && branchMiss

  io.branch.valid         := branchValid
  io.branch.bits.isBranch := isBranch
  io.branch.bits.pc       := fromSg.pc
  io.branch.bits.flags    := fromSg.branch
  io.branch.bits.take     := brTake
  io.branch.bits.redirect := redirect
  io.branch.bits.target   := realTarget // realTarget is the actual branch
  // (When br condition not met, realTarget falls to pc + 4)
  io.branch.bits.stepPc := pred.stepPc

  // Exception
  val excp = io.toMem.excp

  val brMisaligned =
    if (p.ExtC) false.B else actualTake && brAddr(1)

  excp.valid := fromSg.valid && (fromSg.excp.valid | brMisaligned)
  excp.cause := Mux(brMisaligned, InstMisaligned.asUInt, fromSg.excp.cause)

  // To Mem
  val toMem = io.toMem
  toMem.valid := fromSg.valid
  toMem.pc    := fromSg.pc
  toMem.inst  := fromSg.inst
  toMem.rd    := fromSg.rdAddr
  toMem.funct := fromSg.funct
  toMem.data  := result
  toMem.addr  := addr
  toMem.flags := fromSg.flags

  toMem.csrImpl := csrTr.implemented
  toMem.csrAddr := fromSg.csrAddr
  toMem.csrData := csrResult

  // Feed Forward
  val toId = io.feedForward
  toId.gpr.valid := fromSg.valid && fromSg.flags.writeRd && fromSg.rdAddr.orR
  toId.gpr.bits.addr := fromSg.rdAddr
  toId.gpr.bits.data := result
  toId.gpr.bits.isLd := fromSg.flags.load

  toId.csr.valid :=
    fromSg.valid && fromSg.flags.csr && fromSg.csrAddr.orR && csrTr.implemented
  toId.csr.bits.addr := fromSg.csrAddr
  toId.csr.bits.data := csrResult

  io.busy := (mulDivBusy && !mdu.io.done) || (mulDivFire && fromSg.flags.muldiv)
}
