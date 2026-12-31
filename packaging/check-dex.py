#!/usr/bin/env python3
"""Looks for a miscompiled method in built APKs: a number loaded into a register that is then used as an object.

D8 / R8 did this to a very large method (openPlayer, 416 registers): the new object's register was overwritten with a
constant just before its constructor call, and the app crashed when a player opened. Neither the build nor the unit
tests notice. Needs dexdump (Android SDK build-tools).

  packaging/check-dex.py <dexdump> <apk>...      exit code 1 when something is found
"""
import concurrent.futures, os, re, subprocess, sys, tempfile, zipfile

INSN = re.compile(r"^[0-9a-f]+: .*?\|([0-9a-f]{4,}): (\S+)(?: (.*))?$")
CONST = re.compile(r"^const(/4|/16|/high16)?$")
TARGET = re.compile(r"\b([0-9a-f]{4,}) // [+-]")


def registers(args):
    m = re.match(r"\{(.*?)\}", args)
    if not m:
        return []
    span = re.match(r"v(\d+) \.\. v(\d+)$", m[1])
    if span:
        return list(range(int(span[1]), int(span[2]) + 1))
    return [int(r[1:]) for r in m[1].split(", ") if r]


def arguments(op, args):
    """(register, is an object) for each argument of an invoke."""
    regs = registers(args)
    sig = re.search(r":\((.*?)\)", args)
    if not sig:
        return []
    out, i = [], 0
    if not op.startswith("invoke-static"):
        out.append((regs[0], True))
        i = 1
    for t in re.findall(r"\[*(?:L[^;]*;|[ZBSCIFJD])", sig[1]):
        if i >= len(regs):
            break
        out.append((regs[i], t[0] in "[L"))
        i += 2 if t in ("J", "D") else 1
    return out


def check(dexdump, dex, label):
    found, methods, biggest = [], 0, (0, "")
    cls = name = ""
    consts, code = {}, []

    def finish():
        # Within straight-line code only: a jump target forgets what the registers hold.
        targets = {t for _, _, a in code for t in TARGET.findall(a)}
        consts.clear()
        for addr, op, args in code:
            if addr in targets:
                consts.clear()
            if op.startswith("invoke"):
                for reg, is_object in arguments(op, args):
                    if is_object and consts.get(reg):
                        found.append(f"{label}: {cls}.{name} at {addr}: v{reg} holds the number {consts[reg]}, used as an object in {args[:160]}")
                continue
            m = re.match(r"v(\d+)", args)
            if m and not op.startswith(("iput", "sput", "aput", "if-", "return", "throw", "monitor", "goto", "check-cast", "packed", "sparse", "fill")):
                reg = int(m[1])
                consts.pop(reg, None)
                if op.endswith("-wide") or "-wide/" in op:
                    consts.pop(reg + 1, None)
                elif CONST.match(op):
                    n = re.search(r"#(?:int|float) (-?[\d.]+)", args)
                    if n and float(n[1]) != 0:
                        consts[reg] = n[1]
                elif op.startswith("move") and op.split("/")[0] in ("move", "move-object"):
                    src = re.search(r", v(\d+)", args)
                    if src and int(src[1]) in consts:
                        consts[reg] = consts[int(src[1])]
            if op.startswith(("goto", "return", "throw")):
                consts.clear()

    p = subprocess.Popen([dexdump, "-d", dex], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, errors="replace")
    for line in p.stdout:
        m = INSN.match(line)
        if m:
            code.append((m[1], m[2], m[3] or ""))
            continue
        if "name          : '" in line:
            finish()
            code.clear()
            name = line.split("'")[1]
            methods += 1
        elif "(in L" in line:
            cls = line.split("(in L")[1].split(";")[0]
        elif "registers     :" in line:
            n = int(line.split(":")[1])
            if n > biggest[0]:
                biggest = (n, f"{cls}.{name}")
    finish()
    p.wait()
    if p.returncode or not methods:
        found.append(f"{label}: dexdump couldn't read it")
    return found, methods, biggest


def main():
    dexdump, apks = sys.argv[1], sys.argv[2:]
    if not apks:
        sys.exit(__doc__)
    bad = []
    with tempfile.TemporaryDirectory() as tmp, concurrent.futures.ThreadPoolExecutor(min(4, os.cpu_count() or 1)) as pool:
        for i, apk in enumerate(apks):
            jobs = []
            with zipfile.ZipFile(apk) as z:
                for n in z.namelist():
                    if re.fullmatch(r"classes\d*\.dex", n):
                        path = os.path.join(tmp, f"{i}-{n}")
                        with open(path, "wb") as f:
                            f.write(z.read(n))
                        jobs.append(pool.submit(check, dexdump, path, f"{os.path.basename(apk)} {n}"))
            results = [j.result() for j in jobs]
            found = [x for r in results for x in r[0]] or ([] if jobs else [f"{apk}: no dex files"])
            big = max((r[2] for r in results), default=(0, ""))
            print(f"{os.path.basename(apk)}: {sum(r[1] for r in results)} methods, {len(found)} miscompiled; most registers: {big[0]} in {big[1]}")
            bad += found
    for b in bad:
        print("  " + b)
    sys.exit(1 if bad else 0)


main()
