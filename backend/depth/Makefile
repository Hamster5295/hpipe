TOP ?= HPipe
MEM ?= cut
ASIC_MODE ?= generic
FPGA_MODE ?= xilinx
FPGA_FAMILY ?= xc7

YOSYS ?= yosys
PYTHON ?= python3

SCRIPT_DIR = script
BUILD_DIR = build
REPORT_DIR = report

ASIC_RTL_DIR = ../asic/rtl
FPGA_RTL_DIR = ../fpga/rtl
ASIC_VSRCS = $(shell find $(ASIC_RTL_DIR) -name "*.sv" 2>/dev/null)
FPGA_VSRCS = $(shell find $(FPGA_RTL_DIR) -name "*.sv" 2>/dev/null)

DEFAULT_GOAL := all

.PHONY: all asic fpga clean

all: asic fpga

asic:
	@test -n "$(ASIC_VSRCS)" || { echo "No SystemVerilog files found in $(ASIC_RTL_DIR). Run 'make verilog-asic' from the project root first."; exit 1; }
	@mkdir -p $(BUILD_DIR)/asic $(REPORT_DIR)/asic
	@echo tcl $(SCRIPT_DIR)/depth.tcl $(TOP) \"$(ASIC_VSRCS)\" $(ASIC_MODE) $(MEM) $(FPGA_FAMILY) $(abspath $(BUILD_DIR)/asic/depth.json) | $(YOSYS) -q -g -l $(BUILD_DIR)/asic/yosys.log -s -
	@rm -f abc.history
	@$(PYTHON) $(SCRIPT_DIR)/analyze.py $(abspath $(BUILD_DIR)/asic/depth.json) --top $(TOP) --mode $(ASIC_MODE) --mem $(MEM) --output $(abspath $(REPORT_DIR)/asic/depth.rpt)

fpga:
	@test -n "$(FPGA_VSRCS)" || { echo "No SystemVerilog files found in $(FPGA_RTL_DIR). Run 'make verilog-fpga' from the project root first."; exit 1; }
	@mkdir -p $(BUILD_DIR)/fpga $(REPORT_DIR)/fpga
	@echo tcl $(SCRIPT_DIR)/depth.tcl $(TOP) \"$(FPGA_VSRCS)\" $(FPGA_MODE) $(MEM) $(FPGA_FAMILY) $(abspath $(BUILD_DIR)/fpga/depth.json) | $(YOSYS) -q -g -l $(BUILD_DIR)/fpga/yosys.log -s -
	@rm -f abc.history
	@$(PYTHON) $(SCRIPT_DIR)/analyze.py $(abspath $(BUILD_DIR)/fpga/depth.json) --top $(TOP) --mode $(FPGA_MODE) --mem $(MEM) --output $(abspath $(REPORT_DIR)/fpga/depth.rpt)

clean:
	@rm -rf $(BUILD_DIR) $(REPORT_DIR) abc.history
