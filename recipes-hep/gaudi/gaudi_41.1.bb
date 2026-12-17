SUMMARY = "Gaudi event-processing framework (CERN)"
HOMEPAGE = "https://gitlab.cern.ch/gaudi/Gaudi"
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://LICENSE;md5=e23fadd6ceef8c618fc1c65191d846fa"

# Tag v41r1 (Allen Core gdiazlop-nightlies requires Gaudi >= 41.1; same version
# as allen-core-containers MR !16).
SRC_URI = "git://gitlab.cern.ch/gaudi/Gaudi.git;protocol=https;nobranch=1 \
           file://0001-GaudiToolbox-run-target-tools-through-CMAKE_CROSSCOMPILING_EMULATOR.patch \
           file://0002-GaudiToolbox-pass-GAUDI_GENREFLEX_OPTIONS-to-genreflex.patch \
           file://0003-NodesPIDs-name-the-JSpin-InvalidSpin-enum.patch \
          "
# 0001: run target tools (genreflex, listcomponents, genconf, genconfuser.py)
#       through qemu, see do_configure:prepend.
# 0002: GAUDI_GENREFLEX_OPTIONS, used for --noIncludePaths (see EXTRA_OECMAKE).
# 0003: name the anonymous enum in JSpin (NodesPIDs.h). Clang names anonymous
#       types "(unnamed enum at <absolute source path>:line:col)" and genreflex
#       stores that in GaudiPartPropDict: a build path in gaudi-src (buildpaths).
#       JSpin::InvalidSpin is unchanged.
# Dropped with v41r1 (fixed upstream):
# - v40r5 0002 (TSSLSocket::SetUpSSL in RootFileHandler): the SSL code is gone.
# - v40r5 0005 (read *.components from the plugin service's own dir):
#   getPluginSearchPath() now ends with the library's own dir (/usr/lib).
SRCREV = "4c11ceb31c4b0b2e906f20073a54cfa5b455bb61"

inherit cmake pkgconfig python3native python3-dir qemu

# From cmake/GaudiDependencies.cmake (v41r1). Boost: filesystem regex thread
# python unit_test_framework program_options log log_setup graph atomic chrono
# date_time headers; Python >= 3.12; ROOT >= 6.36: Core RIO Hist Thread Matrix
# MathCore Net XMLIO Tree TreePlayer Graf3d Graf Gpad ROOTNTuple (built by our
# minimal ROOT). v41r1 no longer uses range-v3, ZLIB or librt. zstd (optional,
# GAUDI_USE_ZSTD, default ON as in allen-core-containers): Gaudi::NTuple::DiskBuffer
# compression in GaudiUtils, found via pkg-config (libzstd).
# C++ standard: Gaudi takes ROOT's (ROOT_CXX_STANDARD) and requires >= 23, so
# ROOT must be built with CMAKE_CXX_STANDARD=23 (root_6.40.02.bb).
DEPENDS = "boost root python3 tbb util-linux-libuuid microsoft-gsl fmt nlohmann-json zstd"
# qemu-native provides qemu-riscv64 (user mode), used by gaudi-qemuwrapper below.
DEPENDS += "qemu-native"

