package hpipe

import chisel3._
import chisel3.util._
import hpipe.decode._

// Data Bundles

class InterruptSource(implicit p: HPipeParameters) extends Bundle {
  val external = Bool()
  val timer    = Bool()
  val software = Bool()
}

class GprDestInfo(implicit p: HPipeParameters) extends Bundle {
  val addr = XRegAddr()
  val data = Word()
  val isLd = Bool()
}

class CsrDestInfo(implicit p: HPipeParameters) extends Bundle {
  val addr = CsrAddr()
  val data = Word()
}

class DestInfo(implicit val p: HPipeParameters) extends Bundle {
  val gpr = Valid(new GprDestInfo)
  val csr = Valid(new CsrDestInfo)

  def gprMatch(addr: UInt) = gpr.valid && gpr.bits.addr === addr
  def csrMatch(addr: UInt) = csr.valid && csr.bits.addr === addr
}

class OpFlags(implicit val p: HPipeParameters) extends Bundle {
  val writeRd = Bool() // Write data back to rf
  val branch  = Bool() // Branch current pc
  val load    = Bool() // Load data in mem stage
  val store   = Bool() // Store data in mem stage
  val jal     = Bool() // Is JAL (get PC+4 and use it for wb)
  val aluInv  = Bool() // Is Invert op in ALU (for `sub` and `sra`)
  val ecall   = Bool() // Is ECall Inst
  val ebreak  = Bool() // Is EBreak Inst
  val mret    = Bool() // Is MRet Inst

  val muldiv = Bool() // Is Mul || Div
  val csr    = Bool() // Is Zicsr

  def isMem = load || store
}

class BranchInfo(implicit val p: HPipeParameters) extends Bundle {
  val isBr  = Bool()
  val pc    = Addr()
  val flags = new BranchFlags()

  val take   = Bool()
  val target = Addr()
  val stepPc = Addr()

  val redirect       = Bool()
  val redirectTarget = Addr()
}

class BranchFlags(implicit val p: HPipeParameters) extends Bundle {
  val isUncond = Bool()
  val isCall   = Bool()
  val isRet    = Bool()

  def isStack  = isCall || isRet
  def isBranch = !isUncond && !isCall && !isRet
}

class InstBranchInfo(implicit val p: HPipeParameters) extends Bundle {
  val take   = Bool()
  val target = Addr()
  val stepPc = Addr()
}

class BranchPredictMeta(implicit p: HPipeParameters) extends Bundle {
  val flags      = new BranchFlags
  val pcInMiddle = Bool()
}

class RetireInfo(implicit val p: HPipeParameters) extends Bundle {
  val valid = Bool()
  val pc    = Addr()
  val inst  = Inst()
  val trap  = new ExceptionInfo

  val mret   = Bool()
  val ebreak = Bool()

  def trapValid   = valid && trap.valid
  def mretValid   = valid && mret
  def ebreakValid = valid && ebreak
  def flushValid  = valid && (trap.valid || mret)

  def normalValid = valid && !trap.valid
}

class ExceptionInfo(implicit p: HPipeParameters) extends Bundle {
  val valid = Bool()
  val cause = Word()
}

// Mem

class ReadReq(addrWidth: Int) extends Bundle {
  val addr = UInt(addrWidth.W)
}

class ReadResp(dataWidth: Int) extends Bundle {
  val data = UInt(dataWidth.W)
  val excp = Bool()
}

class WriteReq(addrWidth: Int, dataWidth: Int) extends Bundle {
  val addr = UInt(addrWidth.W)
  val data = UInt(dataWidth.W)
  val mask = UInt((dataWidth / 8).W)
}

class WriteResp extends Bundle {
  val excp = Bool()
}

class ReadPort(addrWidth: Int, dataWidth: Int) extends Bundle {
  val req  = Decoupled(new ReadReq(addrWidth))
  val resp = Flipped(Decoupled(new ReadResp(dataWidth)))
}

class WritePort(addrWidth: Int, dataWidth: Int) extends Bundle {
  val req  = Decoupled(new WriteReq(addrWidth, dataWidth))
  val resp = Flipped(Decoupled(new WriteResp))
}

class CoreReadPort(implicit p: HPipeParameters)
    extends ReadPort(p.AddrWidth, p.XLEN)
class CoreWritePort(implicit p: HPipeParameters)
    extends WritePort(p.AddrWidth, p.XLEN)

class CacheReadPort(implicit p: HPipeParameters)
    extends ReadPort(p.AddrWidth, p.CacheWidth)
