# 6. Gaudi

Recipe: [`recipes-hep/gaudi/gaudi_40.5.bb`](../recipes-hep/gaudi/gaudi_40.5.bb)
(Gaudi v40r5 @ 858dda97a0349fea8f980c53befa7536ab528fe8, from gitlab.cern.ch).
Depends on the ROOT recipe ([04-root.md](04-root.md)) and on oe-core/meta-oe
boost, tbb, fmt, nlohmann-json, microsoft-gsl, util-linux-libuuid, python3, plus
our `range-v3`.

Status (2026-12-16): **builds and packages cleanly** with patches 0001–0005
(gaudi, gaudi-dev, gaudi-dbg, gaudi-src; QA clean, no `INSANE_SKIP` for gaudi-src).
In `core-image-minimal` of both build dirs (manifests: `gaudi 40.5`, `root 6.40.02`):
- `build-qemu` (qemuriscv64): image built 2026-12-16 with patch 0005.
- `build` (Genesys 2 MicroBlaze V, `microblaze-v-genesys2-sdt-mbv64`): image built 2026-12-16.

Run test on QEMU: TinyExperiment works with `GAUDI_PLUGIN_PATH=/usr/lib` (image
without patch 0005). Without the variable (image with patch 0005): verified only
under qemu-user on an installed-layout copy, see "Plugin path" below. Not yet run
on the board.

## Build

```
unset LD_LIBRARY_PATH
source ~/bitbake-builds/poky-wrynose/buildtools/environment-setup-x86_64-pokysdk-linux
source ~/bitbake-builds/poky-wrynose/layers/openembedded-core/oe-init-build-env /root/bitbake-builds/poky-wrynose/build-qemu
bitbake gaudi
```
The buildtools environment is required, also for the fetch: without it the
https git clone of Gaudi fails with `error adding trust anchors from file:
/etc/ssl/certs/ca-certificates.crt` (`GIT_SSL_CAINFO` is only set by buildtools).

## In the image

`local.conf` of both build dirs (2026-12-16):

| File | Line |
|---|---|
| `poky-wrynose/build-qemu/conf/local.conf` | `IMAGE_INSTALL:append = " gaudi root libstdc++-dev"` |
| `poky-wrynose/build/conf/local.conf` | `IMAGE_INSTALL:append = " gaudi root libstdc++-dev"` |

Before, both had `" root libstdc++-dev"`. `gaudi` pulls in its run-time
dependencies (ROOT, boost, tbb, fmt, python3-core …) through the package
dependencies, so listing `root` too is only explicit. Headers (`gaudi-dev`) are
not installed. Then `bitbake core-image-minimal` in each build dir (see
[05-qemu-riscv64.md](05-qemu-riscv64.md), [03-bsp-genesys2.md](03-bsp-genesys2.md)).

## Test on the target (no Python needed)

`/usr/bin/Gaudi job.opts` runs a job from a classic `.opts` options file (parsed
in C++). The job below runs Gaudi's demo experiment TinyExperiment (plugin
`libGaudiExampleTinyExperiment.so`): generate tracks → simulate hits →
digitize → reconstruct tracks (Hough transform) → compare with the truth.
Sequential event loop, 10 events, fixed seed, so the counters are reproducible.

