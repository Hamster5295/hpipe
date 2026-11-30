#include "common.h"
#include "peripheral.h"

void stop(int ret) {
  *((uint8_t *)SIM_RESULT_BASE) = ret;
  while (1) {
  }
}
