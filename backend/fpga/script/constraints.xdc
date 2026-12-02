# Keep the FPGA and ASIC timing budgets aligned: every data port gets an
# input/output delay of 20% of the clock period.
set clk_period 5.9
set clk_io_pct 0.2
set io_delay   [expr {$clk_period * $clk_io_pct}]

set clk_port [get_ports clock]
create_clock -name clock -period $clk_period $clk_port

set data_inputs [get_ports -filter {DIRECTION == IN && NAME != clock}]
set_input_delay  -clock clock $io_delay $data_inputs
set_output_delay -clock clock $io_delay [get_ports -filter {DIRECTION == OUT}]
