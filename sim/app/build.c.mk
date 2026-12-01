CROSS_COMPILE := riscv64-unknown-elf-

AS        = $(CROSS_COMPILE)gcc
CC        = $(CROSS_COMPILE)gcc
CXX       = $(CROSS_COMPILE)g++
LD        = $(CROSS_COMPILE)ld
AR        = $(CROSS_COMPILE)ar
OBJDUMP   = $(CROSS_COMPILE)objdump
OBJCOPY   = $(CROSS_COMPILE)objcopy
READELF   = $(CROSS_COMPILE)readelf

include ../sim.mk

COMMON_DIR  := ../common
COMMON_SRCS := $(shell find $(COMMON_DIR) -name "*.[cS]")
SRCS        += $(COMMON_SRCS)

# Objects built from the shared common sources live in one fixed directory so
# that every app reuses them. The path is relative with no "..", which keeps the
# target recorded in the generated .d files identical for every app, so
# -include $(DEPS) always matches.
COMMON_OBJ_DIR := $(BUILD_DIR)/common

APP_SRCS    := $(filter-out $(COMMON_SRCS),$(SRCS))
APP_OBJS    := $(addprefix $(OBJ_DIR)/, $(addsuffix .o, $(basename $(APP_SRCS))))
COMMON_OBJS := $(addprefix $(COMMON_OBJ_DIR)/, $(addsuffix .o, $(notdir $(basename $(COMMON_SRCS)))))

OBJS      = $(APP_OBJS) $(COMMON_OBJS)
DEPS      = $(OBJS:.o=.d)
LINKAGE   = $(OBJS)
LDSCRIPTS += ../linker.ld

INCS += include ../common/include
INCFLAGS += $(addprefix -I, $(INCS))

# General
OPTFLAGS += -O2
CFLAGS   += $(OPTFLAGS) -MMD -Wall -Werror -g $(INCFLAGS) \
            -fno-asynchronous-unwind-tables -fno-builtin -fno-stack-protector \
            -Wno-main -U_FORTIFY_SOURCE -fvisibility=hidden
CXXFLAGS +=  $(CFLAGS) -ffreestanding -fno-rtti -fno-exceptions
ASFLAGS  += -MMD $(INCFLAGS)
LDFLAGS  += -z noexecstack $(addprefix -T, $(LDSCRIPTS)) --gc-sections

# RV Specific
COMMON_CFLAGS := -fno-pic -mcmodel=medany -mstrict-align -march=rv32imc_zicsr -mabi=ilp32
CFLAGS        += $(COMMON_CFLAGS) -static
ASFLAGS       += $(COMMON_CFLAGS) -O0
LDFLAGS       += -melf32lriscv -nostdlib -L$(shell find $(RISCV_HOME)/lib/gcc -regex '.*/rv32imac/ilp32')

# Emulator Specific
CFLAGS    += -fdata-sections -ffunction-sections
LDFLAGS   += --defsym=_pmem_start=0x80000000 --defsym=_entry_offset=0x0
LDFLAGS   += --gc-sections 

### Rule (compile): a single `.c` -> `.o` (gcc)
$(OBJ_DIR)/%.o: %.c
	@mkdir -p $(dir $@) && echo + CC $<
	@$(CC) -std=gnu11 $(CFLAGS) -c -o $@ $(realpath $<)

### Rule (compile): a single `.cc` -> `.o` (g++)
$(OBJ_DIR)/%.o: %.cc
	@mkdir -p $(dir $@) && echo + CXX $<
	@$(CXX) -std=c++17 $(CXXFLAGS) -c -o $@ $(realpath $<)

### Rule (compile): a single `.cpp` -> `.o` (g++)
$(OBJ_DIR)/%.o: %.cpp
	@mkdir -p $(dir $@) && echo + CXX $<
	@$(CXX) -std=c++17 $(CXXFLAGS) -c -o $@ $(realpath $<)

### Rule (compile): a single `.S` -> `.o` (gcc, which preprocesses and calls as)
$(OBJ_DIR)/%.o: %.S
	@mkdir -p $(dir $@) && echo + AS $<
	@$(AS) $(ASFLAGS) -c -o $@ $(realpath $<)

### Rule (compile): shared common sources -> `$(COMMON_OBJ_DIR)/*.o`
$(COMMON_OBJ_DIR)/%.o: $(COMMON_DIR)/%.c
	@mkdir -p $(dir $@) && echo + CC $<
	@$(CC) -std=gnu11 $(CFLAGS) -c -o $@ $(realpath $<)

$(COMMON_OBJ_DIR)/%.o: $(COMMON_DIR)/%.S
	@mkdir -p $(dir $@) && echo + AS $<
	@$(AS) $(ASFLAGS) -c -o $@ $(realpath $<)

### Rule (link): objects (`*.o`) and libraries (`*.a`) -> `IMAGE.elf`, the final ELF binary to be packed into image (ld)
$(IMAGE).elf: $(LINKAGE) $(LDSCRIPTS)
	@echo + LD $(IMAGE).elf
	@$(LD) $(LDFLAGS) -o $@ --start-group $(LINKAGE) -lgcc --end-group -M=$(IMAGE).map
	@$(OBJDUMP) -d $(IMAGE).elf > $(IMAGE).dump
	@echo + OBJCOPY $(IMAGE).bin
	@$(OBJCOPY) -S -O binary $(IMAGE).elf $(IMAGE).bin

image:: $(IMAGE).elf

-include $(DEPS)
