#!/usr/bin/env python3
"""Merge bootloader, partition table, otadata, and app into one 8MB image for write_flash 0x0."""
from __future__ import annotations

import pathlib
import sys

FLASH_SIZE = 8 * 1024 * 1024
OFFSETS = (
    (0x0000, "bootloader.bin"),
    (0x8000, "partitions.bin"),
    (0xE000, "boot_app0.bin"),
    (0x10000, "firmware.bin"),
)


def main() -> int:
    root = pathlib.Path(__file__).resolve().parent.parent
    build = root / ".pio" / "build" / "m5dial"
    fw_part = pathlib.Path.home() / ".platformio" / "packages" / "framework-arduinoespressif32" / "tools" / "partitions" / "boot_app0.bin"

    buf = bytearray([0xFF] * FLASH_SIZE)

    for offset, name in OFFSETS:
        if name == "boot_app0.bin":
            path = fw_part
        else:
            path = build / name
        if not path.is_file():
            print(f"Missing {path}", file=sys.stderr)
            return 1
        data = path.read_bytes()
        end = offset + len(data)
        if end > FLASH_SIZE:
            print(f"{path} overflows flash", file=sys.stderr)
            return 1
        buf[offset:end] = data

    out = root / "dist" / "driver-helper-dial-factory.bin"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_bytes(buf)
    print(f"Wrote {out} ({len(buf)} bytes)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
