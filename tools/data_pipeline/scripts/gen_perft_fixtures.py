#!/usr/bin/env python3
"""用本机 Pikafish 生成走法生成器的 perft 对照基准（测试夹具）。

输出 JSON 行：{"fen":..., "depth":d, "nodes":N, "divide":{"h2e2":n,...}}
"""
import json, random, subprocess, sys

PF = sys.argv[1]
OUT = sys.argv[2]
OPENINGS = sys.argv[3]

random.seed(20261224)

def collect_lines(node, path, out, depth=0):
    ch = node.get("children") or []
    if path and (not ch or random.random() < 0.05):
        out.append(list(path))
    for c in ch:
        if random.random() < 0.35 or depth < 2:
            collect_lines(c, path + [c["ucci"]], out, depth + 1)

data = json.load(open(OPENINGS))
lines = []
for s in data["systems"]:
    collect_lines(s["root"], [], lines)
random.shuffle(lines)
lines = lines[:60]

extra_fens = [
    # 将帅照面约束、炮架、蹩腿、塞眼等手工构造局面
    "3k5/9/9/9/9/9/9/9/9/4K4 w - - 0 1",
    "4k4/4a4/9/9/9/9/9/9/4A4/4K4 w - - 0 1",
    "3ak4/4a4/9/9/4c4/9/9/4C4/9/3K5 w - - 0 1",
    "r1bakab1r/9/1cn4c1/p1p1p1p1p/9/9/P1P1P1P1P/1C2B2C1/9/RN1AKABNR w - - 0 1",
    "4kab2/4a4/4b4/9/2n6/9/9/9/4A4/3AK4 w - - 0 1",
    "3k5/4P4/9/9/9/9/9/9/9/5K3 b - - 0 1",
    "2bak4/4a4/4b4/9/9/9/9/9/4p4/3K5 w - - 0 1",
    "4k4/9/9/9/9/9/9/9/4r4/3K5 w - - 0 1",
    "5k3/9/9/9/9/9/9/9/9/R2K5 w - - 0 1",
]

p = subprocess.Popen([PF], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, bufsize=1)

def send(cmd):
    p.stdin.write(cmd + "\n"); p.stdin.flush()

def read_until(pred):
    lines = []
    while True:
        l = p.stdout.readline()
        if not l:
            raise RuntimeError("engine died")
        l = l.rstrip("\n")
        lines.append(l)
        if pred(l):
            return lines

send("uci"); read_until(lambda l: l == "uciok")
send("isready"); read_until(lambda l: l == "readyok")

def fen_of(setup):
    send(setup); send("d")
    ls = read_until(lambda l: l.startswith("Checkers") or l.startswith("Key"))
    for l in ls:
        if l.startswith("Fen:"):
            return l[4:].strip()
    # 继续读到 Fen
    ls = read_until(lambda l: l.startswith("Fen:"))
    return ls[-1][4:].strip()

def perft(setup, depth):
    send(setup); send(f"go perft {depth}")
    ls = read_until(lambda l: l.startswith("Nodes searched"))
    divide = {}
    for l in ls:
        if ":" in l and not l.startswith("Nodes"):
            k, v = l.split(":", 1)
            k = k.strip()
            if len(k) == 4:
                divide[k] = int(v.strip())
    nodes = int(ls[-1].split(":")[1])
    return nodes, divide

out = open(OUT, "w")
setups = [("position startpos", None)]
for l in lines:
    setups.append(("position startpos moves " + " ".join(l), None))
for f in extra_fens:
    setups.append(("position fen " + f, None))
count = 0
for setup, _ in setups:
    fen = fen_of(setup)
    depth = 3 if setup == "position startpos" else 2
    nodes, divide = perft("position fen " + fen, depth)
    out.write(json.dumps({"fen": fen, "depth": depth, "nodes": nodes, "divide": divide}) + "\n")
    count += 1
out.close()
send("quit")
print("wrote", count, "positions")
