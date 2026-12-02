#!/bin/bash
#
# 发布 Holm 四库 + umbrella 到 mavenLocal 或 Maven Central
#
# 本阶段：主 settings（Android AAR + iOS/JS KMP 变体）；鸿蒙另议。
# 不做物理拆仓：模块仍在本仓，仅发独立 Maven 坐标（ADR 0008）。
#
# 用法：
#   ./publish-maven.sh local
#   CENTRAL_USERNAME=… CENTRAL_PASSWORD=… GPG_KEY_PASSWORD=… ./publish-maven.sh
#
# 凭证（均走环境变量，不落盘）：
#   CENTRAL_USERNAME / CENTRAL_PASSWORD  — central.sonatype.com User Token
#   GPG_KEY_PASSWORD                     — 本机密钥口令
#   GPG_KEY_ID（可选）                   — 默认 E03218FD37956AC6AE94223E041C34E7F024F7A0
#   MAVEN_VERSION（可选）                — 默认 1.0.0-2.31.0

set -euo pipefail

TARGET="${1:-central}"
VERSION="${MAVEN_VERSION:-1.0.0-2.31.0}"
GPG_KEY_ID="${GPG_KEY_ID:-E03218FD37956AC6AE94223E041C34E7F024F7A0}"

# 依赖序：core → renderers/gltf → umbrella
MODULES=(
  holm-core
  holm-renderer-gl
  holm-renderer-wgpu
  holm-gltf
  KuiklyHolmCore
)

publish_local() {
  echo "=============================================="
  echo "Publishing to mavenLocal -> ${VERSION}"
  echo "=============================================="
  TASKS=()
  for m in "${MODULES[@]}"; do
    TASKS+=(":${m}:publishToMavenLocal")
  done
  ./gradlew "${TASKS[@]}" \
    -PmavenVersion="${VERSION}" \
    -PskipSign=true
  for m in "${MODULES[@]}"; do
    echo "  ok io.github.sofarnobug:${m}:${VERSION}"
  done
  echo "mavenLocal OK（四库 + umbrella）"
  echo "GL-only 示例："
  echo "  implementation(\"io.github.sofarnobug:holm-core:${VERSION}\")"
  echo "  implementation(\"io.github.sofarnobug:holm-renderer-gl:${VERSION}\")"
}

publish_central() {
  GPG_BIN="${GPG_BIN:-$(command -v gpg || true)}"
  if [ -z "$GPG_BIN" ]; then
    for c in /opt/homebrew/bin/gpg /usr/local/bin/gpg; do
      [ -x "$c" ] && GPG_BIN=$c && break
    done
  fi
  if [ -z "$GPG_BIN" ]; then
    echo "错误：找不到 gpg，请安装 gnupg 或设置 GPG_BIN" >&2
    exit 1
  fi

  CENTRAL_USER="${CENTRAL_USERNAME:-}"
  CENTRAL_PASS="${CENTRAL_PASS:-${CENTRAL_PASSWORD:-}}"

  if [ -z "$CENTRAL_USER" ] || [ -z "$CENTRAL_PASS" ]; then
    echo "错误：请设置 CENTRAL_USERNAME / CENTRAL_PASSWORD（central.sonatype.com User Token）" >&2
    exit 1
  fi
  if [ -z "${GPG_KEY_PASSWORD:-}" ]; then
    echo "错误：请设置 GPG_KEY_PASSWORD（GPG 密钥口令）" >&2
    exit 1
  fi

  SIGNING_KEY=$("$GPG_BIN" --batch --pinentry-mode loopback --passphrase "$GPG_KEY_PASSWORD" \
    --armor --export-secret-keys "$GPG_KEY_ID")
  if [ -z "$SIGNING_KEY" ]; then
    echo "错误：导出 GPG 私钥失败，请检查 GPG_KEY_ID / GPG_KEY_PASSWORD" >&2
    exit 1
  fi
  export ORG_GRADLE_PROJECT_signingInMemoryKey="$SIGNING_KEY"
  export ORG_GRADLE_PROJECT_signingInMemoryKeyPassword="$GPG_KEY_PASSWORD"

  echo "=============================================="
  echo "Publishing to Maven Central -> ${VERSION}"
  echo "=============================================="
  TASKS=()
  for m in "${MODULES[@]}"; do
    TASKS+=(":${m}:publishAllPublicationsToMavenCentralRepository")
  done
  ./gradlew "${TASKS[@]}" \
    -PmavenVersion="${VERSION}" \
    -PmavenCentralUsername="${CENTRAL_USER}" \
    -PmavenCentralPassword="${CENTRAL_PASS}"
  for m in "${MODULES[@]}"; do
    echo "  ok io.github.sofarnobug:${m}:${VERSION}"
  done
  echo "Maven Central 发布完成（四库 + umbrella）"
  echo "消费方 umbrella：implementation(\"io.github.sofarnobug:KuiklyHolmCore:${VERSION}\")"
  echo "或拆包：holm-core + holm-renderer-gl / holm-renderer-wgpu（+ 可选 holm-gltf）"
}

case "$TARGET" in
  local) publish_local ;;
  central|"") publish_central ;;
  *)
    echo "用法：./publish-maven.sh [local|central]" >&2
    exit 1
    ;;
esac
