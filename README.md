# meta-allen

Yocto layer to cross-compile **Allen Core** and its dependencies (ROOT, Gaudi, …)
for an AMD **MicroBlaze V (RV64)** soft CPU on a Digilent **Genesys 2** board.

- Yocto 6.0 "wrynose" (poky), on an AlmaLinux 9 Apptainer build host
- Board BSP: AMD meta-xilinx `rel-v2026.2` + a machine generated from the Vivado XSA
- Also builds for `qemuriscv64` (application testing without the board)

## Dependencies

| Layer | URI | Branch |
|---|---|---|
| openembedded-core (meta) | https://git.openembedded.org/openembedded-core | wrynose |
| meta-oe, meta-python | https://git.openembedded.org/meta-openembedded | wrynose |

Board builds additionally need meta-xilinx and meta-arm: see [doc/02-yocto-setup.md](doc/02-yocto-setup.md).

## Contents

| Recipe | Version | Status |
|---|---|---|
| `recipes-hep/root` | ROOT 6.40.02 (`-Dminimal=ON`, C++23) | builds; runs in the qemuriscv64 image, TTree + RNTuple I/O ([doc/04-root.md](doc/04-root.md)) |
| `recipes-hep/gaudi` | Gaudi v41r1 | builds; TinyExperiment runs in the qemuriscv64 image (`Gaudi`, `gaudirun.py`) ([doc/06-gaudi.md](doc/06-gaudi.md)) |
| Allen Core | — | to do |

Other dependencies (boost, tbb, fmt, nlohmann-json, microsoft-gsl, zstd, python3)
come from oe-core / meta-oe. range-v3 was dropped with Gaudi v41r1.
`scripts/qemu-smoke-test.py` boots the qemuriscv64 image and runs the ROOT + Gaudi
smoke tests ([doc/05-qemu-riscv64.md](doc/05-qemu-riscv64.md)).

## Usage

```
bitbake-layers add-layer /path/to/meta-allen
bitbake root
```

## Documentation

Full from-scratch procedure: [doc/README.md](doc/README.md).

**Important:** keep bitbake's `TMPDIR` and `SSTATE_DIR` off CephFS. Its kernel client
corrupts sparse files: [doc/known-issue-cephfs.md](doc/known-issue-cephfs.md)
(reproducer: `scripts/ceph-hole-repro.sh`).

## Maintainer

Gonzalo Diaz Lopez
