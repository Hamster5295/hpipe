package hpipe.branch

import chisel3._
import chisel3.experimental.BundleLiterals.AddBundleLiteralConstructor
import chisel3.util._
import hammer._
import hpipe._
import hpipe.widget.BtbDualReadMem
import hpipe.widget.SimpleDualReadMem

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
  val mems =
    Seq.fill(ways)(Module(
      if (p.ExtC) {
        new BtbDualReadMem(
          Valid(new TargetEntry),
          groups,
        )
      } else {
        new SimpleDualReadMem(
          Valid(new TargetEntry),
          param.Depth,
        )
      },
    ).io).asVec
  val plrus =
    Seq.fill(groups)(Module(new PseudoLruSelector(ways))).map(_.io).asVec

  // Default Conn
  plrus.map { io =>
    io.hitValid     := false.B
    io.hitIndex     := 0.U
    io.replaceValid := false.B
  }
  mems.map(io => io.write := Zero(io.write))

  // Read
  val readPc    = io.read.pc.head(p.PcUsedWidth)
  val readPcNxt = RegNxt(readPc)

  def read(endWith: Int) = {
    val group    = (readPc.get(-1, 1) ## endWith.U(1.W)).end(groupIndexWidth)
    val groupNxt = (readPcNxt.get(-1, 1) ## endWith.U(1.W)).end(groupIndexWidth)
    val tag      = getTag(readPcNxt)

    val reads = mems.map(_.reads(endWith))
    reads.map(_.addr := group)

    val entries = reads.map(_.data).asVec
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

  val writeData = WireZero(Valid(new TargetEntry))
  writeData.valid       := true.B
  writeData.bits.tag    := writeTag
  writeData.bits.target := io.write.bits.target
  writeData.bits.flags  := io.write.bits.flags

  val writeValid = io.write.valid && io.write.bits.isBr
  plrus(writeGroup).replaceValid   := writeValid
  mems(writeIndex).write.valid     := writeValid
  mems(writeIndex).write.bits.addr := writeGroup
  mems(writeIndex).write.bits.data := writeData
}

object TargetBuffer extends App {
  Export(new TargetBuffer()(HPipeParameters()), args)
}
