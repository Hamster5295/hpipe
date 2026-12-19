set DESIGN [lindex $argv 0]
set VERILOG_FILES [string map {"\"" ""} [lindex $argv 1]]
set MODE [lindex $argv 2]
set MEM [lindex $argv 3]
set FAMILY [lindex $argv 4]
set JSON_OUT [lindex $argv 5]

yosys -import

foreach file $VERILOG_FILES {
  read_verilog -sv $file
}

if {$MODE eq "xilinx"} {
  set opts [list -top $DESIGN -flatten -family $FAMILY]
  if {$MEM eq "cut"} {
    # Xilinx RAM primitives are treated as timing boundaries by analyze.py
  } elseif {$MEM eq "map"} {
    lappend opts -nolutram -nobram
  } else {
    error "Unknown memory mode '$MEM' (expected 'cut' or 'map')"
  }
  synth_xilinx {*}$opts -json $JSON_OUT
} elseif {$MODE eq "generic"} {
  synth -top $DESIGN -flatten -run :fine

  onehot
  muxpack
  opt_demorgan
  opt_ffinv

  if {$MEM eq "cut"} {
    opt -fast -full
    opt -full
    techmap
    opt -fast
    opt_clean -purge
  } elseif {$MEM eq "map"} {
    synth -noabc -run fine:
    opt_clean -purge
  } else {
    error "Unknown memory mode '$MEM' (expected 'cut' or 'map')"
  }

  write_json $JSON_OUT
} else {
  error "Unknown mode '$MODE' (expected 'generic' or 'xilinx')"
}
