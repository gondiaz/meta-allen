#!/usr/bin/env python3
"""ROOT + Gaudi smoke test of the qemuriscv64 image (meta-allen doc/05, doc/06).

Boots the build-qemu core-image-minimal with runqemu inside the apptainer
sandbox (user mode), logs in as root on the serial console (needs
empty-root-password, see doc/05), runs the tests below and powers off.
Each test passes if its command exits 0 (ROOT tests grep their own output:
`root -q -e` exits with the value of the last line).

Usage, on the build host from the project dir (the one with workspace/ and
almalinux9_sandbox/), with no bitbake needed:
    python3 workspace/bitbake-builds/extra-layers/meta-allen/scripts/qemu-smoke-test.py <logfile>
The qemuboot.conf is passed explicitly, so runqemu doesn't call `bitbake -e`
(which would wait for the lock of a running build).
Prints a list of (test, exit code, seconds)."""
import os, pty, sys, time, select, re

failed = False

LOG = open(sys.argv[1], "wb")
inner = ("unset LD_LIBRARY_PATH; "
         "source ~/bitbake-builds/poky-wrynose/buildtools/environment-setup-x86_64-pokysdk-linux; "
         "source ~/bitbake-builds/poky-wrynose/layers/openembedded-core/oe-init-build-env "
         "/root/bitbake-builds/poky-wrynose/build-qemu >/dev/null; "
         "runqemu /data/ia/gdiazlop/yocto/build-qemu/tmp/deploy/images/qemuriscv64/core-image-minimal-qemuriscv64.rootfs.qemuboot.conf nographic slirp snapshot")
argv = ["apptainer", "exec", "--home", "/root", "--bind", "./workspace:/root",
        "--bind", "/data/ia/gdiazlop", "--pwd", "/root", "almalinux9_sandbox/",
        "bash", "-c", inner]

pid, fd = pty.fork()
if pid == 0:
    os.execvp(argv[0], argv)

buf = b""
def expect(pat, timeout):
    global buf
    rx = re.compile(pat.encode())
    end = time.time() + timeout
    while time.time() < end:
        m = rx.search(buf)
        if m:
            out, buf = buf[:m.end()], buf[m.end():]
            return out
        r, _, _ = select.select([fd], [], [], 1)
        if r:
            try:
                data = os.read(fd, 65536)
            except OSError:
                break
            if not data:
                break
            LOG.write(data); LOG.flush()
            buf += data
    raise TimeoutError(f"timeout waiting for {pat!r}")

def send(s):
    os.write(fd, s.encode())

n = 0
def run(cmd, timeout=1800):
    """Run a command in the guest, return (rc, output)."""
    global n
    n += 1
    mark = f"__RC{n}__"
    send(f"{cmd}; echo {mark}=$?\n")
    out = expect(mark + r"=(\d+)", timeout)
    rc = int(re.search((mark + r"=(\d+)").encode(), out).group(1))
    return rc

results = []
try:
    expect(r"login:", 900)
    send("root\n")
    expect(r"root@qemuriscv64:~# ", 120)
    send("stty -echo cols 200\n"); expect(r"# ", 30)
    tests = [
        ("uname", "uname -a; cat /proc/cpuinfo | head -8; free -m"),
        ("root-version", "root --version"),
        ("root-cxx23", "root -b -q -e 'std::cout << \"__cplusplus=\" << __cplusplus << \" ROOT=\" << gROOT->GetVersion() << std::endl;' | tee /tmp/o; grep -q '__cplusplus=2023' /tmp/o"),
        ("root-io", "cd /tmp && root -b -q -e 'TFile f(\"t.root\",\"RECREATE\"); TTree t(\"t\",\"t\"); double x; t.Branch(\"x\",&x); for(int i=0;i<1000;++i){x=i*0.5; t.Fill();} t.Write(); f.Close(); TFile g(\"t.root\"); auto *tt=g.Get<TTree>(\"t\"); std::cout << \"entries=\" << tt->GetEntries() << \" sum=\" << tt->Draw(\"x\",\"\",\"goff\") << std::endl;' | tee /tmp/o; grep -q 'entries=1000' /tmp/o"),
        ("root-rntuple", "cd /tmp && root -b -q -e 'auto m = ROOT::RNTupleModel::Create(); auto px = m->MakeField<float>(\"px\"); { auto w = ROOT::RNTupleWriter::Recreate(std::move(m), \"nt\", \"nt.root\"); for (int i = 0; i < 100; ++i) { *px = i; w->Fill(); } } auto r = ROOT::RNTupleReader::Open(\"nt\", \"nt.root\"); std::cout << \"rntuple_entries=\" << r->GetNEntries() << std::endl;' | tee /tmp/o; grep -q 'rntuple_entries=100' /tmp/o"),
        ("gaudi-tiny", "cd /tmp && cat > tiny.opts <<'END'\n"
            "ApplicationMgr.EvtSel  = \"NONE\";\n"
            "ApplicationMgr.EvtMax  = 10;\n"
            "ApplicationMgr.ExtSvc += { \"Gaudi::Monitoring::MessageSvcSink\" };\n"
            "ApplicationMgr.TopAlg  = {\n"
            "  \"Gaudi::Example::TinyExperiment::GeneratorAlg/GeneratorAlg\",\n"
            "  \"Gaudi::Example::TinyExperiment::SimulationAlg/SimulationAlg\",\n"
            "  \"Gaudi::Example::TinyExperiment::DigitizationAlg/DigitizationAlg\",\n"
            "  \"Gaudi::Example::TinyExperiment::TrackingAlg/TrackingAlg\",\n"
            "  \"Gaudi::Example::TinyExperiment::CheckerAlg/CheckerAlg\"\n"
            "};\n"
            "RandomGenSvc.RandomSeed          = 1234;\n"
            "GeneratorAlg.NbTracksToGenerate  = 10;\n"
            "SimulationAlg.NbHitsPerTrack     = 15;\n"
            "DigitizationAlg.SigmaNoise       = 0.1;\n"
            "TrackingAlg.NumberBins           = 100;\n"
            "TrackingAlg.Sensibility          = 6;\n"
            "CheckerAlg.DeltaThetaMax         = 0.01;\n"
            "END\n"
            "env | grep -E 'GAUDI|LD_LIBRARY' ; Gaudi /tmp/tiny.opts | tee /tmp/o; grep -q 'properly reconstructed\"  *|  *58 |' /tmp/o"),
        ("gaudirun-py", "cd /tmp && gaudirun.py /tmp/tiny.opts | tee /tmp/o; grep -q 'properly reconstructed\"  *|  *58 |' /tmp/o"),
    ]
    for name, cmd in tests:
        LOG.write(f"\n##### TEST {name} #####\n".encode()); LOG.flush()
        t0 = time.time()
        rc = run(cmd)
        results.append((name, rc, round(time.time() - t0)))
    send("poweroff\n")
    try:
        expect(r"reboot: Power down|System halted|qemu-system.*terminating", 300)
    except TimeoutError:
        pass
finally:
    LOG.write(("\n##### RESULTS " + repr(results) + "\n").encode())
    LOG.close()
    print(results)
    failed = len(results) == 0 or any(rc != 0 for _, rc, _ in results)
    try:
        os.kill(pid, 15)
    except ProcessLookupError:
        pass
sys.exit(1 if failed else 0)
