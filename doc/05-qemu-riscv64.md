# 5. QEMU (qemuriscv64) build

A separate build dir for testing applications in emulation. It uses no AMD
layers (plain `rv64gc` tune), so most of it comes from the Yocto sstate CDN.
It shares downloads and sstate with the board build.

## Setup

```
source ~/bitbake-builds/poky-wrynose/buildtools/environment-setup-x86_64-pokysdk-linux
cd ~/bitbake-builds/poky-wrynose/layers/openembedded-core
source ./oe-init-build-env /root/bitbake-builds/poky-wrynose/build-qemu
ln -sf ../../../site.conf conf/site.conf
bitbake-layers add-layer /root/bitbake-builds/poky-wrynose/layers/meta-yocto/meta-poky
bitbake-layers add-layer /root/bitbake-builds/extra-layers/meta-openembedded/meta-oe
bitbake-layers add-layer /root/bitbake-builds/extra-layers/meta-openembedded/meta-python
bitbake-config-build enable-fragment distro/poky
bitbake-config-build enable-fragment machine/qemuriscv64
bitbake-config-build enable-fragment core/yocto/sstate-mirror-cdn
bitbake core-image-minimal          # ~1 h (2026-11-13)
```
In later shells, run the buildtools `source` line, then
`source ~/bitbake-builds/poky-wrynose/layers/openembedded-core/oe-init-build-env /root/bitbake-builds/poky-wrynose/build-qemu`.

## Boot

```
runqemu qemuriscv64 nographic slirp       # login: root; exit with Ctrl-a x
```

## ROOT in the image (to do)

```
bitbake-layers add-layer /root/bitbake-builds/extra-layers/meta-allen
echo 'IMAGE_INSTALL:append = " root libstdc++-dev"' >> conf/local.conf
bitbake core-image-minimal                 # rebuilds ROOT for rv64gc
runqemu qemuriscv64 nographic slirp qemuparams="-m 4096"
# in the guest:
root -b -q -e 'std::cout << "hello" << std::endl;'
```
