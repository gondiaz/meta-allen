# 5. QEMU (qemuriscv64) build

A separate build dir for testing applications in emulation. It uses no AMD
layers (plain `rv64gc` tune), so most of it comes from the Yocto sstate CDN.
It shares downloads and sstate with the board build. Run bitbake on **lpns245**, in the
user-mode container with `--bind /data/ia/gdiazlop` ([README](README.md#conventions)).

## Setup

```
source ~/bitbake-builds/poky-wrynose/buildtools/environment-setup-x86_64-pokysdk-linux
cd ~/bitbake-builds/poky-wrynose/layers/openembedded-core
source ./oe-init-build-env /root/bitbake-builds/poky-wrynose/build-qemu
ln -sf ../../../site.conf conf/site.conf
bitbake-layers add-layer /root/bitbake-builds/poky-wrynose/layers/meta-yocto/meta-poky
bitbake-layers add-layer /root/bitbake-builds/extra-layers/meta-openembedded/meta-oe
bitbake-layers add-layer /root/bitbake-builds/extra-layers/meta-openembedded/meta-python
bitbake-layers add-layer /root/bitbake-builds/extra-layers/meta-allen
bitbake-config-build enable-fragment distro/poky
bitbake-config-build enable-fragment machine/qemuriscv64
bitbake-config-build enable-fragment core/yocto/sstate-mirror-cdn
cat >> conf/local.conf <<'EOF'
# Allen Core stack: Gaudi, ROOT (+ C++ headers for Cling)
IMAGE_INSTALL:append = " gaudi root libstdc++-dev"
# Local disk: CephFS corrupts sparse files (doc/known-issue-cephfs.md)
TMPDIR = "/data/ia/gdiazlop/yocto/build-qemu/tmp"
# Test image: passwordless root login on the serial console
EXTRA_IMAGE_FEATURES += "allow-empty-password empty-root-password allow-root-login"
EOF
bitbake core-image-minimal
```
On local disk with a warm sstate it takes about 30 min, mostly ROOT
(2026-11-19: 4765 tasks, all OK).

In later shells, run the buildtools `source` line, then
`source ~/bitbake-builds/poky-wrynose/layers/openembedded-core/oe-init-build-env /root/bitbake-builds/poky-wrynose/build-qemu`.

## Boot

From the build-qemu environment:
```
runqemu nographic slirp snapshot qemuparams="-m 2048"     # login: root; exit with Ctrl-a x
```
- No machine name: `runqemu qemuriscv64` exports `MACHINE`, which conflicts with the
  `machine/qemuriscv64` fragment.
- `snapshot` is required because the rootfs is `ext4.zst`. Guest changes are discarded.
- No KVM (software emulation): the login prompt appears after about 1 min.
- On a node other than lpns245 (no bitbake there), pass the image config instead:
  `runqemu /data/ia/gdiazlop/yocto/build-qemu/tmp/deploy/images/qemuriscv64/core-image-minimal-qemuriscv64.rootfs.qemuboot.conf nographic slirp snapshot qemuparams="-m 2048"`
- Without the `EXTRA_IMAGE_FEATURES` line, root login is refused. Use
  `bootparams="init=/bin/sh"` instead, then in the guest
  `mount -t proc proc /proc; mount -t tmpfs tmpfs /tmp; export HOME=/tmp`.

If the boot stops right after the OpenSBI banner, the kernel `Image` is corrupt (see
[known-issue-cephfs.md](known-issue-cephfs.md)). Check it with
`md5sum $TMPDIR/deploy/images/qemuriscv64/Image`: the good one is `fe748812…`.

## ROOT in the image

In the guest (verified 2026-11-27 with the link workaround, 2026-12-15 with
`CLING_CPPSYSINCL`). `snapshot` mode discards guest changes, so redo this after every boot:
```
# C++ header path for Cling: only needed for images built before the recipe fix
# (see 04-root.md, workaround 1)
export CLING_CPPSYSINCL=/usr/include/c++/15.3.0:/usr/include/c++/15.3.0/riscv64-poky-linux:/usr/include/c++/15.3.0/backward
root.exe -b -l -q \
  -e 'std::cout << gROOT->GetVersion() << " " << gSystem->GetBuildArch() << std::endl;' \
  -e 'TH1F h("h","h",10,0,1); for (int i=0;i<1000;++i) h.Fill(gRandom->Rndm()); h.Print();'
```
```
6.40.02 linuxriscv64
sh: line 1: ldd: command not found
TH1.Print Name  = h, Entries= 1000, Total sum= 1000
```

## Automated smoke test (ROOT + Gaudi)

`scripts/qemu-smoke-test.py` boots the image (runqemu with the explicit
`qemuboot.conf`, `snapshot`), logs in as root on the serial console and runs, in
the guest:

| Test | Passes if |
|---|---|
| `root --version` | exit 0 |
| `root -b -q -e` print `__cplusplus` | `202302` (ROOT built with C++23) |
| TTree write + read, 1000 entries | `entries=1000` |
| RNTuple write + read, 100 entries | `rntuple_entries=100` |
| `Gaudi /tmp/tiny.opts` (TinyExperiment, [06-gaudi.md](06-gaudi.md)), no environment variables | 58 tracks properly reconstructed |
| `gaudirun.py /tmp/tiny.opts` | same |

Run it from the project dir on the build host (no bitbake shell needed; it can run
while a build is going on, because it doesn't call `bitbake -e`):
```
python3 workspace/bitbake-builds/extra-layers/meta-allen/scripts/qemu-smoke-test.py /tmp/qemu-smoke.log
```
It prints `[(test, exit code, seconds), …]` and exits non-zero if a test failed;
the full console is in the log file. Result 2026-12-17 (Gaudi v41r1, ROOT C++23):
all pass; boot ~40 s, RNTuple test ~1 min, Gaudi ~6 s on an idle host.

