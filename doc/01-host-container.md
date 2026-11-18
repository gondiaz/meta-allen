# 1. Build host: AlmaLinux 9 Apptainer container

Yocto 6.x supports AlmaLinux 9 as a build host. Packages follow the
[Yocto system requirements for AlmaLinux](https://docs.yoctoproject.org/ref-manual/system-requirements.html#almalinux-packages),
plus the extras needed by the AMD tools.

## Create the sandbox (host shell, project dir)

```
mkdir -p workspace
apptainer pull almalinux_9.sif docker://almalinux@sha256:245f8aab832fe800aa42bdab5fad75ebbd8e0b4c9f24820a83c638b177857ae2
apptainer build --fix-perms --sandbox almalinux9_sandbox almalinux_9.sif
```

## Install packages (root mode)

```
apptainer shell -f --writable --home /root --bind ./workspace:/root --pwd /root almalinux9_sandbox/
```
```
# Yocto host packages
dnf install -y epel-release
dnf install -y dnf-plugins-core
dnf config-manager --set-enabled crb
dnf makecache
dnf install -y bzip2 chrpath cpio cpp diffstat diffutils gawk gcc gcc-c++ git \
    glibc-devel glibc-langpack-en gzip libacl make patch perl perl-Data-Dumper \
    perl-Text-ParseWords perl-Thread-Queue python3 python3-GitPython python3-jinja2 \
    python3-pexpect python3-pip rpcgen socat tar texinfo unzip wget which xz zstd
# sstate CDN / hash-equivalence server (fragment core/yocto/sstate-mirror-cdn)
dnf install -y python3-websockets
# AMD XSCT (sdtgen) runtime libraries
dnf install -y libX11 libpng pixman ncurses-compat-libs
# AMD gen-machine-conf
dnf install -y python3-pyyaml
exit
```

Never run a bare `dnf update`: it would move the sandbox to a newer minor release.

## Alternative: build a .sif from the definition file

The same steps are in the project's `container/almalinux_9.def`:
```
cd container && apptainer build ../microblaze.sif almalinux_9.def
```

## Enter for builds (user mode)

```
apptainer shell --home /root --bind ./workspace:/root --pwd /root almalinux9_sandbox/
```
