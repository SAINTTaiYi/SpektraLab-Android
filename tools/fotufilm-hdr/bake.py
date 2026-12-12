#!/usr/bin/env python3
"""Bake fotufilm's per-medium HDR shoulder table.

For each (stock, medium) the engine can reach, develop a 64-step neutral wedge
and read how much the print's own top-end compression gave up. The table is the
gain a gain map must carry to hand that compression back -- measured, not fitted.

Output: assets/fotufilm/hdr/<stock>__<medium>.f32, 256 little-endian float32,
indexed by the SDR code the pixel ends up at. `floor` is NOT included; the app
adds its own viewing-condition lift at runtime.
"""
import os, struct, subprocess, sys, math
from PIL import Image

HERE  = os.path.dirname(os.path.abspath(__file__))
REPO  = os.environ.get("SPEK_REPO") or os.path.expanduser("~/SpektraLab-apk")
ASSET = os.path.join(REPO, "app/src/main/assets/fotufilm")
OUT   = os.path.join(ASSET, "hdr")
CACHE = os.path.join(HERE, "cache")
WEDGE = os.path.join(HERE, "wedge.png")
LIB   = os.path.join(HERE, "lib")
FHS   = os.environ.get("SPEK_FH_SLOTS") or os.path.expanduser("~/spk-debug/cpphost/fh_slots")

N, BAR, HH = 64, 16, 96
EV_LO, EV_HI = -7.0, 0.0

# The engine's medium directory -> the table it prints through.
BINS = {
    "crystal-archive": "paper_crystal_archive.bin",
    "ektacolor-edge": "paper_ektacolor_edge.bin",
    "endura-premier": "paper_endura_premier.bin",
    "vision-2383": "paper_vision_2383.bin",
    "vision-2393": "paper_vision_2393.bin",
    "eterna-cp": "paper_eterna_cp.bin",
    "eterna-cp-3521xd": "paper_eterna_cp_3521xd.bin",
    "exr-5386": "paper_exr_5386.bin",
    "agfa-cp30": "paper_agfa_cp30.bin",
    "ilfochrome-cps-1k": "paper_ilfochrome_cps1k.bin",
    "ilfochrome-clm-1k": "paper_ilfochrome_clm1k.bin",
    "screen": "paper_ektacolor_edge.bin",
    "negative": "negative",
    "cineon-log": "cineon-log",
}
# Grain, halation and flare off: a tone measurement wants nothing else moving.
KILL = "mul:30=0;mul:31=0;mul:32=0;mul:18=0;mul:19=0;mul:20=0;mul:57=0"
CAP = 2.0          # the most shoulder one print may hand back


def lin(c):
    x = c / 255.0
    return x / 12.92 if x <= 0.04045 else ((x + 0.055) / 1.055) ** 2.4


def srgb(x):
    x = max(0.0, min(1.0, x))
    return 12.92 * x if x <= 0.0031308 else 1.055 * x ** (1 / 2.4) - 0.055


def make_wedge():
    if os.path.exists(WEDGE):
        return
    w = N * BAR
    im = Image.new("RGB", (w, HH))
    px = im.load()
    for i in range(N):
        c = round(255 * srgb(2.0 ** (EV_LO + (EV_HI - EV_LO) * i / (N - 1))))
        for x in range(i * BAR, i * BAR + BAR):
            for y in range(HH):
                px[x, y] = (c, c, c)
    im.save(WEDGE)


def develop(stock, medium, paper, out):
    screen = "1" if medium == "screen" else "0"
    cmd = [FHS, ASSET, os.path.join(ASSET, "cfg", stock, medium) + "/", WEDGE, out,
           stock, paper, "1024", screen, CACHE, KILL]
    env = dict(os.environ)
    env["LD_LIBRARY_PATH"] = ":".join([os.path.dirname(FHS), LIB, "/system/lib64",
                                       os.environ.get("PREFIX", "") + "/lib"])
    r = subprocess.run(cmd, capture_output=True, env=env)
    return r.returncode, (r.stdout + r.stderr).decode("utf-8", "replace")


