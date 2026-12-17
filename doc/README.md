# From scratch: Allen Core on MicroBlaze V (RV64) with Yocto

Follow the steps in order.

| Step | Document |
|---|---|
| 1. Build host (Apptainer container) | [01-host-container.md](01-host-container.md) |
| 2. Yocto setup + layers | [02-yocto-setup.md](02-yocto-setup.md) |
| 3. Board BSP from the Vivado XSA + first image | [03-bsp-genesys2.md](03-bsp-genesys2.md) |
| 4. ROOT: recipe, build, test | [04-root.md](04-root.md) |
| 5. QEMU (qemuriscv64) build for application testing | [05-qemu-riscv64.md](05-qemu-riscv64.md) |
| 6. Gaudi: recipe, cross-compilation fixes, test job | [06-gaudi.md](06-gaudi.md) |
| 7. Allen Core | to do |
| Known issue: CephFS corrupts build output | [known-issue-cephfs.md](known-issue-cephfs.md) |
| Known issue: "basehash value changed" for image tasks (CPU count in the zstd command) | [known-issue-cpu-count-hash.md](known-issue-cpu-count-hash.md) |

## Conventions

- Host: Linux with Apptainer ≥ 1.5. The project dir contains `workspace/`, which is
  mounted as `/root` (`$HOME`) in the container. All paths below are in-container.
- Two container modes:
  - **root** (package installs only): `apptainer shell -f --writable --home /root --bind ./workspace:/root --pwd /root almalinux9_sandbox/`
  - **user** (everything else; bitbake refuses root), on **lpns245**:
    `apptainer shell --home /root --bind ./workspace:/root --bind /data/ia/gdiazlop --pwd /root almalinux9_sandbox/`
- Build output (`TMPDIR`, sstate) lives on local disk in `/data/ia/gdiazlop/yocto/`, not on
  CephFS: see [known-issue-cephfs.md](known-issue-cephfs.md).
- Every build shell, in this order:
  ```
  source ~/bitbake-builds/poky-wrynose/buildtools/environment-setup-x86_64-pokysdk-linux
  source ~/bitbake-builds/poky-wrynose/build/init-build-env
  ```
- Run long builds inside `tmux` on the host.

## Pinned versions

| Component | Version / revision |
|---|---|
| Base image | `almalinux:9@sha256:245f8aab832fe800aa42bdab5fad75ebbd8e0b4c9f24820a83c638b177857ae2` (9.8) |
| bitbake | 2.18 @ 6e260eb6ab1631607ea414d9ff8ede1155faa5d9 |
| openembedded-core | wrynose @ ae5a301091f5b0574ea7444aab40b309b6d9f3f2 |
| meta-yocto | wrynose @ 79b6d87030178bed0088ad3b00aa6dfbabac37c4 |
| buildtools | extended 6.0.3 (sha256 c4b4886ffe3fca401b7be7dff0b914f62ee208a1d81022036288d58d62fbf1ed) |
| meta-xilinx | rel-v2026.2 @ e348ec20b20d862a09dbdc4a14b6fc05f119973e |
| meta-arm | wrynose @ 673e8d7c5dcd14de58092eb73e6ecc5eee5c1735 |
| meta-openembedded | wrynose @ c734c2cb9713dbd6d50697a9f6c25ebdf3ae589e |
| gen-machine-conf | xlnx_rel_v2026.2 @ 5758d6da142a60efd11ac4fa5768f9f9582636b3 |
| XSCT (trimmed) | 2026.1, `xsct-2026-1_0604.tar.xz` (sha256 ee79d756ef2820025b849508f083eec71027265e5ba8852e6c4094ccb0e8f195) |
| system-device-tree-xlnx | xilinx_v2026.1 @ af0bf525f0b466b6266cfd92ef6fccd92ebed84e |
| ROOT | v6-40-02 @ d4c0003542952bec9c4edc86c419784a32875e9d |
| Gaudi | v40r5 @ 858dda97a0349fea8f980c53befa7536ab528fe8 (gitlab.cern.ch/gaudi/Gaudi) |
| range-v3 | 0.12.0 @ a81477931a8aa2ad025c6bda0609f38e09e4d7ec |
