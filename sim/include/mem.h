#ifndef __MEM_H
#define __MEM_H

#include <stdint.h>

#define MEM_SIZE (64 * 1024)

typedef struct {
  bool valid;
  uint32_t data;
  bool excp;
} read_resp_t;

typedef struct {
  bool valid;
  bool excp;
} write_resp_t;

uint8_t *mem_ptr();
uint32_t mem_read(uint32_t addr, bool *exception);
void mem_write(uint32_t addr, uint32_t data, uint32_t mask, bool *exception);
uint32_t mem_addr_trans(uint32_t addr);

void mem_inst_step();
bool mem_inst_req(uint32_t addr);
bool mem_inst_resp(read_resp_t *result);

void mem_read_step();
bool mem_read_req(uint32_t addr);
bool mem_read_resp(read_resp_t *result);

void mem_write_step();
bool mem_write_req(uint32_t addr, uint32_t data, uint32_t mask);
bool mem_write_resp(write_resp_t *result);

#endif // __MEM_H