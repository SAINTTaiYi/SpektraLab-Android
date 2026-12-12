#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Summarise real (not harness) export records; do not silently count missing/failed samples."""
import json,sys
from pathlib import Path
p=Path(sys.argv[1]) if len(sys.argv)>1 else Path('/sdcard/Android/media/app.spektralab.perf50/export-times.jsonl')
if not p.is_file():print('NO RECORDS: install/run the private test first, or provide its JSONL path.');sys.exit(2)
seen=set();good=0
for line_no,line in enumerate(p.read_text().splitlines(),1):
 try:
  j=json.loads(line); key=(j['process'],j['sequence'],j['tap_elapsed_ns']);assert key not in seen;seen.add(key);name=f"{j['engine']} pid {key[0]} run {key[1]}";ks=('jpeg_closed_ms','store_start_ms','row_inserted_ms','stream_closed_ms','row_published_ms','provider_readable_ms');ts=[j.get(k,-1) for k in ks];ok=(not j.get('error') and not j.get('probe_error') and j.get('test_shape') is True and j.get('row_matches_temp') is True and j.get('collection')=='Images' and ts[0]>=0 and ts==sorted(ts) and j.get('tier')=='full');good+=ok
  print(f"{name}: {'VALID' if ok else 'NOT SCORED'}, {j.get('stock','?')}/{j.get('medium','?')}, tier={j.get('tier')}, route={j.get('route','?')}, {j.get('output_w','?')}x{j.get('output_h','?')}; tap→JPEG={ts[0]:.1f}ms, tap→publish={ts[-2]:.1f}ms, tap→readable={ts[-1]:.1f}ms, byte match={j.get('row_matches_temp','?')}")
 except (KeyError,TypeError,ValueError,AssertionError) as e:print(f'line {line_no}: NOT SCORED ({type(e).__name__})')
print('Eligible full-frame rows:',good,'; order within one process/engine and confirm unchanged settings before identifying a repeat.')
