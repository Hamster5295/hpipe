TOP = HPipe

VERILATOR := verilator

BUILD_DIR = build
OBJ_DIR = $(BUILD_DIR)/obj/sim
LIB_DIR = $(BUILD_DIR)/obj
BIN_NAME = emu
BIN = $(BUILD_DIR)/$(BIN_NAME)
CHIPERF_NAME = hpipe.chiperf

$(shell mkdir -p $(OBJ_DIR))

ifdef APP_DIR
SIMFLAGS += -b$(APP_DIR)
SIMFLAGS += -t$(basename $(APP_DIR)).fst
endif

ifdef CYCLES
SIMFLAGS += -n$(CYCLES)
endif

ifdef DIFF
SIMFLAGS += -d
endif

LIB = lib
LIB_LIST += libgdbstub.a libriscv.so
LIBS = $(addprefix $(LIB_DIR)/, $(LIB_LIST))

# CFLAGS += $(addprefix -I, $(abspath include)) 
CFLAGS += $(addprefix -I, $(abspath $(OBJ_DIR))) 
CFLAGS += $(addprefix -I, $(abspath include)) 
CFLAGS += $(addprefix -I, $(abspath lib/mini-gdbstub/include)) 
CFLAGS += $(addprefix -I, $(abspath lib/spike/build/include)) 
CFLAGS += -s -O3
CFLAGS += -Wno-write-strings

VFLAGS += --no-timing		# handle #x delays 

# LDFLAGS += $(addprefix -L, /usr/lib)
LDFLAGS += $(addprefix -L, $(abspath $(LIB_DIR)))
LDFLAGS += $(addprefix -l, "gdbstub")
LDFLAGS += -Wl,-rpath,$(abspath $(LIB_DIR)) $(addprefix -l, "riscv")

CSRCS = $(shell find -L src -name "*.c") $(shell find -L src -name "*.cpp")
VSRCS = $(shell find -L rtl -name "*.sv")
SRCS = $(VSRCS) $(CSRCS)

$(LIBS): 
	@$(MAKE) -C $(LIB) all LIB_DIR=$(abspath $(LIB_DIR))

build: $(LIBS)
	-@rm $(BIN)
	@verilator --cc --build -j 0 				\
		$(SRCS) 								\
		$(VFLAGS) 								\
		$(addprefix -LDFLAGS , $(LDFLAGS)) 		\
		$(addprefix -CFLAGS , $(CFLAGS)) 		\
		--top $(TOP) 							\
		--Mdir $(OBJ_DIR) 						\
		--exe -o $(abspath $(BIN))

header: OBJ_DIR = $(BUILD_DIR)/obj/wave	
header: VFLAGS += --trace-fst
header: CFLAGS += $(addprefix -D,ENABLE_TRACE)
header: build	

sim: build
	@cd $(BUILD_DIR) && ./$(BIN_NAME) $(SIMFLAGS)
	-@cd $(BUILD_DIR) && gzip -f ./$(CHIPERF_NAME)

wave: header sim

clean:
	@rm -rf $(BUILD_DIR)
	@rm -rf app/$(BUILD_DIR)
	@rm -rf rtl/*

.PHONY: build clean sim wave