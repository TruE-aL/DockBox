#!/usr/bin/env bash
# UI 色彩门禁：除 sasa-ui 主题与 app/ui/theme 外禁止硬编码 Color(0x...) 字面量。
set -u
hits=$(grep -rn "Color(0x" app/src/main/java sasa-ui/src/main/java 2>/dev/null \
  | grep -v "app/src/main/java/com/sasa/box/ui/theme/" \
  | grep -v "sasa-ui/src/main/java/com/sasa/box/ui/calm/CalmTheme.kt" || true)
if [ -n "$hits" ]; then
  echo "::error::发现主题之外的硬编码颜色字面量："
  echo "$hits"
  exit 1
fi
echo "UI 色彩门禁通过：主题之外无 Color(0x...) 字面量"
