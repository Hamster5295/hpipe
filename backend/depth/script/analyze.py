#!/usr/bin/env python3
import argparse
import json
import sys

MEM_TYPES = {"$mem_v2", "$mem", "$mem_v1"}
IGNORED_TYPES = {"$scopeinfo"}

FF_TYPES = {
    "$dff",
    "$dffe",
    "$adff",
    "$adffe",
    "$sdff",
    "$sdffe",
    "$sedff",
    "$sedffe",
    "$aldff",
    "$aldffe",
    "$dffsr",
    "$dffsre",
    "$ff",
}

XILINX_FF_PREFIXES = ("FD", "LD", "SRL")
XILINX_MEM_PREFIXES = ("RAM", "FIFO")
XILINX_DSP_PREFIXES = ("DSP",)
XILINX_IO_TYPES = {
    "IBUF",
    "IBUFDS",
    "IBUFG",
    "IBUFGDS",
    "OBUF",
    "OBUFDS",
    "OBUFT",
    "OBUFTDS",
    "IOBUF",
    "IOBUFDS",
    "BUFG",
    "BUFGCE",
    "BUFGMUX",
    "BUFR",
    "BUFH",
    "BUFIO",
    "BUFO",
}


def parse_param(value):
    if isinstance(value, int):
        return value
    if isinstance(value, str) and value and set(value) <= {"0", "1"}:
        return int(value, 2)
    return value


def is_mem_type(cell_type):
    return cell_type in MEM_TYPES or cell_type.startswith(XILINX_MEM_PREFIXES)


def is_dsp_type(cell_type):
    return cell_type.startswith(XILINX_DSP_PREFIXES)


def is_io_type(cell_type):
    return cell_type in XILINX_IO_TYPES


