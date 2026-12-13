# HPipe

Hamster's Pipelined RISC-V CPU Core (RV32IMC)

This design is for learning purpose


## Quick Start

Export to SystemVerilog
```bash
make verilog
```

Run specific App with HPipe simulator
```bash
make sim APP=rv-tests    # Folder names in `sim/app`, except `common`, are valid app names
make wave APP=rv-tests   # With waveform generated under `sim/app/build/<name>/<name>.fst`
```

Run with a GDB session
```bash
make gdb-server

# In another shell
make gdb APP=rv-tests
```

Run Backend Analysis:

Use vivado to run a FPGA synthesis and get reports
```bash
make init-fpga # This only need to run once
make fpga
```

Use yosys-based tools to run a ASIC synthesis and get reports
```bash
make init-asic # This only need to run once
               # Might require a really long time as PDK will be downloaded
make asic
```

## Architecture

This Core implements a 6-stage pipelined CPU.  

Currently it supports RV32IMC_izcsr, but more extensions are on the way.


### IF & BTB

The IF stage involves a mixture of branch prediction modules:
- `TargetBuffer`: A address cache that stores branch target, adopting a 2-way group assosiation
- `HistTable`: 2-bit saturation counters for prediction of b-class instructions (`beq`, `bne`, etc.)
- `RetAddrStack`: A LIFO stack that pushes and pops function exits

The Penalty of branch miss is **3 cycles**.


### ID

The ID stage decodes each instruction into uops that determines the behavour of EX and MEM stages.


### SG

The SG stage differs HPipe from classical 5-stage CPUs.  

SG is short of "Source Generation", at which stage would the oprands for EX and MEM stages be generated through either reading `RegFile`, `CsrFile` or receiving from Feed-Forwards.

This stage is introduced as timing is not sufficient for `Decoder` and Source Generation to work in the same stage.


### EX

The EX stage currently uses **Carry Lookahead Adder**, **Radix-4 Booth Multiplier** and **SRT-4 Divider** as its arithmatic implemention

- The **Carry Lookahead Adder** implements a *group-of-4* hierarchy, i.e. at most 4 adders shares a **Carry Lookahead Unit**
- The **Radix-4 Booth Multiplier** currently produces result in 1 cycle, which might have impact on frequency
- The **SRT-4 Divider** requires 16 cycles for a normal divide operation

Note that DSP Macros are used when specified `Fpga = true` in parameters


### MEM

The MEM stage uses a simple interface to interact with MMIOs. AXI support is planned.


### WB

The WB stage signals whether a valid instruction is retired.


### Feed Forward

There is only one primary paths to forward:

1. SG

The SG stage requires up-to-date source data (`rs1` & `rs2`). Thus, if `rs1` or `rs2` will be written by the instructions executing in EX or MEM stage, the dest data should be forwarded to SG.

- EX -> SG: No stalls/bubbles required
- MEM -> SG: No stalls/bubbles required
- EX(needs MEM) -> SG: 1 cycle's stall


## PPA

### CoreMark

**Default (BTB 32 Entries)**: 
- Perf       = 2.1065 CoreMark/Hz
- IPC        = 0.6071
- BranchMiss = 17.3775%

**Default (BTB 512 Entries)**: 
- Perf       = 2.1670 CoreMark/Hz
- IPC        = 0.6245
- BranchMiss = 11.4056%


### FPGA

Characteristics were estimated using Xilinx part `xc7a200t`

**Default**

- Power = 548mW
- Clock Freq = 187.8MHz
- Utilization
  - LUT = 4522
  - FF  = 3470
  - DSP = 4

**BTB Depth = 512**

- Power = 550mW
- Clock Freq = 173.1MHz
- Utilization
  - LUT = 4968
  - FF  = 3699
  - DSP = 4


### ASIC

Characteristics were estimated using [icsprout55](https://github.com/openecos-projects/icsprout55-pdk) 55nm PDK

**Default**

- Power = 32.13 mW
- Clock Freq = 373.4 MHz
- Area = 81998.84 um2

**BTB Depth = 512**

- Power = 146.89 mW
- Clock Freq = 416.6 MHz
- Area = 359614.08 um2

> [!NOTE]
>
> The BTB is not optimized by SRAM macros in ASIC synthesis. The results are only for reference.

## Road Map
- [x] Enable GDB Debugging
- [x] Testbenches & Unit Tests using `verilator` and [`riscv-tests`](https://github.com/riscv-software-src/riscv-tests)  
- [x] RV32M extension  
- [x] Yosys-based backend analysis
- [x] Branch Prediction & Optimized Branch Penalty
- [x] CSRs supporting M mode
- [x] RV32C extension
- [ ] PLIC & CLINT
- [ ] Zephyr OS
- [ ] L1 Cache & TLB
- [ ] AXI Bus
- [x] Coremark Bench

## ScreenShots
1. HPipe under simulation, passing every isa test in `riscv-tests`
![HPipe under simulation, passing every isa test in `riscv-tests`](docs/assets/sim.png)

2. Waveform of a running HPipe
![Waveform when HPipe is running](docs/assets/waveform.png)

3. Coremark result ran by HPipe
![Coremark result ran by HPipe](docs/assets/coremark.png)

## Acknowledgements

This project exists with the help of the Open Source Community.  

Thanks
- [The YSYX Project](https://ysyx.oscc.cc/) for providing a comprehensive walkthough of the Processor full-stack design & validation, along with a set of open source projects. The transplant of `riscv-tests` and `backend` won't exist without it.
- [mini-gdbstub](https://github.com/RinHizakura/mini-gdbstub) for providing a really simple gdb server framework
- [Spike](https://github.com/riscv-software-src/riscv-isa-sim) for providing a comprehensive reference model