In the booted QEMU image (`root`, no password):
```
cat > /tmp/tiny.opts <<'END'
ApplicationMgr.EvtSel  = "NONE";
ApplicationMgr.EvtMax  = 10;
ApplicationMgr.ExtSvc += { "Gaudi::Monitoring::MessageSvcSink" };
ApplicationMgr.TopAlg  = {
  "Gaudi::Example::TinyExperiment::GeneratorAlg/GeneratorAlg",
  "Gaudi::Example::TinyExperiment::SimulationAlg/SimulationAlg",
  "Gaudi::Example::TinyExperiment::DigitizationAlg/DigitizationAlg",
  "Gaudi::Example::TinyExperiment::TrackingAlg/TrackingAlg",
  "Gaudi::Example::TinyExperiment::CheckerAlg/CheckerAlg"
};
RandomGenSvc.RandomSeed          = 1234;
GeneratorAlg.NbTracksToGenerate  = 10;
SimulationAlg.NbHitsPerTrack     = 15;
DigitizationAlg.SigmaNoise       = 0.1;
TrackingAlg.NumberBins           = 100;
TrackingAlg.Sensibility          = 6;
CheckerAlg.DeltaThetaMax         = 0.01;
END
Gaudi /tmp/tiny.opts
```
Expected end of the output (verified 2026-12-16 under qemu-user with the build tree):
```
CheckerAlg            INFO Number of counters : 3
 | "Number of Tracks missing after reconstruction" |        41 |
 | "Number of Tracks properly reconstructed"       |        58 |
 | "Number of ghost Tracks"                        |        47 |
DigitizationAlg       INFO Number of counters : 1
 | "Number of Hits"                                |      1385 |
GeneratorAlg          INFO Number of counters : 1
 | "Theta values"                                  |       100 |  -7.940284 |  -0.079403 |
SimulationAlg         INFO Number of counters : 1
 | "Number of MCHits"                              |      1500 |
TrackingAlg           INFO Number of counters : 1
 | "Number of Tracks"                              |       105 |
ApplicationMgr        INFO Application Manager Finalized successfully
ApplicationMgr        INFO Application Manager Terminated successfully
```
(10 events × 10 tracks = 100 generated tracks, × 15 hits = 1500 MCHits.) This
exercises the plugin service (`Gaudi.components`), job options, the event store,
the algorithms and the monitoring counters.

**Plugin path (2026-12-16, first run on QEMU):** without environment the job fails
with `ServiceManager FATAL No Service factory for EvtDataSvc available` and
`Algorithm of type … is unknown (No factory available)`. Gaudi's plugin service
(`GaudiPluginService/src/PluginServiceV2.cpp`, `Registry::initialize()`) reads the
`*.components` files only from the directories in `$GAUDI_PLUGIN_PATH` and
`$LD_LIBRARY_PATH`, not from its own install dir (`/usr/lib`). **Fixed by patch
0005**: the plugin service also reads its own directory, with the lowest
priority. Images built before that need `GAUDI_PLUGIN_PATH=/usr/lib Gaudi /tmp/tiny.opts`
(verified on QEMU 2026-12-16).

Python job options (`gaudirun.py`, e.g. `GaudiExamples/TinyExperiment/FullExperiment.py`)
need more of the Python standard library than `python3-core`: see the recipe's
`RDEPENDS`.

## Why cross-compiling Gaudi is hard

Gaudi runs programs **during its own build**:

