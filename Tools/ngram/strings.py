import os
"""Writes ngram.xml from strings.txt (name|en|ru|uk) and, for the other languages, from lang/. Usage: python Tools/ngram/strings.py   (from the repository root)"""
import sys
sys.stdout.reconfigure(encoding='utf-8')
rows=[l.rstrip('\n').split('|') for l in open('Tools/ngram/strings.txt',encoding='utf-8') if l.strip() and not l.startswith('#')]
names=set()
for r in rows:
    assert len(r)==4,r
    assert r[0] not in names,r[0]; names.add(r[0])
def esc(s): return s.replace('&','&amp;').replace('<','&lt;').replace("'","\\'")
for i,d in ((1,'values'),(2,'values-ru'),(3,'values-uk')):
    with open(f'TMessagesProj/src/main/res/{d}/ngram.xml','w',encoding='utf-8',newline='\n') as f:
        f.write('<?xml version="1.0" encoding="utf-8"?>\n<!-- Ngram for Android strings, GNU GPL v. 3 or later -->\n<resources>\n')
        for r in rows: f.write(f'    <string name="{r[0]}">{esc(r[i])}</string>\n')
        f.write('</resources>\n')
print(len(rows),'strings')

# The other languages: Tools/ngram/lang/<folder>.txt, "key|text". What is not translated is shown in English.
known = {r[0] for r in rows}
for name in sorted(os.listdir('Tools/ngram/lang')):
    texts = dict(l.rstrip('\n').split('|', 1) for l in open('Tools/ngram/lang/' + name, encoding='utf-8') if l.strip())
    folder = 'TMessagesProj/src/main/res/values-' + name[:-4]
    os.makedirs(folder, exist_ok=True)
    with open(folder + '/ngram.xml', 'w', encoding='utf-8', newline='\n') as f:
        f.write('<?xml version="1.0" encoding="utf-8"?>\n<!-- Ngram for Android strings, GNU GPL v. 3 or later -->\n<resources>\n')
        for r in rows:
            if r[0] in texts: f.write(f'    <string name="{r[0]}">{esc(texts[r[0]])}</string>\n')
        f.write('</resources>\n')
    left = [r[0] for r in rows if r[0] not in texts]
    if left or set(texts) - known: print(name, 'not translated:', len(left), 'unknown:', sorted(set(texts) - known)[:5])