def read_curve(path):
    im = Image.open(path).convert("RGB")
    px = im.load()
    out = []
    for i in range(N):
        x = i * BAR + BAR // 2
        v = sorted(px[x, y][1] for y in range(HH // 2 - 10, HH // 2 + 10))
        out.append(v[len(v) // 2])
    return out


def build_table(A):
    x = [math.log2(max(2.0 ** (EV_LO + (EV_HI - EV_LO) * i / (N - 1)), 1e-6)) for i in range(N)]
    u = [math.log2(max(lin(c), 1e-6)) for c in A]
    white = A[-1]

    def near(frac):
        t, best = frac * white, 0
        for i in range(N):
            if abs(A[i] - t) < abs(A[best] - t):
                best = i
        return best
    i1, i2 = near(0.30), near(0.70)
    g = (u[i2] - u[i1]) / max(1e-9, x[i2] - x[i1])

    def slope(i):
        j = min(N - 1, i + 4)
        return (u[j] - u[i]) / max(1e-9, x[j] - x[i])
    knee = 4
    for i in range(N - 6, 3, -1):
        if slope(i) >= 0.8 * g:
            knee = i + 1
            break

    # **Above the knee only.** Straightening extends the mid chord in both
    # directions, and below the knee the print's toe sits *far* under that chord --
    # a transparency's toe by four stops. Without this gate the gain is largest at
    # the bottom of the picture, which is the opposite of a shoulder: Provia came
    # out with a flat 2.0 everywhere and Instax with a flat 1.34.
    gain = [0.0 if x[i] < x[knee] else max(0.0, min(CAP, (u[knee] + g * (x[i] - x[knee])) - u[i]))
            for i in range(N)]

    # **Collapse the plateaus before interpolating.** Near the shoulder two adjacent
    # bars can land on the same 8-bit code, and `(c - y0) / (y1 - y0)` then divides by
    # 1e-9 and throws the gain off by whole stops -- which is not a cosmetic wobble,
    # it makes the table non-monotone and the file's declared top a lie.
    ys, gs = [], []
    for i in range(N):
        if ys and A[i] == ys[-1]:
            gs[-1] = gain[i]
        else:
            ys.append(A[i])
            gs.append(gain[i])

    def at(c):
        if c <= ys[0]:
            return gs[0]
        if c >= ys[-1]:
            return gs[-1]
        for i in range(len(ys) - 1):
            if ys[i] < c <= ys[i + 1]:
                t = (c - ys[i]) / (ys[i + 1] - ys[i])
                return gs[i] + t * (gs[i + 1] - gs[i])
        return gs[-1]

    tab = [at(c) for c in range(256)]
    # A gain map's declared maximum has to be the table's maximum. Clamp any residual
    # wobble so the two agree exactly.
    top = tab[0]
    for i in range(1, 256):
        if tab[i] < top:
            tab[i] = top
        else:
            top = tab[i]
    return tab, knee, g, white


def main(argv):
    only = set(argv[1:])
    os.makedirs(OUT, exist_ok=True)
    os.makedirs(CACHE, exist_ok=True)
    make_wedge()
    stocks = sorted(d for d in os.listdir(os.path.join(ASSET, "cfg"))
                    if os.path.isdir(os.path.join(ASSET, "cfg", d)))
    if only:
        stocks = [s for s in stocks if s in only]
    made = skipped = failed = 0
    for st in stocks:
        for md in sorted(os.listdir(os.path.join(ASSET, "cfg", st))):
            if not os.path.isdir(os.path.join(ASSET, "cfg", st, md)):
                continue
            dst = os.path.join(OUT, f"{st}__{md}.f32")
            if os.path.exists(dst) and dst not in ():
                skipped += 1
                continue
            paper = BINS.get(md, "paper_ektacolor_edge.bin")
            tmp = os.path.join(HERE, "probe.jpg")
            rc, log = develop(st, md, paper, tmp)
            if rc != 0 or not os.path.exists(tmp):
                print(f"FAIL {st}/{md} rc={rc}\n{log[-400:]}")
                failed += 1
                continue
            A = read_curve(tmp)
            # A print brightens as the scene does. `.negative` and `.cineon-log` do not print
            # at all -- the first shows the inverted dyes, the second writes code values -- so
            # their "shoulder" is meaningless and a table from them would be a lie.
            ups = sum(1 for i in range(len(A) - 1) if A[i + 1] >= A[i])
            if A[-1] < 128 or ups < len(A) * 3 // 4:
                print(f"SKIP {st}/{md} (not a print: white {A[-1]}, {ups}/{len(A)-1} rising)")
                failed += 0
                continue
            tab, knee, g, white = build_table(A)
            with open(dst, "wb") as f:
                f.write(struct.pack("<256f", *tab))
            print(f"{st:22s} {md:18s} white {white:3d}  knee {knee:2d}  slope {g:4.2f}  top {tab[255]:4.2f}")
            made += 1
    print(f"done: {made} made, {skipped} skipped, {failed} failed")


if __name__ == "__main__":
    main(sys.argv)
