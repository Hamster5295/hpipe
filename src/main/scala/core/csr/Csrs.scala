package hpipe.csr

import chisel3._
import chisel3.experimental.BundleLiterals.AddBundleLiteralConstructor
import chisel3.util._
import hammer._
import hpipe._
import hpipe.CsrAddr._

object CsrMode extends Enumeration {
  val RO, RW = Value
}
import CsrMode._

case class CsrModel(
    addr:  UInt,
    mode:  CsrMode.Value,
    data:  UInt,
    reset: UInt = 0.U,
    read:  UInt => UInt = i => i,
    write: UInt => UInt = i => i,
)

class Csrs(implicit p: HPipeParameters) extends Bundle {

  val mstatus = Word()
  val misa    = Word()

  val mie   = Word()
  val mtvec = Word()

  val mscratch = Word()
  val mepc     = Word()
  val mcause   = Word()
  val mtval    = Word()
  val mip      = Word()

  val cycle  = Word()
  val cycleh = Word()

  val instret  = Word()
  val instreth = Word()

  val mvendorid = Word()
  val marchid   = Word()
  val mimpid    = Word()
  val mhartid   = Word()

  private val csrList = Seq(
// format: off
    CsrModel(MSTATUS,  RW, mstatus,  write = _ | ("b11".U(2.W) << 11), reset = "b1_1000_0000_1000".U),
    CsrModel(MISA,     RO, misa,     reset = (0x4000_0000 | (1<<8) | (1<<12) | (if (p.ExtC) (1<<2) else 0)).U),
    
    CsrModel(MIE,      RW, mie,      write = _ & "x888".U),
    CsrModel(MTVEC,    RW, mtvec,    write = _.head(p.AddrWidth - 2) ## 0.U(2.W)),

    CsrModel(MSCRATCH, RW, mscratch),
    CsrModel(MEPC,     RW, mepc,     write = _.head(p.PcUsedWidth) ## 0.U(p.PcUnusedWidth.W)),
    CsrModel(MCAUSE,   RW, mcause),
    CsrModel(MTVAL,    RW, mtval),
    CsrModel(MIP,      RO, mip),

    CsrModel(CYCLE,    RO, cycle),
    CsrModel(INSTRET,  RO, instret),
    CsrModel(CYCLEH,   RO, cycleh),
    CsrModel(INSTRETH, RO, instreth),

    CsrModel(MVENDORID, RO, mvendorid),
    CsrModel(MARCHID,   RO, marchid),
    CsrModel(MIMPID,    RO, mimpid),
    CsrModel(MHARTID,   RO, mhartid),
// format: on
  )

  def reset(reset: Reset) =
    when(reset.asBool)(csrList.map(c => c.data := c.reset))

  def read(port: CsrReadPort): Unit =
    csrList.map(model =>
      when(port.addr === model.addr)(port.data := model.read(model.data)),
    )

  def write(port: CsrWritePort): Unit =
    csrList.map(model =>
      if (model.mode == RW)
        when(port.addr === model.addr)(model.data := port.data),
    )

  def transform(port: CsrTransformPort): Unit = {
    port.implemented := port.addr.in(csrList.map(_.addr): _*)
    csrList.map(model =>
      if (model.mode == RW)
        when(port.addr === model.addr)(port.result := model.write(port.data)),
    )
  }
}
