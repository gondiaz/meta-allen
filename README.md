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
| `recipes-hep/root` | ROOT 6.40.02 (`-Dminimal=ON`) | builds; runs under qemu-user ([doc/04-root.md](doc/04-root.md)) |
| Gaudi, Allen Core and their dependencies | — | to do |

## Usage

```
bitbake-layers add-layer /path/to/meta-allen
bitbake root
```

## Documentation

Full from-scratch procedure: [doc/README.md](doc/README.md).

## Maintainer

Gonzalo Diaz Lopez
