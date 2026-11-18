# 4. ROOT

Recipe: [`recipes-hep/root/root_6.40.02.bb`](../recipes-hep/root/root_6.40.02.bb)
(ROOT v6-40-02, `-Dminimal=ON`, bundled LLVM 20 / Cling).

## Build

```
source ~/bitbake-builds/poky-wrynose/buildtools/environment-setup-x86_64-pokysdk-linux
source ~/bitbake-builds/poky-wrynose/build/init-build-env
bitbake root
```
Packages: `tmp/deploy/rpm/<tune>/root{,-dev,-doc,-dbg,-src}-6.40.02-r0.*.rpm`.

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
W=~/bitbake-builds/poky-wrynose/build/tmp/work/riscv64imafdc_zicbom_zba_zbb_zbc_zbs-poky-linux/root/6.40.02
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

## Test 2: installed package in the QEMU image

See [05-qemu-riscv64.md](05-qemu-riscv64.md). To do.
