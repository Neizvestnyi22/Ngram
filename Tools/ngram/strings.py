"""Writes ngram.xml in three languages from strings.txt (name|en|ru|uk). Usage: python Tools/ngram/strings.py   (from the repository root)"""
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
