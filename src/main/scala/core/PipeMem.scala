package hpipe

import chisel3._
import chisel3.util._
import hammer._
import hpipe.riscv.ExcpCode._

class PipeMemIO(implicit p: HPipeParameters) extends StageIO {
  val read  = new CoreReadPort
  val write = new CoreWritePort

  val fromEx = Input(new Ex2MemIO)
  val toWb   = Output(new Mem2WbIO)

  val flush = Input(Bool())

  val feedForward = new DestInfo
}

class PipeMem(implicit val p: HPipeParameters)
    extends StageModule(new PipeMemIO) {
  val fromEx = io.fromEx

  // Load
  val loadBusy = RegZero(Bool())

  val loadMisaligned = MuxLookup(fromEx.funct, false.B)(Seq(
    LoadOp.Byte.asUInt  -> false.B,
    LoadOp.Half.asUInt  -> fromEx.addr(0),
    LoadOp.Word.asUInt  -> fromEx.addr.end(2).orR,
    LoadOp.UByte.asUInt -> false.B,
    LoadOp.UHalf.asUInt -> fromEx.addr(0),
  ))

  io.read.req.valid :=
    fromEx.valid && fromEx.flags.load && !loadBusy && !loadMisaligned &&
      !io.flush
  io.read.req.bits.addr := fromEx.addr

  io.read.resp.ready := fromEx.flags.load
  val loaded = io.read.resp.bits.data
  val result = MuxLookup(fromEx.funct, 0.U)(Seq(
    LoadOp.Byte.asUInt  -> SignExt(loaded.end(8), 32),
    LoadOp.Half.asUInt  -> SignExt(loaded.end(16), 32),
    LoadOp.Word.asUInt  -> loaded,
    LoadOp.UByte.asUInt -> loaded.end(8),
    LoadOp.UHalf.asUInt -> loaded.end(16),
  ))

  // See PipeIf.fetchBusy for the principle here
  loadBusy := MuxIf(
    io.flush                               -> false.B,
    (io.read.req.fire ^ io.read.resp.fire) -> io.read.req.fire,
  )(loadBusy)
  val loadDone =
    (io.read.resp.fire && (loadBusy || io.read.req.fire)) || loadMisaligned

  // Store
  val storeMisaligned = MuxLookup(fromEx.funct, false.B)(Seq(
    StoreOp.Byte.asUInt -> false.B,
    StoreOp.Half.asUInt -> fromEx.addr(0),
    StoreOp.Word.asUInt -> fromEx.addr.end(2).orR,
  ))

  io.write.req.valid :=
    fromEx.valid && fromEx.flags.store && !storeMisaligned && !io.flush
  io.write.req.bits.addr := fromEx.addr
  io.write.req.bits.data := fromEx.data
  io.write.req.bits.mask := MuxLookup(fromEx.funct, 0.U)(Seq(
    StoreOp.Byte.asUInt -> "b0001".U,
    StoreOp.Half.asUInt -> "b0011".U,
    StoreOp.Word.asUInt -> "b1111".U,
  ))

  val storeDone = io.write.req.fire || storeMisaligned

  val data = Mux(fromEx.flags.load, result, fromEx.data)

  val toWb = io.toWb
  toWb      := fromEx
  toWb.data := data

  toWb.excp.valid :=
    fromEx.excp.valid ||
      (fromEx.flags.load && // Load: misaligned or excp
        (loadMisaligned || (loadDone && io.read.resp.bits.excp))) ||
      (fromEx.flags.store &&
        storeMisaligned) // Store: currently misaligned only
  toWb.excp.cause := MuxIf(
    fromEx.excp.valid                     -> fromEx.excp.cause,
    (fromEx.flags.load && loadMisaligned) ->
      LoadMisaligned.asUInt, // Load address misaligned
    (fromEx.flags.store && storeMisaligned) ->
      StoreAmoMisaligned.asUInt, // Store address misaligned

    // Load access fault
    (fromEx.flags.load && loadDone && io.read.resp.bits.excp) ->
      LoadAccessFault.asUInt,
  )(fromEx.excp.cause)

  // Feed forward
  val toId = io.feedForward
  toId.gpr.valid     := fromEx.valid && fromEx.flags.writeRd && fromEx.rd.orR
  toId.gpr.bits.addr := fromEx.rd
  toId.gpr.bits.data := data
  toId.gpr.bits.isLd := fromEx.flags.load

  toId.csr.valid :=
    fromEx.valid && fromEx.flags.csr && fromEx.csrAddr.orR && fromEx.csrImpl
  toId.csr.bits.addr := fromEx.csrAddr
  toId.csr.bits.data := fromEx.csrData

  io.busy :=
    fromEx.valid &&
      ((fromEx.flags.load && !loadDone) || (fromEx.flags.store && !storeDone))
}
