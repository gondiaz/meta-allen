SUMMARY = "ROOT data analysis framework (CERN)"
HOMEPAGE = "https://root.cern"
LICENSE = "LGPL-2.1-or-later"
LIC_FILES_CHKSUM = "file://LICENSE;md5=54920cba1a6a65f455c913d1aa8c6b6f"

# Tag v6-40-02 (annotated tag 1f7f2cf1… points to this commit).
# nobranch=1: pin by commit only, no branch membership check.
SRC_URI = "git://github.com/root-project/root.git;protocol=https;nobranch=1 \
           file://0001-CMakeLists.txt-don-t-reference-hsimple-when-cross-compiling.patch \
           file://0002-interpreter-use-the-host-llvm-tblgen-when-cross-compiling.patch \
           file://0003-run-rootcling-and-root.exe-through-CMAKE_CROSSCOMPILING_EMULATOR.patch \
          "
SRCREV = "d4c0003542952bec9c4edc86c419784a32875e9d"

inherit cmake python3native qemu

DEPENDS = "zlib xz zstd lz4 xxhash openssl freetype nlohmann-json libpcre2"
# libxcrypt: crypt.h + libcrypt for net/auth (TAuthenticate.cxx; glibc no
# longer ships crypt in Yocto)
DEPENDS += "libxcrypt"
# qemu-native (for this MACHINE: qemu-xilinx-native) provides qemu-riscv64
# (user mode), used by root-qemuwrapper below.
DEPENDS += "qemu-native"

# minimal: ROOT core only (I/O, Cling, basic math). No PyROOT, no graphics.
# fail-on-missing: stop at configure instead of trying to download builtins
# (network is disabled outside do_fetch).
# CROSS_TOOLCHAIN_FLAGS_NATIVE: ROOT's bundled LLVM 20 builds its tablegen
# tools in a host sub-build (build/interpreter/llvm-project/llvm/NATIVE).
# Without this it inherits the riscv64 cross compiler and fails linking the
# x86 libzstd ("file in wrong format"). Same fix as oe-core's llvm_git.bb.
# (oe-core's llvm-tblgen-native can't be reused: it is LLVM 22.)
# CMAKE_CROSSCOMPILING_EMULATOR: see do_configure:prepend + patch 0003.
# LLVM_HOST_TRIPLE/LLVM_DEFAULT_TARGET_TRIPLE: otherwise LLVM guesses them on
# the build host (x86_64-unknown-linux-gnu), and the riscv64 Cling then parses
# the riscv64 glibc headers as x86_64 ("bits/wordsize.h: unsupported ABI").
# Same as oe-core's llvm_git.bb. TARGET_SYS = riscv64-poky-linux.
# gnuinstall: FHS layout (fonts/icons/macros/js/cmake under share/root,
# tutorials/README under share/doc/root) instead of /usr/fonts, /usr/tutorials…
# SYSCONFDIR: still needed with gnuinstall. ROOT only applies its etc/root
# default `if(NOT DEFINED CMAKE_INSTALL_SYSCONFDIR)`, and cmake.bbclass already
# passes /etc (likewise lib/include, so libs/headers go to /usr/lib, /usr/include).
# Install prefix: cmake.bbclass passes CMAKE_INSTALL_PREFIX=${prefix} (= /usr).
# CMAKE_CXX_STANDARD=23: Gaudi >= v41r1 takes ROOT's standard and requires
# C++23 (same as allen-core-containers MR !16). It is also the standard Cling
# uses at run time (std.pcm and the module PCMs are built with it).
EXTRA_OECMAKE = " \
    -DCMAKE_CXX_STANDARD=23 \
    -DCROSS_TOOLCHAIN_FLAGS_NATIVE='-DCMAKE_TOOLCHAIN_FILE=${WORKDIR}/toolchain-native.cmake' \
    -DCMAKE_CROSSCOMPILING_EMULATOR=${WORKDIR}/root-qemuwrapper \
    -DLLVM_HOST_TRIPLE=${TARGET_SYS} \
    -DLLVM_DEFAULT_TARGET_TRIPLE=${TARGET_SYS} \
    -Dgnuinstall=ON \
    -DCMAKE_INSTALL_SYSCONFDIR=${sysconfdir}/root \
    -DLLVM_ENABLE_LIBEDIT=OFF \
    -Dminimal=ON \
    -Dfail-on-missing=ON \
    -Dtesting=OFF \
    -Droottest=OFF \
"

