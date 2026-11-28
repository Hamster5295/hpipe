package hpipe.widget

import chisel3._
import chisel3.util._
import hammer._
import harith.uint.UIntSrt4Div
import hpipe._

class IntSrt4Div(width: Int) extends Module with IntDivBase {
  val io = IO(new IntDivIO(width))

  val dividendSign = io.dividend.msb()
  val dividend     =
    Mux(io.signed && dividendSign, ~io.dividend +% 1.U, io.dividend)

  val divisorSign = io.divisor.msb()
  val divisor     =
    Mux(io.signed && divisorSign, ~io.divisor +% 1.U, io.divisor)

  val sign = dividendSign ^ divisorSign

  val srt4 = Module(new UIntSrt4Div(width))
  srt4.io.in.valid         := io.fire
  srt4.io.in.bits.dividend := dividend
  srt4.io.in.bits.divisor  := divisor
  srt4.io.flush            := io.clear || io.done

  val q = srt4.io.out.bits.quotient
  val r = srt4.io.out.bits.remainder

  val qSigned = Mux(io.signed && sign, ~q +% 1.U, q)
  val rSigned = Mux(io.signed && dividendSign, ~r +% 1.U, r)

  io.quotient :=
    Mux(srt4.io.out.bits.divideByZero, Fill(width, 1.U(1.W)), qSigned)
  io.remainder := Mux(srt4.io.out.bits.divideByZero, io.dividend, rSigned)
  io.done      := srt4.io.out.valid
  io.busy      := !srt4.io.in.ready || io.done
}
