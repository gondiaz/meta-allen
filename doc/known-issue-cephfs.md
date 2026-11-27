# Known issue: CephFS corrupts build output (keep TMPDIR and sstate on local disk)

**Rule:** the bitbake `TMPDIR` and `SSTATE_DIR` must be on a local disk, never on
the CephFS `/home`. Layers, `conf/`, downloads and buildtools can stay on CephFS.
Setup: [02-yocto-setup.md](02-yocto-setup.md#build-output-on-local-disk).

## Symptom

`runqemu` printed the OpenSBI banner (last line `Boot HART MEDELEG …`) and then
nothing, with no kernel message even with `earlycon=sbi loglevel=8`. Rebuilding the
kernel did not help.

## Cause

The CephFS **kernel client** reads back **all zeros** for any 4 MiB object
(the default object size) whose data is followed by a hole up to the end of the object.
This happens on buffered reads once the page cache is dropped. The data on the
servers is intact: `O_DIRECT` reads it correctly.

| 4 MiB object layout | Buffered read |
|---|---|
| full of data | OK |
| data · hole · data | OK |
| hole · data | OK |
| data · hole (to the object end) | **all zeros** |
| hole · small data · hole | **all zeros** |

Yocto writes such sparse files in two places:
- `objcopy -O binary` (e.g. the kernel `Image`) seeks over the gaps between sections.
- sstate archives are unpacked with sparse support (`tar -S`, `sstate.bbclass`).

Any later copy (deploy, rootfs, a new sstate archive) makes the zeros permanent.
In our case two 4 MiB blocks of the qemuriscv64 kernel `Image` were zero, including
`setup_vm`. The CPU took an illegal-instruction trap right after the MMU switch, and the
kernel parked silently. How it was found:
- `info registers` in the QEMU monitor showed `scause=2` and `sepc` in a zeroed block.
- `-d int` showed `tval=0`.
- Comparing the `Image` with its `vmlinux` showed the zeroed 4 MiB blocks.

Good kernel `Image` (linux-yocto 6.18.54 qemuriscv64): md5 `fe748812ea9f10f53c8b420e824e981b`.
The corrupted one: `38dd241817a2aa3f36a0d66ee0ebfdc4`.

Seen with Ubuntu 24.04 kernels 6.8.0-149 (lpns245) and 6.8.0-151 (lpnslurm01), mount
`/exports/AI/home` on `/home` (pool `lpnhefs_data`, `object_size=4194304`, `stripe_count=1`).
A possibly related upstream report: kernel bugzilla 219237.

## Reproducer

[`scripts/ceph-hole-repro.sh`](../scripts/ceph-hole-repro.sh) `<dir>` writes a 4 MiB
random file (control) and a file with the same first 2 MiB followed by a hole. It drops
the page cache and reads both files back.
```
$ scripts/ceph-hole-repro.sh ~/somewhere-on-cephfs
host=lpnslurm01  kernel=6.8.0-151-generic  fs=ceph
ceph.file.layout="stripe_unit=4194304 stripe_count=1 object_size=4194304 pool=lpnhefs_data"
full  cached=df941640  reread=df941640  O_DIRECT=df941640  OK  (bytes differing in first 2 MiB: 0)
hole  cached=c0175733  reread=b5cfa9d6  O_DIRECT=c0175733  CORRUPT  (bytes differing in first 2 MiB: 2089056)
$ scripts/ceph-hole-repro.sh /tmp            # local ext4: both OK
```
`b5cfa9d6…` is the md5 of 4 MiB of zeros.

## What was changed (2026-11-19)

| File | Change |
|---|---|
| `~/bitbake-builds/site.conf` (shared by both build dirs) | `SSTATE_DIR ?= "/data/ia/gdiazlop/yocto/sstate-cache"` (was `~/bitbake-builds/.sstate-cache`) |
| `poky-wrynose/build/conf/local.conf` | `TMPDIR = "/data/ia/gdiazlop/yocto/build/tmp"` |
| `poky-wrynose/build-qemu/conf/local.conf` | `TMPDIR = "/data/ia/gdiazlop/yocto/build-qemu/tmp"` |
| container command | extra `--bind /data/ia/gdiazlop` |

- `/data` is the local XFS disk of **lpns245**. On other nodes it is an NFS mount
  of it, and bitbake refuses to run there (`BB_HASHSERVE_DB_DIR … cannot be on a NFS mount`).
  So **run bitbake on lpns245 only**.
- The old CephFS `~/bitbake-builds/.sstate-cache` and `poky-wrynose/*/tmp` were kept but
  are untrusted. Don't reuse them, e.g. as `SSTATE_MIRRORS`.
- Both images are rebuilt from scratch on local disk. The qemuriscv64 image (2026-11-19)
  boots to `qemuriscv64 login:`. The board image rebuild started on 2026-11-27.
