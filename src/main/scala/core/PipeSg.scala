package hpipe

import chisel3._
import chisel3.util._
import hammer._
import hpipe.csr._

class PipeSgIO(implicit p: HPipeParameters) extends StageIO {
  val fromId = Input(new Id2SgIO)
  val toEx   = Output(new Sg2ExIO)

  val feedForwardEx  = Input(new DestInfo)
  val feedForwardMem = Input(new DestInfo)

  val rs1Read = Flipped(new RegFileReadPort)
  val rs2Read = Flipped(new RegFileReadPort)
  val csrRead = Flipped(new CsrReadPort)

  val feedForward = Output(new DestInfo)
}

class PipeSg(implicit p: HPipeParameters) extends StageModule(new PipeSgIO) {

  val fromId  = io.fromId
  val toEx    = io.toEx
  val decoded = fromId.decoded

  val ffEx  = io.feedForwardEx
  val ffMem = io.feedForwardMem

  io.rs1Read.addr := fromId.rs1Addr
  io.rs2Read.addr := fromId.rs2Addr
  io.csrRead.addr := fromId.csrAddr

  val rs1MatchEx  = ffEx.gprMatch(fromId.rs1Addr) && decoded.useRs1
  val rs1MatchMem = ffMem.gprMatch(fromId.rs1Addr) && decoded.useRs1
  val rs1         = MuxIf(
    rs1MatchEx  -> ffEx.gpr.bits.data,
    rs1MatchMem -> ffMem.gpr.bits.data,
  )(io.rs1Read.data)

  val rs2MatchEx  = ffEx.gprMatch(fromId.rs2Addr) && decoded.useRs2
  val rs2MatchMem = ffMem.gprMatch(fromId.rs2Addr) && decoded.useRs2
  val rs2         = MuxIf(
    rs2MatchEx  -> ffEx.gpr.bits.data,
    rs2MatchMem -> ffMem.gpr.bits.data,
  )(io.rs2Read.data)

  val csrSrc = MuxIf(
    ffEx.csrMatch(fromId.csrAddr)  -> ffEx.csr.bits.data,
    ffMem.csrMatch(fromId.csrAddr) -> ffMem.csr.bits.data,
  )(io.csrRead.data)

  val ldUseStall = fromId.valid &&
    (ffEx.gpr.bits.isLd && (rs1MatchEx || rs2MatchEx) ||
      ffMem.gpr.bits.isLd && (rs1MatchMem || rs2MatchMem))

  toEx.valid   := fromId.valid
  toEx.pc      := fromId.pc
  toEx.inst    := fromId.inst
  toEx.rs1Addr := fromId.rs1Addr
  toEx.rs2Addr := fromId.rs2Addr
  toEx.rdAddr  := fromId.rdAddr
  toEx.csrAddr := fromId.csrAddr

  toEx.src1 := MuxLookup(decoded.src1, 0.U)(
    Seq(
      Src1.Reg -> rs1,
      Src1.Imm -> fromId.rs1Addr, // Currently only izcsr uses rs1 as imm
      Src1.PC  -> fromId.pc,
    ),
  )
  toEx.src2 := MuxLookup(decoded.src2, 0.U)(
    Seq(
      Src2.Reg    -> rs2,
      Src2.Imm    -> decoded.imm,
      Src2.PcStep -> Mux(fromId.isC, 2.U, 4.U),
    ),
  )
  toEx.csrSrc := csrSrc

  toEx.addrBase := Mux(decoded.useRs1ForAddr, rs1, fromId.pc)
  toEx.imm      := decoded.imm
  toEx.isJalr   := decoded.flags.jal && decoded.useRs1ForAddr

  toEx.funct  := decoded.funct
  toEx.flags  := decoded.flags
  toEx.branch := fromId.branch
  toEx.excp   := fromId.excp
  toEx.pred   := fromId.pred

  // Pipeline handshake
  io.busy := ldUseStall

  // Feed forward to IF (BTB)
  val ff = io.feedForward
  ff.gpr.valid     := fromId.valid && decoded.flags.writeRd
  ff.gpr.bits.addr := fromId.rdAddr
  ff.gpr.bits.data := DontCare
  ff.gpr.bits.isLd := DontCare

  ff.csr.valid     := fromId.valid && decoded.flags.csr
  ff.csr.bits.addr := fromId.csrAddr
  ff.csr.bits.data := DontCare
}