# CMAKE_CROSSCOMPILING_EMULATOR: see do_configure:prepend + patch 0001.
# Python_INCLUDE_DIR/Python_LIBRARY: find_package(Python … Development) would
# otherwise take the headers of python3-native (x86_64 pyconfig.h) while
# linking the target libpython. The interpreter stays the native one
# (build-time scripts: genconfuser.py, scan_dict_deps, merge_confdb2_parts).
# GAUDI_INSTALL_PYTHONDIR (relative to the prefix): default "python" puts the
# Python packages in /usr/python, which is not on Python's path; use the
# standard site-packages (= PYTHON_SITEPACKAGES_DIR). GaudiConfig.cmake follows it.
# GAUDI_GENREFLEX_OPTIONS=--noIncludePaths (patch 0002): by default genreflex
# stores the build-time -I dirs (work dir paths) in every dictionary
# (includePaths[] in *Dict.cxx / lib*Dict.so). Without them Cling finds Gaudi's
# headers through the standard include dir (/usr/include, gaudi-dev) and
# $ROOT_INCLUDE_PATH, at build time too (Gaudi's `run` env sets it).
EXTRA_OECMAKE = " \
    -DGAUDI_GENREFLEX_OPTIONS=--noIncludePaths \
    -DCMAKE_INSTALL_MESSAGE=NEVER \
    -DCMAKE_CROSSCOMPILING_EMULATOR=${WORKDIR}/gaudi-qemuwrapper \
    -DGAUDI_CROSS_PYTHON=${WORKDIR}/gaudi-target-python \
    -DPython_INCLUDE_DIR=${STAGING_INCDIR}/${PYTHON_DIR} \
    -DPython_LIBRARY=${STAGING_LIBDIR}/lib${PYTHON_DIR}.so \
    -DGAUDI_INSTALL_PYTHONDIR=${baselib}/${PYTHON_DIR}/site-packages \
    -DGAUDI_USE_AIDA=OFF \
    -DGAUDI_USE_XERCESC=OFF \
    -DGAUDI_USE_CLHEP=OFF \
    -DGAUDI_USE_HEPPDT=OFF \
    -DGAUDI_USE_ZSTD=ON \
    -DGAUDI_USE_CUDA=OFF \
    -DBUILD_TESTING=OFF \
"

