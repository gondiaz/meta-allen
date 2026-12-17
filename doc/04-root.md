# 4. ROOT

Recipe: [`recipes-hep/root/root_6.40.02.bb`](../recipes-hep/root/root_6.40.02.bb)
(ROOT v6-40-02, `-Dminimal=ON`, bundled LLVM 20 / Cling, **C++23**).
`minimal` also turns off `ssl`, `xrootd`, `davix`: no remote file access
(`root://`, `https://`, S3). `TSSLSocket.h` is still installed but libNet has no
TSSLSocket (Gaudi v40r5 needed a patch for that; v41r1 doesn't, see [06-gaudi.md](06-gaudi.md)).
`minimal` still builds `ROOTNTuple`, which Gaudi ≥ v41 requires.

**C++ standard:** `-DCMAKE_CXX_STANDARD=23` (was 20 until 2026-12-17). Gaudi
v41r1 takes ROOT's standard (`ROOT_CXX_STANDARD` in ROOTConfig.cmake) and refuses
anything below C++23; allen-core-containers builds ROOT the same way (MR !16).
It is also the standard Cling uses on the target (std.pcm and the module PCMs
are built with it): `root -b -q -e 'std::cout << __cplusplus'` prints `202302`.
Changing it rebuilds ROOT and everything that depends on it.

## Build

```
source ~/bitbake-builds/poky-wrynose/buildtools/environment-setup-x86_64-pokysdk-linux
source ~/bitbake-builds/poky-wrynose/build/init-build-env
bitbake root
```
Packages: `$TMPDIR/deploy/rpm/<tune>/root{,-dev,-doc,-dbg,-src}-6.40.02-r0.*.rpm`
(`TMPDIR=/data/ia/gdiazlop/yocto/build/tmp`).

## Cross-compilation fixes in the recipe

| Problem | Fix |
|---|---|
| `Could NOT find PCRE` / `crypt.h` missing | `DEPENDS += libpcre2 libxcrypt` |
| `hsimple` target missing when cross compiling | patch 0001 |
| LLVM's host tablegen built with the riscv64 compiler (`libzstd.so: file in wrong format`) | `-DCROSS_TOOLCHAIN_FLAGS_NATIVE=…toolchain-native.cmake` |
| Cling runs the riscv64 `llvm-tblgen` (`Exec format error`) | patch 0002 (use LLVM's host tablegen) |
| `rootcling_stage1`, `rootcling` and `root.exe` run during the build (`Exec format error`) | patch 0003 + `CMAKE_CROSSCOMPILING_EMULATOR` → qemu-user wrapper (`inherit qemu`, `DEPENDS += qemu-native`) |
| Cling parses headers as x86_64 (`bits/wordsize.h: unsupported ABI`) | `-DLLVM_HOST_TRIPLE=${TARGET_SYS} -DLLVM_DEFAULT_TARGET_TRIPLE=${TARGET_SYS}` |
| Non-FHS install / config in bare `/etc` | `-Dgnuinstall=ON -DCMAKE_INSTALL_SYSCONFDIR=${sysconfdir}/root` |
| `installed-vs-shipped` (unversioned `.so`, `.pcm`, `.rootmap`) | `FILES:${PN}`, `FILES_SOLIBSDEV = ""`, `INSANE_SKIP dev-so` |
| `buildpaths` QA | text files cleaned in `do_install:append`; `INSANE_SKIP buildpaths` for the binary `.pcm`/dictionaries |

## Test 1: run the build tree under qemu-user (no image needed)

```
W=/data/ia/gdiazlop/yocto/build/tmp/work/riscv64imafdc_zicbom_zba_zbb_zbc_zbs-poky-linux/root/6.40.02
cd $W/build
PATH=$W/recipe-sysroot-native/usr/bin:$PATH ROOTIGNOREPREFIX=1 $W/root-qemuwrapper bin/root.exe -b -l -q \
  -e 'std::cout << gROOT->GetVersion() << " " << gSystem->GetBuildArch() << std::endl;' \
  -e 'TH1F h("h","h",10,0,1); for (int i=0;i<1000;++i) h.Fill(gRandom->Rndm()); h.Print();'
```
Expected output (verified 2026-11-18):
```
6.40.02 linuxriscv64
TH1.Print Name  = h, Entries= 1000, Total sum= 1000
```
(An extra `not a dynamic executable` line comes from the qemu-user setup and is harmless.)

## Test 2: installed package in the booted QEMU image

See [05-qemu-riscv64.md](05-qemu-riscv64.md#root-in-the-image). Verified 2026-11-27
with the workaround below.

**Open issue: C++ header path baked at build time.** On the target, Cling fails with
`CIFactory.cpp:643 … Assertion 'llvm::sys::fs::exists(SystemDir)'`, after trying to run
`riscv64-poky-linux-g++` (no compiler on the target). Cause:
- `cling-compiledata.h` sets `CLING_CXX_INCL` to the build-time path
  `$TMPDIR/work/…/root/6.40.02/recipe-sysroot/usr/include/c++/15.3.0:…`, which doesn't exist on the target.
- The prebuilt C++ module `std.pcm` records the same path. Changing only
  `-DCLING_CXX_HEADERS` would make the modules mismatch their headers. Cling's CMake also
  discards a value that doesn't exist on the build host.

How Cling finds the C++ standard headers (`interpreter/cling/lib/Interpreter/CIFactory.cpp`,
`ReadCompilerIncludePaths()` + the `CLING_CXX_INCL` fallback), first match wins:
1. env var **`CLING_CPPSYSINCL`**: ":"-separated list of dirs, each passed to the built-in
   Clang as `-cxx-isystem`. If set, steps 2–3 are skipped.
2. run `CLING_CXX_RLTV` (`riscv64-poky-linux-g++ -xc++ -E -v /dev/null | sed …`) and read the
   include dirs it prints. Only used to *ask* for the dirs, never to compile; absent on the
   target (the "With exit code 0" in the error is `sed`'s).
3. `CLING_CXX_INCL`, baked into `libCling.so` (`strings libCling.so | grep recipe-sysroot`).

This affects every ROOT user on the target, not just the prompt: Cling starts as soon as a
program uses ROOT I/O / `TClass` / dictionaries (Gaudi, Allen included).

### Recipe fix (chosen 2026-12-15): ship the link of workaround 2

`root_6.40.02.bb` `do_install` creates, inside the package, empty dirs + a symlink
`${STAGING_DIR_TARGET}/usr/include/c++ -> /usr/include/c++` (the baked path of the same
build; `do_install` fails if `CLING_CXX_INCL` in `cling-compiledata.h` is not under it).
`FILES:${PN} += "${STAGING_DIR_TARGET}"`, `RDEPENDS:${PN} += "libstdc++-dev glibc-dev
linux-libc-headers-dev"` (+ `INSANE_SKIP dev-deps`). No ROOT recompile: only install,
packaging and the image rerun. Works for every process, no environment needed. Side effect:
a `/data/…/recipe-sysroot/usr/include/c++` entry in the rootfs. Check on the target:
`ls -l $(strings /usr/lib/libCling.so | grep -o '/[^:]*/recipe-sysroot/usr/include/c++' | head -n 1)`.

The two manual workarounds below stay valid (older images, or images built without the fix).

### Workaround 1 (verified 2026-12-15): `CLING_CPPSYSINCL`

Set it in the environment of every process that uses ROOT. The headers come from
`libstdc++-dev` (must be in the image); the three dirs are the ones `g++ -v` would print:
```
export CLING_CPPSYSINCL=/usr/include/c++/15.3.0:/usr/include/c++/15.3.0/riscv64-poky-linux:/usr/include/c++/15.3.0/backward
root --version
```
- It is a list, like `PATH`: `ls` on the whole string fails; check the dirs one by one
  (`ls -d /usr/include/c++/15.3.0{,/riscv64-poky-linux,/backward}`).
- `15.3.0` is the GCC version of the image (`ls /usr/include/c++`); update it after a GCC upgrade.
- Where to set it on the board:
  - interactive shell: `export` as above (or in `~/.profile` if the rootfs is persistent);
  - the application: in its launcher script (`export …; exec allen …`) or systemd unit
    (`Environment=CLING_CPPSYSINCL=…`). A login-shell-only file (`/etc/profile.d`) is not
    enough for services or programs started without a login shell.

### Workaround 2 (verified 2026-11-27): make the baked path exist

Link the build-time path to `/usr/include/c++` on the target, by hand (what the recipe fix
does at build time). Works for every process, but puts a `/data/…` tree in the rootfs; the
path differs per build dir, take it from `strings /usr/lib/libCling.so | grep recipe-sysroot`.
`$P/c++` becomes a symlink that behaves like `/usr/include/c++` (nothing is copied). Use
`ln -sfn`: with plain `ln -s`, a second run follows the existing link and creates
`/usr/include/c++/c++` instead.
```
P=/data/ia/gdiazlop/yocto/build-qemu/tmp/work/riscv64imafdc-poky-linux/root/6.40.02/recipe-sysroot/usr/include
mkdir -p $P && ln -sfn /usr/include/c++ $P/c++
```
Also: ROOT calls `ldd` (`sh: ldd: command not found`, harmless).

Alternative not taken: patch Cling to fall back to `/usr/include/c++/<gcc version>` when
the baked path is missing (full recompile; would have to keep the build path first, because
rootcling under qemu-user at build time must not pick up the build host's `/usr/include`).
