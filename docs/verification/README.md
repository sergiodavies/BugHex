# Verification logs

Output of `tools/compare_engines.py`, comparing BugHex's engine with Mzinga's original engine
(commit `d57e5e9`, built with the .NET 8 SDK) on 17 December 2026. Each line reports the running
totals after one game type; the last line is the summary.

| Log | Command options | What it covers |
|---|---|---|
| `random-games.log` | `--games 3 --plies 60 --depth 2 --every 5` | Random games in all 8 game types; AI at depth 2 every 5th move |
| `ai-games.log` | `--games 4 --plies 150 --depth 3 --every 1 --ai-play 0.85 --seed aigames` | Mostly AI-played games, AI at depth 3 on every move, mostly played to a win or draw |

Both runs ended in `ALL IDENTICAL`: every list of legal moves, game string and AI choice was the
same in both engines. Totals: 56 games, 187,640 legal moves, 2,171 AI decisions, 33 games
finished.
