#!/usr/bin/env bash
# UI 色彩门禁：扫描 app UI Compose 源码，禁止 Color(0x...) 字面量与命名色（Color.Transparent 允许）。
set -u
scan_dirs=("app/src/main/java/com/sasa/box/ui")

hex_hits=$(grep -rnE "Color\(0x" "${scan_dirs[@]}" 2>/dev/null || true)
named_hits=$(grep -rnE "Color\.(Black|White|DarkGray|Gray|LightGray|Red|Green|Blue|Yellow|Cyan|Magenta)" "${scan_dirs[@]}" 2>/dev/null || true)

if [ -n "$hex_hits" ] || [ -n "$named_hits" ]; then
  echo "::error::发现硬编码颜色字面量/命名色，请改用 MaterialTheme.colorScheme："
  [ -n "$hex_hits" ] && echo "$hex_hits"
  [ -n "$named_hits" ] && echo "$named_hits"
  exit 1
fi
echo "UI 色彩门禁通过：无 Color(0x...) 字面量与禁用命名色"
