# Known issue: image task hash depends on the CPU count

## Symptom

`bitbake core-image-minimal` reports, for the image conversion tasks:
```
ERROR: When reparsing …/core-image-minimal.bb:do_image_tar, the basehash value changed from … to ….
The metadata is not deterministic and this needs to be fixed.
ERROR: core-image-minimal-1.0-r0 do_image_tar: Taskhash mismatch … versus …
```
(same for `do_image_ext4`). The tasks still run and succeed, but bitbake exits
with an error. First seen 2026-12-16 in build-qemu.

## Cause

oe-core `meta/conf/bitbake.conf`:
```
ZSTD_THREADS ?= "${@oe.utils.cpu_count(at_least=2)}"
ZSTD_DEFAULTS ?= "--threads=${ZSTD_THREADS} -${ZSTD_COMPRESSION_LEVEL}"
ZSTD_DEFAULTS[vardepsexclude] = "ZSTD_THREADS"
```
`oe.utils.cpu_count()` is `len(os.sched_getaffinity(0))`: the number of CPUs the
bitbake **process is allowed to use** (it follows `taskset`, cgroups/Slurm limits),
not the number the machine has. The `vardepsexclude` is meant to keep it out of the
hashes, but `CONVERSION_CMD:zst` (image_types.bbclass) is expanded into the text of
`do_image_tar`/`do_image_ext4`, so the number is part of the task's basehash.
Signature diff of the 2026-12-16 failure (`bb.siggen.compare_sigfiles` on the
`tmp/stamps/…/core-image-minimal/1.0.do_image_tar.sigdata.*` files):
```
-	zstd -f -k -c --threads=30 -3 core-image-minimal-qemuriscv64.rootfs….tar > ….tar.zst
+	zstd -f -k -c --threads=20 -3 core-image-minimal-qemuriscv64.rootfs….tar > ….tar.zst
```
How the two values meet:
1. bitbake keeps parsed recipes in a **parse cache** (`$TMPDIR/cache/bb_cache.dat`).
   Recipes whose files didn't change are not re-parsed; their entries (and hashes)
   are carried over, even into a new cache file. The `core-image-minimal` entry
   dated from a session whose bitbake could use **30** CPUs.
2. On 2026-12-16 the build processes could use only **20** CPUs (all task logs
   show `ninja -j 20`; lpns245 has 30 cores).
3. When a task runs, the worker re-parses its recipe in the current process
   (20 CPUs) and compares the basehash with the cooker's (cached, 30): mismatch.

Only `ZSTD_THREADS` has this effect. `BB_NUMBER_THREADS` and `PARALLEL_MAKE` also
come from `cpu_count()` but are excluded from all hashes (`BB_HASHEXCLUDE_COMMON`).
`ZSTD_THREADS` does not limit the build's cores: it only sets zstd's threads when
compressing images (and RPM packages).

## Is a rerun enough?

For that build, yes: the error is cosmetic.
- The failed run already did the work correctly: the image was written, compressed
  with the current thread count (`run.do_image_tar`: `--threads=20`), and the stamp
  was saved under the cooker's hash.
- The next `bitbake core-image-minimal` computes the same cached hash, finds the
  stamp, and runs nothing: `4765 didn't need to be rerun and all succeeded`
  (verified 2026-12-16).

It can come back whenever both are true:
- the image tasks have to run again (new package in the image, changed rootfs), and
- the CPU count of the current session differs from the one in which the image
  recipe was last parsed into the cache.

Any change to the configuration (`conf/local.conf`, `bblayers.conf`, a layer's
`conf/`) invalidates the whole parse cache, so everything is re-parsed with the
current CPU count and the two values agree again.

## Fix options (not applied)

- Pin the value in `conf/local.conf` of each build dir, e.g. `ZSTD_THREADS = "20"`.
  The hash then no longer depends on the CPU count. oe-core's own autobuilder
  configuration does this (`meta/conf/fragments/yocto-autobuilder/autobuilder-resource-constraints.conf`:
  `ZSTD_THREADS = '8'`). It only affects compression speed.
- Always build from shells with the same CPU limit (check with `nproc`).
- Decision 2026-12-16: not pinned; rerun when it happens.
