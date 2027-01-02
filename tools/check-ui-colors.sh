#!/usr/bin/env bash
# UI 色彩门禁：仅扫描约定的 Compose UI 范围；Android framework 的 android.graphics.Color
# 与调试画廊/主题令牌文件不计入同一规则。
# 禁止：Color(0x...) 字面量，以及 Color.Black/White/Gray/... 命名常量（Color.Transparent 允许）。
set -u
scan_dirs=(
  "app/src/main/java/com/sasa/box/ui"
  "sasa-ui/src/main/java"
)

hex_hits=$(grep -rnE "Color\(0x" "${scan_dirs[@]}" 2>/dev/null \
  | grep -v "app/src/main/java/com/sasa/box/ui/theme/" \
  | grep -v "sasa-ui/src/main/java/com/sasa/box/ui/calm/CalmTheme.kt" || true)

named_hits=$(grep -rnE "Color\.(Black|White|DarkGray|Gray|LightGray|Red|Green|Blue|Yellow|Cyan|Magenta)" "${scan_dirs[@]}" 2>/dev/null \
  | grep -v "app/src/main/java/com/sasa/box/ui/theme/" \
  | grep -v "sasa-ui/src/main/java/com/sasa/box/ui/calm/CalmTheme.kt" || true)

if [ -n "$hex_hits" ] || [ -n "$named_hits" ]; then
  echo "::error::发现主题之外的硬编码颜色字面量/命名色："
  [ -n "$hex_hits" ] && echo "$hex_hits"
  [ -n "$named_hits" ] && echo "$named_hits"
  exit 1
fi
echo "UI 色彩门禁通过：主题之外无 Color(0x...) 字面量与禁用命名色"
