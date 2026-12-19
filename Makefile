PRJ = hpipe
TARGET ?= hpipe.Cli

MILL = ./mill
JAVA = java

TEST_DIR = build/test

TEST_TARGET ?= $(TARGET)Spec
TEST_NAME = $(lastword $(subst ., ,$(TEST_TARGET)))
TEST_TARGET_DIR = $(TEST_DIR)/$(TEST_NAME)

BACKEND_DIR = backend


# Generate / Tests

CONFIG = config/rv32imc.toml
TARGET_DIR = build

verilog:
	@echo Exporting SystemVerilog...
	@$(MILL) $(PRJ).runMain $(TARGET) --target-dir $(TARGET_DIR) --config $(CONFIG)

test-all:
	@echo Conducting all Tests..
	@$(MILL) $(PRJ).test

test:
	@echo Conducting Test for $(TEST_TARGET)
	@$(MILL) $(PRJ).test.testOnly $(TEST_TARGET) -v

test-wave:
	@mkdir -p $(TEST_DIR)
	@rm -rf $(TEST_TARGET_DIR)
	@echo Conducting Test for $(TEST_TARGET) with Vcd
	@$(MILL) $(PRJ).test.testOnly $(TEST_TARGET) --verbose -- -DemitFst=1

format:
	@$(MILL) _.reformat

# Simulation with Verilator

SIM_DIR = sim

APP ?= dummy
APP_DIR = $(SIM_DIR)/app/$(APP)
APP_ELF = $(SIM_DIR)/app/build/$(APP)/$(APP).elf

verilog-sim: TARGET_DIR = $(SIM_DIR)/rtl
verilog-sim: CONFIG = config/sim.toml
verilog-sim: verilog

sim: verilog-sim
	@$(MAKE) -C $(APP_DIR) sim

perf: CONFIG := config/perf.toml
perf: verilog-sim
	@$(MAKE) -C $(APP_DIR) sim

wave: verilog-sim
	@$(MAKE) -C $(APP_DIR) wave

header: verilog-sim
	@$(MAKE) -C $(SIM_DIR) header

gdb-server:
	@$(MAKE) -C $(SIM_DIR) wave

gdb:
	@$(MAKE) -C $(APP_DIR) image
	@riscv64-unknown-elf-gdb --command=script/sim.gdb sim/app/build/$(APP)/$(APP).elf


# FPGA Analysis

FPGA_DIR = $(BACKEND_DIR)/fpga

verilog-fpga: TARGET_DIR = $(FPGA_DIR)/rtl
verilog-fpga: CONFIG = config/fpga.toml
verilog-fpga: verilog

init-fpga: verilog-fpga
	@$(MAKE) -C $(FPGA_DIR) init

fpga: verilog-fpga
	@$(MAKE) -C $(FPGA_DIR) run


# ASIC Analysis

ASIC_DIR = $(BACKEND_DIR)/asic

init-asic:
	@$(MAKE) -C $(ASIC_DIR) init

verilog-asic: TARGET_DIR = $(ASIC_DIR)/rtl
verilog-asic: CONFIG = config/asic.toml
verilog-asic: verilog

asic: verilog-asic
	@echo Analysing backend...
	@$(MAKE) -C $(ASIC_DIR) all
	@echo 
	@echo Backend Analysis Completed
	@echo Reports available at '$(ASIC_DIR)/build'


backend: fpga asic


# Logic Depth Lint

depth-fpga: verilog-fpga
	@$(MAKE) -C backend/depth fpga

depth-asic: verilog-asic
	@$(MAKE) -C backend/depth asic

depth: depth-fpga depth-asic

# Publish

cli:
	@echo Publishing HPipe CLI to out/hpipe/assembly.dest/out.jar...
	@$(MILL) $(PRJ).assembly


MVN_DIR ?= .deps

lib:
	@echo Publishing HPipe as a library to $(MVN_DIR)...
	@$(MILL) $(PRJ).publishM2Local --m2RepoPath $(abspath $(MVN_DIR))

# Clean up

clean:
	@$(MAKE) -C sim clean
	@rm -rf build