| Tool | What it makes | Built for |
|---|---|---|
| `genreflex` (ROOT's rootcling) | ROOT dictionaries (`*Dict.cxx`, `.rootmap`, `_rdict.pcm`) | riscv64 (from the ROOT recipe) |
| `listcomponents` | `.components` (plugin list) | riscv64 (built by Gaudi) |
| `genconf` | `.confdb`, `.confdb2_part`, `*Conf.py` (Python configurables) | riscv64 (built by Gaudi) |
| `genconfuser.py` | `*_user.confdb` | Python script, but loads `libGaudiPluginService.so` (riscv64) via ctypes |

On the x86_64 build host these fail with `Exec format error` (or the Python
equivalent). They are run under **qemu-user** instead, like ROOT's own rootcling.

## Cross-compilation fixes in the recipe

| Problem | Fix |
|---|---|
| genreflex / listcomponents / genconf: `Exec format error` | patch 0001: `COMMAND run ${CMAKE_CROSSCOMPILING_EMULATOR} <tool>` in `cmake/GaudiToolbox.cmake`; `-DCMAKE_CROSSCOMPILING_EMULATOR=${WORKDIR}/gaudi-qemuwrapper` (`inherit qemu`, `DEPENDS += qemu-native`). The wrapper keeps the `LD_LIBRARY_PATH` set by Gaudi's `run` script (build-tree plugins) in front of the sysroot libs |
| Gaudi compiled against the build host's Python headers (python3-native `pyconfig.h`) | `-DPython_INCLUDE_DIR=${STAGING_INCDIR}/${PYTHON_DIR} -DPython_LIBRARY=${STAGING_LIBDIR}/lib${PYTHON_DIR}.so`. The interpreter stays native (build scripts) |
| `genconfuser.py`: `OSError: libGaudiPluginService.so: cannot open shared object file` (x86 Python can't load a riscv64 lib) | patch 0001: `COMMAND run ${GAUDI_CROSS_PYTHON} genconfuser.py`; the recipe builds a riscv64 interpreter (`Py_BytesMain`, linked to the sysroot's libpython; the target python3 recipe doesn't stage `${bindir}`) and the launcher `gaudi-target-python` runs it under qemu with `PYTHONHOME=/usr` |
| Cling's C++ headers point into ROOT's work dir (`CLING_CXX_INCL`) | wrapper sets `CLING_CPPSYSINCL` to this recipe's sysroot `c++/<ver>`, `c++/<ver>/riscv64-poky-linux`, `c++/<ver>/backward` |
| genconf aborts: `CIFactory.cpp collectModuleMaps … Assertion "Must exist!"` | see "qemu and access()" below: wrapper sets `ROOTIGNOREPREFIX=1 EXTRA_CLING_ARGS=--sysroot=<sysroot>`, do_configure links `<sysroot>/usr/etc -> ../etc/root` |
| `libGaudiSvc.so: undefined symbol: ROOT::Deprecated::TSSLSocket::SetUpSSL` | patch 0002, see "ROOT without SSL" below |

| `installed-vs-shipped`: 110 files (Python packages in `/usr/python`, `*.pcm`, `*.rootmap`, `Gaudi.components/.confdb/.confdb2`); all 24 `lib*.so` silently in `gaudi-dev` | `-DGAUDI_INSTALL_PYTHONDIR=${baselib}/${PYTHON_DIR}/site-packages`; packaging like ROOT: `FILES_SOLIBSDEV = ""`, `FILES:${PN}` += `.so`, `.pcm`, `.rootmap`, `.components`, `.confdb`, `.confdb2`, site-packages; `INSANE_SKIP dev-so` |
| `#!/usr/bin/env python` in `gaudi-test-run`, `quick-merge` (no `python` in Yocto) | `do_install:append` rewrites to `python3`; `RDEPENDS python3-core` |
| On the target `gaudirun.py`: `ModuleNotFoundError: No module named 'tempfile'` (Yocto splits the Python stdlib into packages) | `RDEPENDS:${PN}` += python3-ctypes, -io, -json, -logging, -multiprocessing, -numbers, -pickle, -pprint, -xml (imports of gaudirun.py and Gaudi's Python packages, mapped with oe-core's `python3-manifest.json`), python3-db + python3-sqlite3 (`Gaudi.confdb2` is an SQLite shelve: native Python 3.14's default dbm) |
| On the target: `ServiceManager FATAL No Service factory for EvtDataSvc available` (no environment: the plugin service read `*.components` only from `$GAUDI_PLUGIN_PATH`/`$LD_LIBRARY_PATH`) | patch 0005: `Registry::initialize()` also reads `getDefaultPluginPath()` (dir of `libGaudiPluginService.so` = `/usr/lib`), after `$LD_LIBRARY_PATH`; the registry keeps the first entry of a factory, so the environment still wins |
| `GaudiTargets.cmake` links `<recipe-sysroot>/usr/lib/librt.so` by absolute path | `do_install:append` turns sysroot libs into names (`rt`), `bbfatal` if a build path is left in the CMake config |
| `buildpaths`: genreflex stores the build-time `-I` dirs in every dictionary (`includePaths[]` in `lib*Dict.so` and in the generated `*Dict.cxx` shipped in `gaudi-src`) | patch 0003 + `-DGAUDI_GENREFLEX_OPTIONS=--noIncludePaths`: no paths stored; Cling finds Gaudi's headers via `/usr/include` and `$ROOT_INCLUDE_PATH`. No skip needed for `gaudi-src` |
| `buildpaths` in `gaudi-src` `GaudiPartPropDict.cxx`: `JSpin::(unnamed enum at <source dir>/…/NodesPIDs.h:344:7)` (clang names anonymous types after their absolute source location; no option remaps it outside debug info) | patch 0004 names the enum (`enum JSpinStatus { InvalidSpin = 501 };`); `JSpin::InvalidSpin` unchanged. No skip needed for `gaudi-src` |
| `buildpaths`: each `*_rdict.pcm` records its own name at write time (`TFile` name = `<build dir>/<pkg>/<dict>_rdict.pcm`) | `INSANE_SKIP:${PN} += "buildpaths"`: metadata only (ROOT loads the pcm from next to `lib*Dict.so`), binary ROOT file, can't be rewritten |

## Packages

| Package | Contents |
|---|---|
| `gaudi` | `/usr/bin` tools, `/usr/lib/lib*.so` (libraries + plugins), `*.components`, `*.confdb`, `*.confdb2`, `*.rootmap`, `*_rdict.pcm`, Python packages in `/usr/lib/python3.14/site-packages` |
| `gaudi-dev` | headers (`/usr/include/Gaudi*`, `RootCnv`), CMake config (`/usr/lib/cmake/Gaudi`) |

Not in `gaudi`: headers. Cling only needs them for interactive/JIT use of Gaudi
classes (e.g. GaudiPython); ROOT I/O uses the `_rdict.pcm` files. GaudiPython
also needs PyROOT/cppyy, which the minimal ROOT doesn't have.

### qemu and `access()`

`qemu-riscv64 -L <sysroot>` redirects the guest's absolute paths to the sysroot
for `stat()`/`open()`, but **not for `access()`** (faccessat). Clang's header
search uses `access()`. So under qemu, Cling can't see ROOT's compiled-in
`/etc/root` (its runtime headers `cling/Interpreter/RuntimeUniverse.h` and the
`lib/clang/20` resource dir), and it would take C headers from the build host's
`/usr/include`. genconf (Cling at run time, with C++ modules) aborts on it.
genreflex (rootcling, modules off, explicit `-I<sysroot>/…`) doesn't reach that
code. With `ROOTIGNOREPREFIX=1` ROOT derives its directories from the real path
of `libCore.so` (`<sysroot>/usr/lib`) and looks for `etc` in `<sysroot>/usr/etc`,
which the link points to our gnuinstall `<sysroot>/etc/root`.
`--sysroot` makes Cling's default C include dir `<sysroot>/usr/include`.
This only affects the build. On the target, `/etc/root` really exists.

### ROOT without SSL (patch 0002)

Our ROOT is built with `-Dminimal=ON`, which also sets `ssl=OFF`. `libNet.so`
then has no `TSSLSocket`, but ROOT still installs `TSSLSocket.h`. Gaudi's
`GaudiSvc/src/FileMgr/RootFileHandler.cpp` calls `TSSLSocket::SetUpSSL()` in
`RootFileHandler::setupSSL()`. Shared libraries may link with unresolved
symbols, so this compiled and linked, and failed only when `libGaudiSvc.so` was
loaded (first by genconf).

`setupSSL()` configures X509 certificates (grid user proxy + CA directory, from
the `FileMgr` properties `TSSL_UserProxy` / `TSSL_CertDir` or `$X509_USER_PROXY`
/ `$X509_CERT_DIR`) for opening ROOT files on remote grid storage over SSL. It is
**not called anywhere in Gaudi v40r5**. Patch 0002 removes the call: if
`setupSSL()` is ever called with credentials it logs
`SSL (X509) setup is not supported: ROOT was built without SSL` and returns
false. No behaviour changes for local files.

If remote ROOT files (`root://`, `https://`, S3) are ever needed on the board,
enable `ssl` (and `xrootd`/`davix`) in the ROOT recipe and drop patch 0002.

**Projects built on Gaudi (Allen)** generate their dictionaries with Gaudi's
installed `GaudiToolbox.cmake` (with patches 0001 and 0003). Their recipes need
the same `-DCMAKE_CROSSCOMPILING_EMULATOR=…`, `-DGAUDI_CROSS_PYTHON=…` and
`-DGAUDI_GENREFLEX_OPTIONS=--noIncludePaths`.

Check after a build that no Gaudi library has unresolved strong symbols
(compare `nm -D --undefined-only` of `build/**/*.so` against the defined symbols
of the sysroot and build libs).
