SUMMARY = "Range library for C++14/17/20 (header-only)"
HOMEPAGE = "https://github.com/ericniebler/range-v3"
LICENSE = "BSL-1.0"
LIC_FILES_CHKSUM = "file://LICENSE.txt;md5=5dc23d5193abaedb6e42f05650004624"

# Tag 0.12.0
SRC_URI = "git://github.com/ericniebler/range-v3.git;protocol=https;nobranch=1"
SRCREV = "a81477931a8aa2ad025c6bda0609f38e09e4d7ec"

inherit cmake

EXTRA_OECMAKE = " \
    -DRANGE_V3_TESTS=OFF \
    -DRANGE_V3_EXAMPLES=OFF \
    -DRANGE_V3_DOCS=OFF \
    -DRANGE_V3_PERF=OFF \
"

# Header-only: everything goes to ${PN}-dev; keep the (empty) main package.
ALLOW_EMPTY:${PN} = "1"
