"""Prepare a blind listening test: copies the same phrases from several voices under random names.

    python3 blind_test.py OUT_DIR out/piper-siwis-medium out/kokoro-fp32-siwis ... [--phrases s05,h03,e02]

Writes OUT_DIR/NNN.wav and OUT_DIR/answers.csv (keep it hidden from the listener) and
OUT_DIR/sheet.csv to fill in: naturalness 1-5, names understood (yes/no), comment.
"""
import argparse, csv, os, random, shutil

p = argparse.ArgumentParser()
p.add_argument('out'); p.add_argument('voices', nargs='+')
p.add_argument('--phrases', default='p03,s01,s05,s09,h01,h03,h08,h10,e01,e02')
p.add_argument('--seed', type=int, default=None)
a = p.parse_args()
rng = random.Random(a.seed)
items = [(v, ph) for v in a.voices for ph in a.phrases.split(',') if os.path.exists(f'{v}/{ph}.wav')]
rng.shuffle(items)
os.makedirs(a.out, exist_ok=True)
with open(f'{a.out}/answers.csv', 'w', newline='') as ans, open(f'{a.out}/sheet.csv', 'w', newline='') as sheet:
    wa, ws = csv.writer(ans), csv.writer(sheet)
    wa.writerow(['clip', 'voice', 'phrase']); ws.writerow(['clip', 'naturalness_1_5', 'names_understood', 'comment'])
    for i, (v, ph) in enumerate(items, 1):
        shutil.copy(f'{v}/{ph}.wav', f'{a.out}/{i:03d}.wav')
        wa.writerow([f'{i:03d}', os.path.basename(v.rstrip('/')), ph]); ws.writerow([f'{i:03d}', '', '', ''])
print(len(items), 'clips in', a.out)
