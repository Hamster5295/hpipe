package hpipe.widget

import chisel3._
import chisel3.util._
import hammer._

class MemReadPort[T <: Data](t: T, size: Int) extends Bundle {
  val addr = Input(UInt(log2Ceil(size).W))
  val data = Output(t.cloneType)
}

class MemWritePort[T <: Data](t: T, size: Int) extends Bundle {
  val addr = UInt(log2Ceil(size).W)
  val data = t.cloneType
}

class DualReadMemIO[T <: Data](t: T, size: Int) extends Bundle {
  val reads = Vec(2, new MemReadPort(t, size))
  val write = Flipped(Valid(new MemWritePort(t, size)))
}

abstract class DualReadMem[T <: Data](t: T, size: Int) extends Module {
  val io = IO(new DualReadMemIO(t, size))
}

class SimpleDualReadMem[T <: Data](t: T, size: Int)
    extends DualReadMem(t, size) {
  val mem = SyncReadMem(size, t)

  io.reads(0).data := mem.read(io.reads(0).addr)
  io.reads(1).data := mem.read(io.reads(1).addr)

  when(io.write.valid)(mem.write(io.write.bits.addr, io.write.bits.data))
}

class BtbDualReadMem[T <: Data](t: T, size: Int)
    extends DualReadMem(t, size) {

  require(isPow2(size), "BTB size should be power of 2!")

  val mem0 = SyncReadMem(size / 2, t)
  val mem1 = SyncReadMem(size / 2, t)

  io.reads(0).data := mem0.read(io.reads(0).addr.head(log2Ceil(size) - 1))
  io.reads(1).data := mem1.read(io.reads(1).addr.head(log2Ceil(size) - 1))

  when(io.write.valid) {
    when(io.write.bits.addr(0))(
      mem1.write(
        io.write.bits.addr.head(log2Ceil(size) - 1),
        io.write.bits.data,
      ),
    ).otherwise(
      mem0.write(
        io.write.bits.addr.head(log2Ceil(size) - 1),
        io.write.bits.data,
      ),
    )
  }
}