# genreflex (equivalent issue to ROOT's rootcling, from the target ROOT in the sysroot),
# listcomponents and genconf (built here) are riscv64 binaries that Gaudi runs
# at build time through its `run` env script. Patch 0001 makes that
# `run <emulator> <tool>`; this wrapper runs the tool under qemu-user with the
# target sysroot. Differences from ROOT's root-qemuwrapper:
# - LD_LIBRARY_PATH: `run` sets it to the build-tree libs/plugins (genconf and
#   listcomponents dlopen the freshly built plugins), so keep it in front of the
#   sysroot libs. Other env (ROOT_INCLUDE_PATH, GAUDI_PLUGIN_PATH…) is passed
#   to the guest by qemu-user as is.
# - CLING_CPPSYSINCL: Cling's baked C++ header path (CLING_CXX_INCL) points into
#   ROOT's own recipe-sysroot work dir, which this recipe can't rely on (other
#   recipe, rm_work). Point Cling at this recipe's sysroot headers instead.
# - PYTHONHOME=/usr: for the target Python below; qemu -L maps /usr/lib/python3.14
#   to the sysroot's stdlib. Native tools are not run through this wrapper.
# - ROOTIGNOREPREFIX=1, EXTRA_CLING_ARGS=--sysroot=…, link <sysroot>/usr/etc:
#   qemu-user -L remaps stat()/open() to the sysroot but NOT access()
#   (faccessat), which clang's header search uses. So under qemu Cling can't see
#   ROOT's compiled-in ROOTETCDIR=/etc/root (cling/Interpreter/RuntimeUniverse.h,
#   lib/clang/20 resource dir) and would take C headers from the build host's
#   /usr/include. genconf (Cling in run-time mode, C++ modules on) then aborts in
#   CIFactory.cpp collectModuleMaps "Must exist!"; genreflex (rootcling, modules
#   off) doesn't reach that code. With ROOTIGNOREPREFIX ROOT derives its dirs
#   from libCore's real path (<sysroot>/usr/lib) and expects etc at
#   <sysroot>/usr/etc, hence the link to our gnuinstall <sysroot>/etc/root.
#   --sysroot makes Cling's default C includes <sysroot>/usr/include.
# "exec env": the command line starts with PSEUDO_UNLOAD=1, which plain `exec`
# treats as a program name.
#
# gaudi-target-python (GAUDI_CROSS_PYTHON, patch 0001): genconfuser.py imports
# GaudiKernel.ConfigurableDb, which ctypes-loads libGaudiPluginService.so (a
# riscv64 lib), so it must run in a riscv64 Python. The target python3 recipe
# doesn't stage its interpreter (SYSROOT_DIRS has no ${bindir} for target
# recipes), but stdlib, lib-dynload and libpython are in the sysroot. So build
# the interpreter here: CPython's Programs/python.c is just Py_BytesMain().
# The launcher takes the script name as `run` passes it (found via PATH).
do_configure:prepend() {
    cxxdir=$(ls -d ${STAGING_INCDIR}/c++/*/ 2>/dev/null | head -n 1)
    cxxdir=${cxxdir%/}
    [ -d "$cxxdir/${TARGET_SYS}" ] || bbfatal "no C++ headers for ${TARGET_SYS} under ${STAGING_INCDIR}/c++"
    [ -f ${STAGING_DIR_HOST}${sysconfdir}/root/cling/Interpreter/RuntimeUniverse.h ] || \
        bbfatal "ROOT's etc dir not in the sysroot: ${STAGING_DIR_HOST}${sysconfdir}/root"
    ln -sfn ../etc/root ${STAGING_DIR_HOST}${prefix}/etc
    cat > ${WORKDIR}/gaudi-qemuwrapper << EOF
#!/bin/sh
exec env CLING_CPPSYSINCL=$cxxdir:$cxxdir/${TARGET_SYS}:$cxxdir/backward PYTHONHOME=${prefix} \
    ROOTIGNOREPREFIX=1 EXTRA_CLING_ARGS=--sysroot=${STAGING_DIR_HOST} \
    PSEUDO_UNLOAD=1 ${@qemu_target_binary(d)} ${QEMU_OPTIONS} -L ${STAGING_DIR_HOST} \
    -E LD_LIBRARY_PATH=\$LD_LIBRARY_PATH:${STAGING_LIBDIR}:${STAGING_BASELIBDIR} "\$@"
EOF
    chmod +x ${WORKDIR}/gaudi-qemuwrapper

    printf '#include <Python.h>\nint main(int argc, char **argv) { return Py_BytesMain(argc, argv); }\n' \
        > ${WORKDIR}/python3-target.c
    ${CC} ${CFLAGS} ${LDFLAGS} -I${STAGING_INCDIR}/${PYTHON_DIR} \
        ${WORKDIR}/python3-target.c -o ${WORKDIR}/python3-target -l${PYTHON_DIR}
    cat > ${WORKDIR}/gaudi-target-python << EOF
#!/bin/sh
script=\$1; shift
case "\$script" in
    */*) ;;
    *) script=\$(command -v "\$script") || { echo "gaudi-target-python: not in PATH" >&2; exit 127; } ;;
esac
exec ${WORKDIR}/gaudi-qemuwrapper ${WORKDIR}/python3-target "\$script" "\$@"
EOF
    chmod +x ${WORKDIR}/gaudi-target-python
}

