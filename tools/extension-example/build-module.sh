#!/bin/bash
# Builds the example extension's module (module-src/textkit.c) into example.textkit/module.wasm: LLVM's clang and wasm-ld
# (Homebrew: brew install llvm lld). The result is committed.
set -euo pipefail
cd "$(dirname "$0")"
LLVM="${LLVM:-/opt/homebrew/opt/llvm/bin}"
LD_DIR="${LLD:-/opt/homebrew/bin}"
mkdir -p build
"$LLVM/clang" --target=wasm32 -mcpu=mvp -O2 -ffreestanding -fno-builtin -nostdlib -std=c17 -c module-src/textkit.c -o build/textkit.o
"$LD_DIR/wasm-ld" --no-entry --strip-all --gc-sections --initial-memory=262144 -z stack-size=65536 build/textkit.o -o example.textkit/module.wasm
ls -l example.textkit/module.wasm
