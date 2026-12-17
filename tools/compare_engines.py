#!/usr/bin/env python3
"""Differential test: drive Mzinga's engine and the Kotlin port with identical UHP sessions
and require byte-identical output.

For each game type, plays seeded random games. At every position it compares:
  - the full `validmoves` list (same moves, same order),
  - the game string after each `play`, `pass` and `undo`,
  - and every few plies `bestmove depth N` (same AI choice).

Usage: compare_engines.py MZINGA_CMD KOTLIN_CMD [--games N] [--plies N] [--depth N] [--every N] [--types ...]
Each engine runs in its own process per game type (Mzinga's GetMetricWeights changes the Base
weights in place after an expansion game, so mixing game types in one process would differ).
"""
import argparse
import random
import shlex
import subprocess
import sys
import time


class Engine:
    def __init__(self, cmd):
        self.p = subprocess.Popen(shlex.split(cmd), stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                  stderr=subprocess.DEVNULL, text=True, bufsize=1)
        self.read_until_ok()  # banner printed on startup

    def read_until_ok(self):
        lines = []
        while True:
            line = self.p.stdout.readline()
            if line == "":
                raise RuntimeError("engine exited")
            line = line.rstrip("\r\n")
            if line == "ok":
                return lines
            lines.append(line)

    def cmd(self, c):
        self.p.stdin.write(c + "\n")
        self.p.stdin.flush()
        return self.read_until_ok()

    def close(self):
        try:
            self.p.stdin.write("exit\n")
            self.p.stdin.flush()
        except Exception:
            pass
        try:
            self.p.wait(timeout=5)
        except Exception:
            self.p.kill()


class Mismatch(Exception):
    pass


def both(ref, port, c, log):
    a = ref.cmd(c)
    b = port.cmd(c)
    if a != b:
        raise Mismatch(f"command {c!r}\n  Mzinga: {a}\n  port:   {b}\n  session so far:\n    " + "\n    ".join(log))
    log.append(c)
    return a


def run_game_type(gt, args, stats):
    ref = Engine(args.mzinga)
    port = Engine(args.kotlin)
    for c in ("options set PonderDuringIdle Disabled", "options set MaxHelperThreads None"):
        ref.cmd(c)
        port.cmd(c)
    try:
        for g in range(args.games):
            rnd = random.Random(f"{args.seed}-{gt}-{g}")
            log = []
            both(ref, port, f"newgame {gt}", log)
            for ply in range(args.plies):
                out = both(ref, port, "validmoves", log)
                stats["positions"] += 1
                if out and out[0].startswith("err"):
                    break  # game over
                moves = out[0].split(";")
                stats["moves_compared"] += len(moves)

                move = rnd.choice(moves)
                if args.depth > 0 and ply % args.every == args.every - 1:
                    best = both(ref, port, f"bestmove depth {args.depth}", log)
                    stats["bestmoves"] += 1
                    if rnd.random() < args.ai_play:
                        move = best[0]
                res = both(ref, port, "pass" if move == "pass" else f"play {move}", log)
                if ";BlackWins;" in res[0] or ";WhiteWins;" in res[0] or ";Draw;" in res[0]:
                    stats["finished_games"] += 1
                    break
                # Occasionally undo and replay to exercise undo
                if rnd.random() < 0.05 and ply > 2:
                    both(ref, port, "undo 2", log)
                    stats["undos"] += 1
            stats["games"] += 1
    finally:
        ref.close()
        port.close()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("mzinga")
    ap.add_argument("kotlin")
    ap.add_argument("--games", type=int, default=5)
    ap.add_argument("--plies", type=int, default=80)
    ap.add_argument("--depth", type=int, default=2)
    ap.add_argument("--every", type=int, default=7)
    ap.add_argument("--seed", default="bughex")
    ap.add_argument("--ai-play", type=float, default=0.0, help="fraction of AI-chosen moves that are played")
    ap.add_argument("--types", nargs="*", default=["Base", "Base+M", "Base+L", "Base+P", "Base+ML", "Base+MP", "Base+LP", "Base+MLP"])
    args = ap.parse_args()

    stats = dict(games=0, positions=0, moves_compared=0, bestmoves=0, undos=0, finished_games=0)
    t0 = time.time()
    try:
        for gt in args.types:
            run_game_type(gt, args, stats)
            print(f"{gt}: OK  ({stats})", flush=True)
    except Mismatch as e:
        print("MISMATCH:", e)
        sys.exit(1)
    print(f"ALL IDENTICAL in {time.time() - t0:.0f}s: {stats}")


if __name__ == "__main__":
    main()
