#ifndef __PERIPHERAL_H
#define __PERIPHERAL_H

#include "common.h"

#define UART_BASE 0x10000000
#define SIM_RESULT_BASE 0xf0000000

void uart_send(u8 c);


#endif // __PERIPHERAL_H