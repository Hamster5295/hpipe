package hpipe.branch

import chisel3._
import chisel3.experimental.BundleLiterals.AddBundleLiteralConstructor
import chisel3.util._
import hammer._
import hpipe._

class TargetEntry(implicit p: HPipeParameters) extends Bundle {
  val tag    = UInt(p.Branch.TargetBuf.TagWidth.W)
  val target = Addr()
  val flags  = new BranchFlags()
}

class TargetBufferReadPort(implicit p: HPipeParameters) extends Bundle {
  val pc = Input(Addr())

  val lower = Output(Valid(new TargetEntry))
  val upper = Output(Valid(new TargetEntry))
}

class TargetBufferIO(implicit p: HPipeParameters) extends Bundle {
  val read  = new TargetBufferReadPort
  val write = Flipped(Valid(new BranchInfo))
}

class TargetBuffer(implicit p: HPipeParameters) extends Module {
  val io = IO(new TargetBufferIO)

  val param           = p.Branch.TargetBuf
  val ways            = param.Ways
  val groups          = param.Depth / ways
  val groupIndexWidth = log2Ceil(groups)
  val tagWidth        = param.TagWidth

  def getTag(pc: UInt) = pc.span(groupIndexWidth, tagWidth)

  // SRAM: Index -> GroupId
  val mem =
    SyncReadMem(groups, Vec(ways, Valid(new TargetEntry)))
  val plrus =
    Seq.fill(groups)(Module(new PseudoLruSelector(ways))).map(_.io).asVec

  // Default Conn
  plrus.map { io =>
    io.hitValid     := false.B
    io.hitIndex     := 0.U
    io.replaceValid := false.B
  }

  // Read
  val readPc         = io.read.pc.head(p.PcUsedWidth)
  val readPcNxt      = RegNxt(readPc)
  val readGroupUpper = (readPc.get(-1, 1) ## 1.U(1.W)).end(groupIndexWidth)
  val readGroupLower = (readPc.get(-1, 1) ## 0.U(1.W)).end(groupIndexWidth)

  def read(endWith: Int) = {
    val group    = (readPc.get(-1, 1) ## endWith.U(1.W)).end(groupIndexWidth)
    val groupNxt = (readPcNxt.get(-1, 1) ## endWith.U(1.W)).end(groupIndexWidth)
    val tag      = getTag(readPcNxt)

    val entries = mem.read(group)
    val hits    = entries.map(e => e.valid && e.bits.tag === tag).asUInt

    val valid = hits.orR
    val index = PriorityEncoder(hits)

    val curGroup = RegNxt(group)
    plrus(curGroup).hitValid := valid
    plrus(curGroup).hitIndex := index

    val result = Wire(Valid(new TargetEntry))
    result.valid := valid
    result.bits  := entries(index).bits
    result
  }

  io.read.upper := read(1)
  io.read.lower := read(0)

  // Write
  val writePc    = io.write.bits.pc.head(p.PcUsedWidth)
  val writeGroup = writePc.end(groupIndexWidth)
  val writeTag   = getTag(writePc)

  val writeIndex = plrus(writeGroup).replaceIndex

  val writeData = WireZero(Vec(ways, Valid(new TargetEntry)))
  writeData(writeIndex).valid       := true.B
  writeData(writeIndex).bits.tag    := writeTag
  writeData(writeIndex).bits.target := io.write.bits.target
  writeData(writeIndex).bits.flags  := io.write.bits.flags

  val writeValid = io.write.valid && io.write.bits.isBr
  plrus(writeGroup).replaceValid := writeValid
  when(writeValid)(mem.write(
    writeGroup,
    writeData,
    UIntToOH(writeIndex).asBools,
  ))
}

object TargetBuffer extends App {
  Export(new TargetBuffer()(HPipeParameters()), args)
}
