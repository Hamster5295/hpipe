package hpipe.riscv

import chisel3._
import chisel3.util._

object ExcpCode extends ChiselEnum {
  val InstMisaligned,
      InstAccessFault,
      IllegalInst,
      BreakPoint,
      LoadMisaligned,
      LoadAccessFault,
      StoreAmoMisaligned,
      StoreAmoAccessFault,
      EcallFromU,
      EcallFromS,
      _10,
      EcallFromM,
      InstPageFault,
      LoadPageFault,
      _14,
      StoreAmoPageFault,
      _16,
      _17,
      SoftwareCheck,
      HardwareError = Value
}