def is_ff_type(cell_type):
    if is_mem_type(cell_type) or is_dsp_type(cell_type) or is_io_type(cell_type):
        return False
    if cell_type in FF_TYPES:
        return True
    lower = cell_type.lower()
    if "dff" in lower or "latch" in lower:
        return True
    return cell_type.startswith(XILINX_FF_PREFIXES)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("json_file")
    parser.add_argument("--top")
    parser.add_argument("--mode", choices=["generic", "xilinx"])
    parser.add_argument("--mem", choices=["cut", "map"])
    parser.add_argument("--output")
    args = parser.parse_args()

    with open(args.json_file) as f:
        design = json.load(f)

    modules = design["modules"]
    if args.top and args.top in modules:
        top_name = args.top
    elif len(modules) == 1:
        top_name = next(iter(modules))
    else:
        top_name = next(iter(modules))
    module = modules[top_name]

    bit_names = {}
    for name, info in module.get("netnames", {}).items():
        bits = info.get("bits", [])
        hidden = info.get("hide_name", 0)
        width = len(bits)
        for idx, bit in enumerate(bits):
            if not isinstance(bit, int):
                continue
            display = name if width == 1 else f"{name}[{idx}]"
            key = (hidden, len(display), display)
            if bit not in bit_names or key < bit_names[bit][0]:
                bit_names[bit] = (key, display)

    def bit_name(bit, fallback="constant"):
        if not isinstance(bit, int):
            return fallback
        if bit in bit_names:
            return bit_names[bit][1]
        return f"${bit}"

    driver = {}
    comb_cells = {}
    boundary_endpoints = []
    memories = []
    mem_primitives = {}
    hard_macros = {}
    ff_count = 0

    def ports_by_direction(cell, direction):
        result = {}
        dirs = cell.get("port_directions", {})
        conns = cell.get("connections", {})
        for port, port_dir in dirs.items():
            if port_dir == direction:
                result[port] = conns.get(port, [])
        return result

    for cell_name, cell in module.get("cells", {}).items():
        cell_type = cell.get("type", "")
        if cell_type in IGNORED_TYPES:
            continue

        if is_mem_type(cell_type):
            inputs = [
                (port, b)
                for port, bits in ports_by_direction(cell, "input").items()
                for b in bits
                if isinstance(b, int)
            ]
            if cell_type in MEM_TYPES:
                params = cell.get("parameters", {})
                mem_id = params.get("MEMID", cell_name)
                if isinstance(mem_id, str):
                    mem_id = mem_id.lstrip("\\")
                memories.append(
                    {
                        "name": cell_name,
                        "memid": mem_id,
                        "size": parse_param(params.get("SIZE")),
                        "width": parse_param(params.get("WIDTH")),
                        "abits": parse_param(params.get("ABITS")),
                        "rd_ports": parse_param(params.get("RD_PORTS")),
                        "wr_ports": parse_param(params.get("WR_PORTS")),
                        "inputs": inputs,
                    }
                )
                for port, bit in inputs:
                    boundary_endpoints.append(
                        (bit, f"MEM {mem_id}.{port} ({bit_name(bit)})")
                    )
            else:
                mem_primitives[cell_type] = mem_primitives.get(cell_type, 0) + 1
                for port, bit in inputs:
                    boundary_endpoints.append(
                        (bit, f"MEM {cell_type} {bit_name(bit)}")
                    )
            continue

        if is_dsp_type(cell_type):
            hard_macros[cell_type] = hard_macros.get(cell_type, 0) + 1
            for port, bits in ports_by_direction(cell, "input").items():
                for bit in bits:
                    if isinstance(bit, int):
                        boundary_endpoints.append(
                            (bit, f"DSP {cell_type} {bit_name(bit)}")
                        )
            continue

        if is_io_type(cell_type):
            for port, bits in ports_by_direction(cell, "input").items():
                for bit in bits:
                    if isinstance(bit, int):
                        boundary_endpoints.append(
                            (bit, f"BUF {cell_type} {bit_name(bit)}")
                        )
            continue

        if is_ff_type(cell_type):
            ff_count += 1
            for port, bits in ports_by_direction(cell, "input").items():
                for bit in bits:
                    if isinstance(bit, int):
                        boundary_endpoints.append((bit, f"FF {bit_name(bit)}"))
            continue

        inputs = []
        outputs = []
        for port, bits in ports_by_direction(cell, "input").items():
            inputs.extend(b for b in bits if isinstance(b, int))
        for port, bits in ports_by_direction(cell, "output").items():
            outputs.extend(b for b in bits if isinstance(b, int))
        if not outputs:
            continue
        comb_cells[cell_name] = {
            "name": cell_name,
            "type": cell_type,
            "in_bits": inputs,
            "out_bits": outputs,
        }
        for bit in outputs:
            driver[bit] = cell_name

    for port, info in module.get("ports", {}).items():
        if info.get("direction") == "output":
            bits = info.get("bits", [])
            width = len(bits)
            for idx, bit in enumerate(bits):
                if not isinstance(bit, int):
                    continue
                label = bit_name(bit, port)
                boundary_endpoints.append((bit, f"OUT {label}"))

    sys.setrecursionlimit(100000)
    memo = {}
    visiting = set()

    def cell_level(cell_name):
        if cell_name in memo:
            return memo[cell_name]
        if cell_name in visiting:
            return (0, None)
        visiting.add(cell_name)
        cell = comb_cells[cell_name]
        best_level = -1
        best_bit = None
        for bit in cell["in_bits"]:
            if isinstance(bit, int) and bit in driver:
                level, _ = cell_level(driver[bit])
            else:
                level = 0
            if level > best_level:
                best_level = level
                best_bit = bit
        if best_level < 0:
            result = (1, None)
        else:
            result = (best_level + 1, best_bit)
        visiting.remove(cell_name)
        memo[cell_name] = result
        return result

    def bit_level(bit):
        if not isinstance(bit, int):
            return (0, None)
        if bit in driver:
            return cell_level(driver[bit])
        return (0, None)

    endpoints = []
    for bit, label in boundary_endpoints:
        level, _ = bit_level(bit)
        endpoints.append((level, bit, label))

    def trace(bit):
        chain = []
        current = bit
        seen = set()
        while isinstance(current, int) and current in driver:
            cell_name = driver[current]
            if cell_name in seen:
                break
            seen.add(cell_name)
            cell_level(cell_name)
            cell = comb_cells[cell_name]
            chain.append((cell_name, current))
            _, best_in = memo[cell_name]
            if best_in is None:
                current = None
                break
            current = best_in
        chain.reverse()
        return current, chain

    endpoints.sort(key=lambda item: (-item[0], item[2], str(item[1])))
    best_level, best_bit, best_label = endpoints[0] if endpoints else (0, None, "none")
    start_bit, chain = trace(best_bit) if best_bit is not None else (None, [])

    lines = []
    lines.append("Depth Analysis")
    lines.append("==============")
    lines.append(f"Top module: {top_name}")
    if args.mode:
        lines.append(f"Mode: {args.mode}")
    if args.mem:
        lines.append(f"Memory handling: {args.mem}")
    lines.append(f"Combinational cells: {len(comb_cells)}")
    lines.append(f"Sequential cells: {ff_count}")

    if memories:
        lines.append("")
        lines.append(f"Memories ({len(memories)}, treated as timing boundaries):")
        for mem in sorted(memories, key=lambda m: m["name"]):
            lines.append(
                "  - {}: {} x {} (ABITS={}, RD_PORTS={}, WR_PORTS={})".format(
                    mem["memid"],
                    mem["size"],
                    mem["width"],
                    mem["abits"],
                    mem["rd_ports"],
                    mem["wr_ports"],
                )
            )

    if mem_primitives:
        lines.append("")
        lines.append("Memory primitives (timing boundaries):")
        for cell_type, count in sorted(mem_primitives.items()):
            lines.append(f"  - {cell_type}: {count}")

    if hard_macros:
        lines.append("")
        lines.append("Hard macros (timing boundaries):")
        for cell_type, count in sorted(hard_macros.items()):
            lines.append(f"  - {cell_type}: {count}")

    if args.mem == "cut" and not memories and not mem_primitives:
        lines.append("")
        lines.append("Memories (0)")

    lines.append("")
    lines.append(f"Longest combinational path: {best_level} levels")
    if best_bit is not None:
        lines.append(f"  endpoint: {best_label}")
        lines.append("")
        lines.append(f"    0: {bit_name(start_bit)}")
        for index, (cell_name, out_bit) in enumerate(chain, 1):
            cell = comb_cells[cell_name]
            lines.append(
                f"    {index}: {bit_name(out_bit)} (via {cell['type']} {cell_name})"
            )

    if endpoints:
        lines.append("")
        lines.append("Top endpoints:")
        seen_labels = set()
        shown = 0
        for level, bit, label in endpoints:
            if label in seen_labels:
                continue
            seen_labels.add(label)
            start, _ = trace(bit)
            lines.append(f"  {level:4d}  {label} <- {bit_name(start)}")
            shown += 1
            if shown >= 10:
                break

    report = "\n".join(lines) + "\n"
    sys.stdout.write(report)
    if args.output:
        with open(args.output, "w") as f:
            f.write(report)


if __name__ == "__main__":
    main()
