#!/bin/bash
# CephFS kernel client: a buffered read of a file whose 4 MiB object ends in a hole
# returns ALL ZEROS for that object (data on the OSDs is intact: O_DIRECT reads it fine).
# Usage: ceph-hole-repro.sh <directory on a kernel-mounted CephFS>
set -e
d="$1"; f="$d/ceph-hole-repro.$$.hole"; g="$d/ceph-hole-repro.$$.full"
echo "host=$(hostname)  kernel=$(uname -r)  fs=$(stat -f -c %T "$d")"
dd if=/dev/urandom of="$g" bs=1M count=4 status=none   # control: 4 MiB, no hole
dd if="$g" of="$f" bs=1M count=2 status=none           # same first 2 MiB ...
truncate -s 4M "$f"                                    # ... then extend: hole at the end of object 0
sync "$f" "$g"
getfattr -n ceph.file.layout "$f" 2>/dev/null | grep layout || true
for x in "$g" "$f"; do
  a=$(md5sum < "$x" | cut -c1-32)
  dd if="$x" iflag=nocache count=0 status=none          # drop this file's page cache (POSIX_FADV_DONTNEED)
  b=$(md5sum < "$x" | cut -c1-32)
  c=$(dd if="$x" iflag=direct bs=4M status=none | md5sum | cut -c1-32)
  z=$(cmp -l <(head -c 2M "$x") <(head -c 2M "$g") | wc -l)
  printf '%-5s cached=%s  reread=%s  O_DIRECT=%s  %s  (bytes differing in first 2 MiB: %s)\n' \
    "${x##*.}" "${a:0:8}" "${b:0:8}" "${c:0:8}" "$([ "$a" = "$b" ] && echo OK || echo CORRUPT)" "$z"
done
rm -f "$f" "$g"
