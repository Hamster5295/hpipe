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

object Csrs {

  def getList(csrs: Csrs)(implicit p: HPipeParameters): Seq[CsrModel] = {
    val c = if (csrs == null) new Csrs else csrs
    Seq(
// format: off
    CsrModel(MSTATUS,  RW, c.mstatus, write = _ | ("b11".U(2.W) << 11), reset = "b1_1000_0000_0000".U),
    CsrModel(MISA,     RO, c.misa,    reset = (0x4000_0000 | (1<<8) | (1<<12) | (if (p.ExtC) (1<<2) else 0)).U),
    
    CsrModel(MIE,      RW, c.mie,   write = _ & "x888".U),
    CsrModel(MTVEC,    RW, c.mtvec, write = _.head(p.AddrWidth - 2) ## 0.U(2.W)),

    CsrModel(MSCRATCH, RW, c.mscratch),
    CsrModel(MEPC,     RW, c.mepc,     write = _.head(p.PcUsedWidth) ## 0.U(p.PcUnusedWidth.W)),
    CsrModel(MCAUSE,   RW, c.mcause),
    CsrModel(MTVAL,    RW, c.mtval),
    CsrModel(MIP,      RO, c.mip),

    CsrModel(CYCLE,    RO, c.cycle),
    CsrModel(INSTRET,  RO, c.instret),
    CsrModel(CYCLEH,   RO, c.cycleh),
    CsrModel(INSTRETH, RO, c.instreth),

    CsrModel(MVENDORID, RO, c.mvendorid),
    CsrModel(MARCHID,   RO, c.marchid),
    CsrModel(MIMPID,    RO, c.mimpid),
    CsrModel(MHARTID,   RO, c.mhartid),
// format: on
    )
  }

  def transform(addr: UInt, data: UInt)(implicit
      p: HPipeParameters,
  ): (Bool, UInt) = {
    val list        = getList(null)
    val implemented = addr.in(list.map(_.addr): _*)
    val table       = list.map(model =>
      (addr === model.addr, model.write(data)),
    )

    (implemented, Mux1H(table))
  }
}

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

  private val list = Csrs.getList(this)

  def reset(reset: Reset) =
    when(reset.asBool)(list.map(c => c.data := c.reset))

  def read(port: CsrReadPort): Seq[(Bool, UInt)] =
    list.map(model => (port.addr === model.addr, model.read(model.data)))

  def write(port: CsrWritePort): Unit =
    list.map(model =>
      if (model.mode == RW)
        when(port.addr === model.addr)(model.data := port.data),
    )
}
