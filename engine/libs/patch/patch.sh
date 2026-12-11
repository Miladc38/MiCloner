#!/bin/bash
# Re-applies the v1.7.1 thread-safety patch to ARSCLib (see SyncDecode.java). Input: the original upstream jar.
set -e
cd "$(dirname "$0")"
J=/workspace/tools/jdk17/bin
ASM=$(find /workspace/tools/gradle-home/caches/modules-2/files-2.1/org.ow2.asm/asm/9.9 -name 'asm-9.9.jar' | head -1)
rm -rf cls && mkdir cls
$J/javac --release 8 -d cls SyncDecode.java 2>&1 | grep -v "warning" || true
$J/javac -cp $ASM -d cls PatchArsc.java
$J/java -cp cls:$ASM PatchArsc "$1" "$2" cls/com/reandroid/arsc/item/SyncDecode.class
rm -rf cls
