# 2. Yocto setup and layers

Yocto 6.0 "wrynose" (LTS). AMD's meta-xilinx targets wrynose, and it has no
blacksail (6.1) branch yet. All commands run in user mode.

## bitbake-setup (poky)

```
python3 -m venv ~/bitbake-setup-venv
~/bitbake-setup-venv/bin/pip install bitbake-setup
~/bitbake-setup-venv/bin/bitbake-setup init
#   configuration: poky-with-sstate (wrynose)
#   distro: distro/poky   machine: machine/qemuriscv64
```
This creates `~/bitbake-builds/poky-wrynose/{layers,build,config}` and
`~/bitbake-builds/site.conf` (shared DL_DIR and SSTATE_DIR).
The revisions are pinned in `poky-wrynose/config/sources-fixed-revisions.json`.

## Build output on local disk

`$HOME` (`workspace/`) is on CephFS, which corrupts sparse files
([known-issue-cephfs.md](known-issue-cephfs.md)). Put `TMPDIR` and `SSTATE_DIR` on
the local disk of the build node (lpns245: `/data/ia`), and bind it into the container:
```
# host, on lpns245
mkdir -p /data/ia/$USER/yocto/{build,build-qemu,sstate-cache}
apptainer shell --home /root --bind ./workspace:/root --bind /data/ia/$USER --pwd /root almalinux9_sandbox/
```
```
# ~/bitbake-builds/site.conf: replace the SSTATE_DIR line
SSTATE_DIR ?= "/data/ia/gdiazlop/yocto/sstate-cache"
# ~/bitbake-builds/poky-wrynose/build/conf/local.conf: append
TMPDIR = "/data/ia/gdiazlop/yocto/build/tmp"
```
(build-qemu: [05-qemu-riscv64.md](05-qemu-riscv64.md).) Check with
`bitbake -e | grep -E '^(TMPDIR|SSTATE_DIR)='`. Run bitbake only on lpns245: on other
nodes `/data` is NFS, and bitbake refuses to keep its hash-equivalence database there.
`DL_DIR`, layers and `conf/` stay on CephFS.

## buildtools (required on AlmaLinux 9)

AlmaLinux 9 ships tar 1.34, but the Yocto sanity check needs tar ≥ 1.35 on EL9
([bug 16143](https://bugzilla.yoctoproject.org/show_bug.cgi?id=16143)).
```
source ~/bitbake-builds/poky-wrynose/build/init-build-env
bitbake-setup install-buildtools        # -> ~/bitbake-builds/poky-wrynose/buildtools
```
From now on, source buildtools **before** `init-build-env` in every shell.

## Extra layers

```
mkdir -p ~/bitbake-builds/extra-layers && cd ~/bitbake-builds/extra-layers
git clone -b wrynose          https://git.openembedded.org/meta-openembedded
git clone -b wrynose          https://git.yoctoproject.org/meta-arm
git clone -b rel-v2026.2      https://github.com/Xilinx/meta-xilinx
git clone -b xlnx_rel_v2026.2 https://github.com/Xilinx/gen-machine-conf
git clone https://gitlab.cern.ch/godiazlo/meta-allen.git
# pin: git -C <repo> checkout <rev>   (revisions in README.md)
```

Register the layers in this order, so that each layer's dependencies come first:
```
source ~/bitbake-builds/poky-wrynose/buildtools/environment-setup-x86_64-pokysdk-linux
source ~/bitbake-builds/poky-wrynose/build/init-build-env
L=~/bitbake-builds/extra-layers
bitbake-layers add-layer $L/meta-xilinx/meta-microblaze
bitbake-layers add-layer $L/meta-arm/meta-arm-toolchain
bitbake-layers add-layer $L/meta-arm/meta-arm
bitbake-layers add-layer $L/meta-xilinx/meta-xilinx-core
bitbake-layers add-layer $L/meta-openembedded/meta-oe
bitbake-layers add-layer $L/meta-openembedded/meta-python
bitbake-layers add-layer $L/meta-xilinx/meta-xilinx-standalone
bitbake-layers add-layer $L/meta-xilinx/meta-xilinx-standalone-sdt
bitbake-layers create-layer --add-layer --layerid genesys2-bsp $L/meta-genesys2-bsp
bitbake-layers add-layer $L/meta-allen
bitbake-layers show-layers
```
