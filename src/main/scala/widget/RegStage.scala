package hpipe.widget

import chisel3._
import chisel3.util._
import hammer._
import hpipe._

object RegStage {
  // When flush, only `valid` is cleared
  def apply(next: PipeIO, enable: Bool, flush: Bool) = {
    val r = RegZero(next)
    r       := Mux(enable, next, r)
    r.valid := MuxIf(
      flush   -> false.B,
      !enable -> r.valid,
    )(next.valid)
    r
  }
}