# --- Install fixes ------------------------------------------------------------
# - gaudi-test-run, quick-merge: "#!/usr/bin/env python"; Yocto has no `python`,
#   only python3.
# - GaudiTargets.cmake may link sysroot libs by absolute path (v40r5:
#   <recipe-sysroot>/usr/lib/librt.so): turn them into plain names ("rt") so
#   consumers (Allen) link their own sysroot's lib, and fail if any build path
#   is left in the CMake config.
do_install:append() {
    for f in ${D}${bindir}/*; do
        if head -n 1 "$f" | grep -q '^#! */usr/bin/env python$'; then
            sed -i -e '1s#^\#! */usr/bin/env python$#\#!/usr/bin/env python3#' "$f"
        fi
    done
    sed -i -e 's#${STAGING_LIBDIR}/lib\([A-Za-z0-9_+.-]*\)\.so#\1#g' \
        ${D}${libdir}/cmake/Gaudi/*.cmake
    if grep -lF -e '${STAGING_DIR_TARGET}' -e '${WORKDIR}' ${D}${libdir}/cmake/Gaudi/*.cmake; then
        bbfatal "build paths left in Gaudi's CMake config (files above)"
    fi
}

# --- Packaging ---------------------------------------------------------------
# Same layout as ROOT: Gaudi's libraries and plugins are unversioned
# (libGaudiKernel.so …) and plugins are dlopen'ed, so they belong in the runtime
# package, not -dev (Yocto treats unversioned .so as dev symlinks). The plugin
# service and ROOT also need at run time: the merged component/configurable DBs
# (Gaudi.components, Gaudi.confdb, Gaudi.confdb2), the ROOT dictionary maps
# (*.rootmap) and PCMs (*_rdict.pcm), and the Python packages (configurables,
# gaudirun.py). Headers and CMake config stay in -dev.
FILES_SOLIBSDEV = ""
FILES:${PN} += " \
    ${libdir}/*.so \
    ${libdir}/*.pcm \
    ${libdir}/*.rootmap \
    ${libdir}/*.components \
    ${libdir}/*.confdb \
    ${libdir}/*.confdb2 \
    ${libdir}/gaudi-plugins \
    ${PYTHON_SITEPACKAGES_DIR} \
"
# v41r1: plugins (gaudi_add_module) and the merged Gaudi.components/.confdb/.confdb2
# go to GAUDI_INSTALL_PLUGINDIR = ${libdir}/gaudi-plugins (new upstream default,
# kept). libGaudiPluginService is built with PLUGIN_PATH_RELATIVE=gaudi-plugins,
# so it searches /usr/lib/gaudi-plugins by itself (after $GAUDI_PLUGIN_PATH and
# $LD_LIBRARY_PATH); dlopen of a plugin uses that path too.
INSANE_SKIP:${PN} += "dev-so"
# Scripts in ${bindir} (gaudirun.py, genconfuser.py …) are python3.
# Yocto splits the Python standard library into packages (python3-manifest.json);
# python3-core is not enough. Modules imported by gaudirun.py and Gaudi's Python
# packages (Gaudi, GaudiKernel, GaudiConfig(2), GaudiPluginService):
#   ctypes (cpluginsvc), io (tempfile), json, logging, multiprocessing, numbers,
#   pickle (shelve), pprint, xml (xml.etree).
# Gaudi.confdb2 is a shelve file written at build time by the native Python 3.14,
# whose default dbm backend is SQLite: reading it needs python3-db (dbm) and
# python3-sqlite3.
RDEPENDS:${PN} += " \
    python3-core \
    python3-ctypes python3-io python3-json python3-logging python3-multiprocessing \
    python3-numbers python3-pickle python3-pprint python3-xml \
    python3-db python3-sqlite3 \
"
# Not covered (v41r1): the new `gaudiexec` script (Gaudi.Exec package) imports
# pydantic (meta-python python3-pydantic, whose pydantic-core is a Rust build)
# plus ast/bdb/shlex/annotationlib. gaudirun.py and the Gaudi executable don't
# use it, so it is not pulled in; add python3-pydantic here if it is needed.
# buildpaths: the only build paths left in ${PN} are in the *_rdict.pcm files:
# a ROOT file records the name it was written under (TFile name =
# <build dir>/<pkg>/<dict>_rdict.pcm). It's metadata only: ROOT loads the pcm
# from next to lib*Dict.so and never opens that name. The file is binary
# (ROOT format), so it can't be rewritten. The include paths are gone thanks to
# --noIncludePaths and the anonymous-enum name thanks to patch 0003, so gaudi-src
# (generated *Dict.cxx) needs no skip.
INSANE_SKIP:${PN} += "buildpaths"
