# 4. ROOT

Recipe: [`recipes-hep/root/root_6.40.02.bb`](../recipes-hep/root/root_6.40.02.bb)
(ROOT v6-40-02, `-Dminimal=ON`, bundled LLVM 20 / Cling).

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

Workaround (proven): make that path exist on the target as a link to `/usr/include/c++`:
```
P=/data/ia/gdiazlop/yocto/build-qemu/tmp/work/riscv64imafdc-poky-linux/root/6.40.02/recipe-sysroot/usr/include
mkdir -p $P && ln -s /usr/include/c++ $P/c++
```
Also: ROOT calls `ldd` (`sh: ldd: command not found`, harmless). Proper recipe fix: to do.
