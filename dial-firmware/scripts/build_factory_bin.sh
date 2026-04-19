#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BUILD="${ROOT}/.pio/build/m5dial"
OUT="${ROOT}/dist/driver-helper-dial-factory.bin"

FRAMEWORK_PARTS="${HOME}/.platformio/packages/framework-arduinoespressif32/tools/partitions"
BOOT_APP0="${FRAMEWORK_PARTS}/boot_app0.bin"

if [[ ! -f "${BUILD}/firmware.bin" ]]; then
  echo "Run: cd ${ROOT} && pio run -e m5dial" >&2
  exit 1
fi
if [[ ! -f "${BOOT_APP0}" ]]; then
  echo "Missing ${BOOT_APP0} (Arduino-ESP32 package)" >&2
  exit 1
fi

mkdir -p "${ROOT}/dist"

python3 "${ROOT}/scripts/merge_factory_bin.py"

ls -la "${OUT}"
