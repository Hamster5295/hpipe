package hpipe

import chisel3._
import chisel3.util._
import hammer._
import hpipe.riscv.ExcpCode._

class PipeMemIO(implicit p: HPipeParameters) extends StageIO {
  val read = (new CoreReadPort).req.cloneType

  val fromEx = Input(new Ex2MemIO)
  val toWb   = Output(new Mem2WbIO)

  val stall = Input(Bool())
  val flush = Input(Bool())

  val feedForward = new DestInfo
  val branch      = Valid(new BranchInfo)
}

class PipeMem(implicit val p: HPipeParameters)
    extends StageModule(new PipeMemIO) {
  val fromEx = io.fromEx
  val toWb   = io.toWb

  // Branch
  io.branch       := fromEx.branch
  io.branch.valid := fromEx.valid && fromEx.branch.valid && !io.stall

  // Load
  val loadMisaligned = MuxLookup(fromEx.funct, false.B)(Seq(
    LoadOp.Byte.asUInt  -> false.B,
    LoadOp.Half.asUInt  -> fromEx.addr(0),
    LoadOp.Word.asUInt  -> fromEx.addr.end(2).orR,
    LoadOp.UByte.asUInt -> false.B,
    LoadOp.UHalf.asUInt -> fromEx.addr(0),
  ))

  io.read.valid :=
    fromEx.valid && fromEx.flags.load && !loadMisaligned && !io.flush &&
      !io.stall
  io.read.bits.addr := fromEx.addr

//   io.read.resp.ready := fromEx.valid && fromEx.flags.load
//   val loaded = io.read.resp.bits.data
//   val result = MuxLookup(fromEx.funct, 0.U)(Seq(
//     LoadOp.Byte.asUInt  -> SignExt(loaded.end(8), 32),
//     LoadOp.Half.asUInt  -> SignExt(loaded.end(16), 32),
//     LoadOp.Word.asUInt  -> loaded,
//     LoadOp.UByte.asUInt -> loaded.end(8),
//     LoadOp.UHalf.asUInt -> loaded.end(16),
//   ))

//   loadBusy := MuxIf(
//     io.flush -> false.B,

//     // When req/resp differs, busy should change;
//     // and req.fire means busy should change to TRUE
//     (io.read.req.fire ^ io.read.resp.fire) -> io.read.req.fire,
//   )(loadBusy)
//   val loadDone = (io.read.resp.fire && loadBusy) || loadMisaligned

  // Store
  val storeMisaligned = MuxLookup(fromEx.funct, false.B)(Seq(
    StoreOp.Byte.asUInt -> false.B,
    StoreOp.Half.asUInt -> fromEx.addr(0),
    StoreOp.Word.asUInt -> fromEx.addr.end(2).orR,
  ))

  val write = toWb.store
  write.valid :=
    fromEx.valid && fromEx.flags.store && !storeMisaligned && !io.flush
  write.bits.addr := fromEx.addr
  write.bits.data := fromEx.data
  write.bits.mask := MuxLookup(fromEx.funct, 0.U)(Seq(
    StoreOp.Byte.asUInt -> "b0001".U,
    StoreOp.Half.asUInt -> "b0011".U,
    StoreOp.Word.asUInt -> "b1111".U,
  ))

  toWb.valid   := fromEx.valid
  toWb.pc      := fromEx.pc
  toWb.inst    := fromEx.inst
  toWb.rd      := fromEx.rd
  toWb.addr    := fromEx.addr
  toWb.data    := fromEx.data
  toWb.csrAddr := fromEx.csrAddr
  toWb.csrData := fromEx.csrData
  toWb.flags   := fromEx.flags
  toWb.funct   := fromEx.funct

  toWb.excp.valid :=
    fromEx.valid &&
      (fromEx.excp.valid ||
        (fromEx.flags.load && loadMisaligned) ||
        (fromEx.flags.store && storeMisaligned))
  toWb.excp.cause := MuxIf(
    fromEx.excp.valid                       -> fromEx.excp.cause,
    (fromEx.flags.load && loadMisaligned)   -> LoadMisaligned.asUInt,
    (fromEx.flags.store && storeMisaligned) -> StoreAmoMisaligned.asUInt,

    // // Load access fault
    // (fromEx.flags.load && loadDone && io.read.resp.bits.excp) ->
    //   LoadAccessFault.asUInt,
  )(fromEx.excp.cause)

  // Feed forward
  val toId = io.feedForward
  toId.gpr.valid     := fromEx.valid && fromEx.flags.writeRd && fromEx.rd.orR
  toId.gpr.bits.addr := fromEx.rd
  toId.gpr.bits.data := fromEx.data
  toId.gpr.bits.isLd := fromEx.flags.load

  toId.csr.valid :=
    fromEx.valid && fromEx.flags.csr && fromEx.csrAddr.orR && fromEx.csrImpl
  toId.csr.bits.addr := fromEx.csrAddr
  toId.csr.bits.data := fromEx.csrData

  io.busy :=
    fromEx.valid && fromEx.flags.load && !io.read.ready && !loadMisaligned &&
      !io.stall
}