# rootcling_stage1, rootcling and root.exe are built for riscv64 and must run
# during the build (dictionaries, C++ module PCMs, modules.idx). Patch 0003
# prefixes them with CMAKE_CROSSCOMPILING_EMULATOR; this wrapper runs them
# under qemu-user with the target sysroot and the freshly built ${B}/lib.
# (Same pattern as oe-core's gobject-introspection qemuwrapper.)
# "exec env": the command line starts with PSEUDO_UNLOAD=1, which plain
# `exec` treats as a program name ("exec: PSEUDO_UNLOAD=1: not found").
do_configure:prepend() {
    cat > ${WORKDIR}/root-qemuwrapper << EOF
#!/bin/sh
exec env ${@qemu_wrapper_cmdline(d, '${STAGING_DIR_HOST}', ['${B}/lib', '${STAGING_DIR_HOST}${libdir}', '${STAGING_DIR_HOST}${base_libdir}'])} "\$@"
EOF
    chmod +x ${WORKDIR}/root-qemuwrapper
}

# --- Packaging ---------------------------------------------------------------
# ROOT's libraries are unversioned (libCore.so …) and are dlopen'ed at run time
# through .rootmap files, so they belong in the runtime package, not -dev.
# Cling also needs at run time: the C++ module files (*.pcm, modules.idx),
# the rootmaps and ROOT's headers (include/), so those go in ${PN} too.
FILES_SOLIBSDEV = ""
FILES:${PN} += " \
    ${libdir}/*.so \
    ${libdir}/*.pcm \
    ${libdir}/*.rootmap \
    ${libdir}/modules.idx \
    ${libdir}/*.py \
    ${includedir} \
"
# (${datadir}/root = ${datadir}/${BPN} is already in the default FILES:${PN})
# CMake config for consumers (find_package(ROOT)) stays in -dev.
FILES:${PN}-dev = "${datadir}/root/cmake"
INSANE_SKIP:${PN} += "dev-so"
# bin/root-config, rootssh (bash) and rootmv, rootprint… (python3)
RDEPENDS:${PN} += "bash python3-core"

# --- Sysroot for consumers (Gaudi, Allen Core) --------------------------------
# ROOTConfig-targets.cmake imports ROOT::root, ROOT::genreflex … and CMake
# fails if those files are missing; genreflex/rootcling also run (under qemu)
# in consumer builds and need ROOT's etc/root (cling runtime headers).
# By default only include/lib/share are staged.
SYSROOT_DIRS += "${bindir} ${sysconfdir}/root"

