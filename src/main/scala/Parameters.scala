package hpipe

import chisel3._
import chisel3.util.log2Ceil
import hammer._

case class HPipeParameters(
    val Sim:           Boolean = false,
    val Chiperf:       Boolean = false,
    val UseArithMacro: Boolean = false,

    val XLEN: Int = 32,

    val InstWidth: Int = 32,
    val AddrWidth: Int = 32,

    val ResetVector: String = "x80000000",

    // Supported ISA Extensions
    val ExtC: Boolean = true,

    // Branch
    val Branch: BranchParameters = BranchParameters(),

    // Cache & Bus
    val BusWidth:   Int = 64,
    val CacheDepth: Int = 64,

    // Firtool
    val FirOpts: List[String] = List(),
) {

  require(XLEN == 32, "XLEN is limited to 32 only!")
  require(InstWidth == 32, "Instruction Width is limited to 32 only!")

  val XRegAddrWidth = log2Ceil(XLEN)

  val DataWidth = XLEN

  val PcUnusedWidth = if (ExtC) 1 else 2
  val PcUsedWidth   = AddrWidth - PcUnusedWidth

  val CacheWidth = BusWidth // to simplify implementions

  val EpochWidth = 3
}

case class TargetBufferParameters(
    val Depth:    Int = 32,
    val Ways:     Int = 2,
    val TagWidth: Int = 16,
)

case class HistoryTableParameters(
    val Depth:       Int = 256,
    val RecordWidth: Int = 2,
)

case class RetAddrStackParameters(
    val Depth:    Int = 8,
    val TagWidth: Int = 16,
) {
  val PtrWidth = log2Ceil(Depth)
}

case class BranchParameters(
    val Enabled:      Boolean = true,
    val TargetBuf:    TargetBufferParameters = TargetBufferParameters(),
    val HistTable:    HistoryTableParameters = HistoryTableParameters(),
    val RetAddrStack: RetAddrStackParameters = RetAddrStackParameters(),
)