class CacheWritePort(implicit p: HPipeParameters)
    extends WritePort(p.AddrWidth, p.CacheWidth)

// Pipeline IOs

class PipeIO(implicit val p: HPipeParameters) extends Bundle {
  val valid = Bool()

  val pc   = Addr()
  val inst = Inst()
}

class StageIO(implicit val p: HPipeParameters) extends Bundle {
  val busy = Bool()
}

class StageModule[T <: StageIO](gen: => T)(implicit p: HPipeParameters)
    extends Module {
  val io = IO(gen)
}

class If2IdIO(implicit p: HPipeParameters) extends PipeIO {
  val pred = new InstBranchInfo
  val isC  = Bool()
  val excp = new ExceptionInfo
}

class Id2SgIO(implicit p: HPipeParameters) extends PipeIO {

  val rs1Addr = XRegAddr()
  val rs2Addr = XRegAddr()
  val rdAddr  = XRegAddr()
  val csrAddr = CsrAddr()

  val decoded = new DecodeResult
  val branch  = new BranchFlags
  val isC     = Bool()

  val excp = new ExceptionInfo
  val pred = new InstBranchInfo
}

class Sg2ExIO(implicit p: HPipeParameters) extends PipeIO {
  val rs1Addr = XRegAddr()
  val rs2Addr = XRegAddr()
  val rdAddr  = XRegAddr()
  val csrAddr = CsrAddr()

  val src1   = Word()
  val src2   = Word()
  val csrSrc = Word()

  val addrBase = Addr()
  val imm      = Word()
  val isJalr   = Bool()

  val funct  = UInt(3.W)
  val flags  = new OpFlags
  val branch = new BranchFlags

  val excp = new ExceptionInfo
  val pred = new InstBranchInfo
}

class Ex2MemIO(implicit p: HPipeParameters) extends PipeIO {
  val rd = XRegAddr()

  val funct = UInt(3.W)
  val addr  = Addr()
  val data  = Word()

  val csrImpl = Bool()
  val csrAddr = CsrAddr()
  val csrData = Word()

  val branch = Valid(new BranchInfo)

  val flags = new OpFlags()
  val excp  = new ExceptionInfo
}

class Mem2WbIO(implicit p: HPipeParameters) extends PipeIO {
  val rd   = XRegAddr()
  val addr = Addr()
  val data = Word()

  val funct = UInt(3.W)

  val store = Valid(new WriteReq(p.AddrWidth, p.XLEN))

  val csrAddr = CsrAddr()
  val csrData = Word()

  val flags = new OpFlags()
  val excp  = new ExceptionInfo
}

// Enums

object Src1 extends ChiselEnum {
  val Reg, PC, Imm, None = Value
}

object Src2 extends ChiselEnum {
  val Reg, Imm, PcStep, None = Value
}

object LoadOp extends ChiselEnum {
  val Byte, Half, Word = Value
  val UByte            = Value(4.U)
  val UHalf            = Value
}

object StoreOp extends ChiselEnum {
  val Byte, Half, Word = Value
}

object BranchOp extends ChiselEnum {
  val EQ, NE       = Value
  val LT           = Value(4.U)
  val GE, LTU, GEU = Value
}

// Data Alias
object Addr {
  def apply()(implicit p: HPipeParameters) = UInt(p.AddrWidth.W)
}

object Inst {
  def apply()(implicit p: HPipeParameters) = UInt(p.InstWidth.W)
}

object Word {
  def apply()(implicit p: HPipeParameters) = UInt(p.DataWidth.W)
}

object Mask {
  def apply()(implicit p: HPipeParameters) = UInt((p.DataWidth / 4).W)
}

object XRegAddr {
  def apply()(implicit p: HPipeParameters) = UInt(p.XRegAddrWidth.W)
}

object CsrAddr {
  def apply() = UInt(12.W) // 12 is specified by Manual

  val MSTATUS = "x300".U
  val MISA    = "x301".U

  val MIE   = "x304".U
  val MTVEC = "x305".U

  val MSCRATCH = "x340".U
  val MEPC     = "x341".U
  val MCAUSE   = "x342".U
  val MTVAL    = "x343".U
  val MIP      = "x344".U

  val CYCLE    = "xC00".U
  val INSTRET  = "xC02".U
  val CYCLEH   = "xC80".U
  val INSTRETH = "xC82".U

  val MVENDORID = "xF11".U
  val MARCHID   = "xF12".U
  val MIMPID    = "xF13".U
  val MHARTID   = "xF14".U
}