# --- Build paths (QA buildpaths) ---------------------------------------------
# Text files that are *used* on the target or by consumers record the build
# flags/paths: compiledata.h (ACLiC compiles macros with these flags on the
# board), root-config, RConfigOptions.h, ROOTConfig.cmake (find_package(ROOT)).
# Strip the build-only parts so they describe the installed system:
#   --sysroot=<recipe-sysroot> and -ffile-prefix-map=…  → removed
#   <toolchain dir>/riscv64-poky-linux-g++              → g++
#   <recipe-sysroot>, <recipe-sysroot-native>           → "" (/usr/... remains)
#   ${S}                                                → /usr/src/debug/root/${PV}
do_install:append() {
    for f in ${D}${includedir}/compiledata.h ${D}${includedir}/RConfigOptions.h \
             ${D}${bindir}/root-config ${D}${datadir}/root/cmake/ROOTConfig.cmake; do
        sed -i -e 's#--sysroot=${STAGING_DIR_TARGET}##g' \
               -e 's#-f[a-z]*-prefix-map=[^ "]*##g' \
               -e 's#${STAGING_BINDIR_TOOLCHAIN}/${TARGET_PREFIX}##g' \
               -e 's#${STAGING_DIR_TARGET}##g' \
               -e 's#${STAGING_DIR_NATIVE}##g' \
               -e 's#${S}#/usr/src/debug/root/${PV}#g' $f
    done
    # Python regenerates its byte-code cache; the shipped one embeds build paths.
    rm -rf ${D}${libdir}/__pycache__
    # /usr/bin/python has no provider in Yocto (file-rdeps): use python3.
    sed -i -e '1s#^\#!.*python.*#\#!/usr/bin/env python3#' ${D}${sysconfdir}/root/pdg_table_update.py

    # Cling's C++ standard header path (see "Cling header path" below).
    # Fail if Cling's baked path is not where we put the link.
    cxxincl=$(sed -n 's/^ *#define CLING_CXX_INCL "\(.*\)"$/\1/p' \
              ${B}/interpreter/cling/lib/Interpreter/cling-compiledata.h)
    case "$cxxincl" in
        ${STAGING_DIR_TARGET}${includedir}/c++/*) ;;
        *) bbfatal "CLING_CXX_INCL is not under ${STAGING_DIR_TARGET}${includedir}/c++: '$cxxincl'" ;;
    esac
    install -d ${D}${STAGING_DIR_TARGET}${includedir}
    ln -sfn ${includedir}/c++ ${D}${STAGING_DIR_TARGET}${includedir}/c++
}

# --- Cling header path ------------------------------------------------------------
# At configure time Cling asks the cross g++ for its C++ include dirs and bakes
# them into libCling.so as CLING_CXX_INCL (cling-compiledata.h), i.e. the
# build-time ${STAGING_DIR_TARGET}/usr/include/c++/<gcc version>:… On the target,
# Cling first honours $CLING_CPPSYSINCL, then tries to run riscv64-poky-linux-g++
# (absent), then falls back to CLING_CXX_INCL, which doesn't exist there →
# "cannot extract standard library include paths" + CIFactory.cpp assertion.
# Fix: ship that path in the package as empty dirs + a symlink
#   ${STAGING_DIR_TARGET}/usr/include/c++ -> /usr/include/c++
# so the baked path resolves to the libstdc++-dev headers on the target, for
# every process (also Gaudi/Allen, which start Cling through ROOT I/O). The path
# differs per build dir, but it always matches the libCling.so of the same build
# (checked in do_install). Link target is /usr/..., so no symlink-to-sysroot QA.
# Not staged for consumers (not in SYSROOT_DIRS).
FILES:${PN} += "${STAGING_DIR_TARGET}"
# Cling needs the headers at run time: libstdc++ (the link target), glibc and
# the kernel headers that glibc's include. libstdc++-dev only *recommends*
# glibc-dev (dropped with no-recommends images), so list them explicitly.
RDEPENDS:${PN} += "libstdc++-dev glibc-dev linux-libc-headers-dev"
INSANE_SKIP:${PN} += "dev-deps"
# Binary build artefacts keep build paths by design and can't be rewritten:
# - *.pcm (C++ modules) record the absolute paths of the headers they were
#   built from; ROOT loads them with module validation disabled
#   (TCling.cxx: DisableValidationForModuleKind::All), so stale paths are OK.
# - lib*.so dictionaries embed the build include paths (G__*.cxx payload).
# - root-src: the generated G__*.cxx sources contain those same paths.
# Verify the stripped text files after each build (see WORKLOG).
INSANE_SKIP:${PN} += "buildpaths"
INSANE_SKIP:${PN}-src += "buildpaths"
