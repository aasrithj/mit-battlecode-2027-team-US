#!/usr/bin/env python3
"""Show what happened in a replay: both teams every 100 rounds, and how our rats died.

    python tools/replay_report.py matches/some-replay.bc26 A

The last letter is the side we played. Needs the same things as run_all.py.
"""
import subprocess
import sys

from run_all import ROOT, find_engine, find_java

if len(sys.argv) != 3 or sys.argv[2].upper() not in ("A", "B"):
    sys.exit(__doc__)
sys.exit(subprocess.run([find_java("java"), "-cp", str(find_engine()), str(ROOT / "tools" / "ReplayReport.java"),
                         sys.argv[1], sys.argv[2]]).returncode)
