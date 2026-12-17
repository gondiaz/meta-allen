# 3. Board BSP from the Vivado XSA

```
XSA --sdtgen--> System Device Tree --gen-machine-conf--> machine .conf + Linux .dts (meta-genesys2-bsp)
```
No Vivado install is needed: AMD's trimmed XSCT provides `sdtgen`.
Input: `~/design_1_wrapper_microblazeV_64b.xsa` (Vivado 2026.1, Genesys 2, MB-V 64-bit with MMU).

## XSCT + device-tree scripts

```
mkdir -p ~/tools/downloads ~/tools/xsct-2026.1 && cd ~/tools/downloads
wget https://edf.amd.com/sswreleases/rel-v2026.1/xsct-trim/xsct-2026-1_0604.tar.xz
echo "ee79d756ef2820025b849508f083eec71027265e5ba8852e6c4094ccb0e8f195  xsct-2026-1_0604.tar.xz" | sha256sum -c
tar -xf xsct-2026-1_0604.tar.xz -C ~/tools/xsct-2026.1
# the trimmed XSCT doesn't ship the SDT scripts
git clone -b xilinx_v2026.1 https://github.com/Xilinx/system-device-tree-xlnx ~/tools/system-device-tree-xlnx
```

## System Device Tree

```
export CUSTOM_SDT_REPO=~/tools/system-device-tree-xlnx
~/tools/xsct-2026.1/Vitis/2026.1/bin/sdtgen \
    -xsa ~/design_1_wrapper_microblazeV_64b.xsa -dir ~/sdt/genesys2-mbv64
```
The warning `jre… does not exist` is harmless.

## Machine configuration

gen-machine-conf runs bitbake before it writes MACHINE, so a temporary
MACHINE is needed. Built-in `machine/*` fragments are applied after
local.conf and would override the generated MACHINE, so disable the
fragment afterwards.
```
cd ~/bitbake-builds/poky-wrynose/build        # env sourced (buildtools + init-build-env)
export PATH=~/bitbake-builds/extra-layers/gen-machine-conf:$PATH
bitbake-config-build enable-fragment machine/qemuriscv64     # bootstrap only
gen-machine-conf parse-sdt \
    --hw-description ~/sdt/genesys2-mbv64 \
    -c ~/bitbake-builds/extra-layers/meta-genesys2-bsp/conf \
    -l conf/local.conf \
    --machine-name microblaze-v-genesys2-sdt-mbv64
bitbake-config-build disable-fragment machine/qemuriscv64
bitbake -e | grep '^MACHINE='                  # microblaze-v-genesys2-sdt-mbv64
```
Generated in `meta-genesys2-bsp/conf/`: `machine/microblaze-v-genesys2-sdt-mbv64.conf`,
`machine/include/…/microblaze-v.inc` (tune `rv64imafdcb_zicsr_zifencei_zbc_zicbom`),
`dts/…/microblaze-riscv-linux.dts`.

## First image

The Allen Core stack goes into the board image through `build/conf/local.conf`
(append; ROOT added 2026-11, Gaudi 2026-12-16):
```
# Allen Core stack on the board: Gaudi, ROOT (+ C++ headers for Cling)
IMAGE_INSTALL:append = " gaudi root libstdc++-dev"
```
`gaudi` and `root` come from meta-allen ([04-root.md](04-root.md),
[06-gaudi.md](06-gaudi.md)); `libstdc++-dev` provides the C++ headers Cling
parses at run time. The very first image (2026-11-09) was built without this line.

```
bitbake core-image-minimal        # ~4 h the first time (lpns245, TMPDIR on local disk)
ls /data/ia/gdiazlop/yocto/build/tmp/deploy/images/microblaze-v-genesys2-sdt-mbv64/
```
`tmp/` is `TMPDIR` on local disk (see [02](02-yocto-setup.md#build-output-on-local-disk)),
not `build/tmp`.
Outputs: `Image` (linux-xlnx 6.18), `devicetree/microblaze-riscv-linux.dtb`, OpenSBI
`fw_{jump,dynamic,payload}.*`, U-Boot `u-boot*`, rootfs `*.rootfs.cpio.gz`.

## Known design issues (current XSA)

- `axi_uartlite_0` interrupt is not connected to the interrupt controller, so the
  Linux serial console likely won't work. Fix in Vivado, then rerun sdtgen + gen-machine-conf.
- UART at 9600 baud. No storage/Ethernet, so boot is JTAG-only (`xsdb` from XSCT).
