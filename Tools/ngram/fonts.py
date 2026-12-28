"""Makes the list of fonts for the app from the public list of Google Fonts (free licences only)."""
import json, sys, urllib.request
source, target = sys.argv[1:]
raw = open(source, encoding='utf-8').read() if '://' not in source else urllib.request.urlopen(source).read().decode()
KIND = {'Sans Serif': 's', 'Serif': 'r', 'Display': 'd', 'Handwriting': 'h', 'Monospace': 'm'}
SCRIPT = {'cyrillic': 'c', 'greek': 'g', 'vietnamese': 'v', 'arabic': 'a', 'hebrew': 'i', 'devanagari': 'n', 'japanese': 'j', 'korean': 'k', 'chinese-simplified': 'z', 'thai': 't'}
# barcodes, blocks instead of letters, letters with lines to write on
ODD = ('Flow ', 'Redacted', 'Material ', 'Yarndings', 'Noto Color', 'Noto Emoji', 'Noto Znamenny', 'Noto Music', 'Noto Sans Symbols', 'Noto Sans Math')
out = []
for f in sorted(json.loads(raw)['familyMetadataList'], key=lambda f: f['popularity']):
    name, scripts, upright = f['family'], set(f['subsets']), [w for w in f['fonts'] if w[-1] != 'i']
    if not f['isOpenSource'] or not scripts & {'latin', 'cyrillic'} or not upright or 'Symbols' in f['classifications'] or f['colorCapabilities']:
        continue
    if name.startswith(ODD) or name.endswith(' Guides') or 'Barcode' in name or f['isNoto'] and f['primaryScript'] and not scripts & set(SCRIPT):
        continue
    near = lambda to: min(upright, key=lambda w: abs(int(w) - to))
    base = near(400)
    bold = near(700) if int(near(700)) >= 600 and near(700) != base else ''
    medium = '500' if '500' in upright and base != '500' else ''
    out.append('|'.join([name, KIND[f['category']] + ''.join(v for k, v in SCRIPT.items() if k in scripts), base, medium, bold, 'i' if base + 'i' in f['fonts'] else '']))
open(target, 'w', encoding='utf-8', newline='\n').write('\n'.join(out) + '\n')
print(len(out), 'fonts,', sum('c' in l.split('|')[1] for l in out), 'with Cyrillic')
