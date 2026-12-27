"""Makes feed.json out of the channels that people have recommended themselves: python recommend.py issues.json owner

issues.json is what GitHub answers about the Issues of the project. A recommendation is an Issue whose title begins with
[feed]; the app fills it in and the person sends it. Nothing is taken from Telegram, and no names of people get into feed.json.
"""
import json, re, sys, time
from collections import Counter, defaultdict

from check import LANGUAGE, NAME, TOPICS

MOST_CHANNELS = 60      # from one person
MOST_NEAR = 12
MOST_BYTES = 1_900_000
LINE = re.compile(r'\s*([+-])\s+@?(\S+)((?:\s+\S+)*)\s*')


def read(body):
    """{name in small letters: (liked, name, topics, languages)}"""
    found = {}
    for line in (body or '').splitlines()[:400]:
        m = LINE.fullmatch(line)
        if not m or not NAME.fullmatch(m[2]) or len(found) >= MOST_CHANNELS:
            continue
        words = m[3].split()
        found.setdefault(m[2].lower(), (m[1] == '+', m[2], [w for w in words if w in TOPICS][:3], [w for w in words if LANGUAGE.fullmatch(w)][:3]))
    return found


def votes(issues):
    """The newest open recommendation of every person: {who: {name: vote}}"""
    newest = {}
    for issue in issues:
        who = (issue.get('user') or {}).get('login')
        if not who or (issue.get('user') or {}).get('type') == 'Bot' or 'pull_request' in issue or issue.get('state') != 'open' or not issue.get('title', '').lower().startswith('[feed]'):
            continue
        at = issue.get('created_at', '')
        if who not in newest or at > newest[who][0]:
            newest[who] = (at, read(issue.get('body')))
    return {who: found for who, (_, found) in newest.items() if found}


def make(catalogue, people, owner, before, now):
    listed = {c['name'].lower(): c for c in catalogue.get('channels', [])}
    blocked = {name.lower() for name in catalogue.get('blocked', [])}
    up, down, names = Counter(), Counter(), {}
    topics, languages = defaultdict(Counter), defaultdict(Counter)
    likes = {}
    for who, found in people.items():
        mine = set()
        for key, (liked, name, about, spoken) in found.items():
            if key in blocked:
                continue
            (up if liked else down)[key] += 1
            names.setdefault(key, name)
            if liked:
                mine.add(key)
                topics[key].update(about)
                languages[key].update(spoken)
        likes[who] = mine
    trusted = set().union(*(mine for who, mine in likes.items() if who.lower() == owner.lower()), set())
    together = defaultdict(Counter)
    for mine in likes.values():
        # somebody who recommends everything says little about what goes together
        weight = 1 / max(1, len(mine)) ** .5
        for a in mine:
            for b in mine:
                if a != b:
                    together[a][b] += weight
    out = []
    for key in sorted(set(listed) | set(up)):
        if key in blocked:
            continue
        one = listed.get(key)
        # one stranger is not enough to put a channel into the feed of everybody
        if not one and not (key in trusted or up[key] >= 2) or down[key] > up[key] + (2 if one else 0):
            continue
        about = one['topics'] if one else [t for t, n in topics[key].most_common(3) if n * 2 >= topics[key].most_common(1)[0][1]]
        if not about:
            continue
        spoken = one.get('languages', []) if one else [l for l, _ in languages[key].most_common(2)]
        # the ones put on the list by hand begin as if two people had liked them
        plus = up[key] + (2 if one else 0)
        out.append({'name': one['name'] if one else names[key], 'topics': about, 'languages': spoken,
                    'score': round((plus + 1) / (plus + down[key] + 2), 3), 'since': before.get(key, now)})
    shown = {c['name'].lower() for c in out}
    for c in out:
        key = c['name'].lower()
        near = []
        for other, weight in together[key].items():
            both = sum(1 for mine in likes.values() if key in mine and other in mine)
            # two people at least, or it would tell what one person watches
            if other in shown and both >= 2:
                near.append((round(both / (up[key] * up[other]) ** .5 * both / (both + 1) * (weight / both) ** .25, 3), other))
        near = sorted(near, key=lambda n: (-n[0], n[1]))[:MOST_NEAR]
        if near:
            c['near'] = {name: value for value, name in near if value > .05}
    return {'v': 1, 'people': len(likes), 'channels': sorted(out, key=lambda c: (-c['score'], c['name'].lower()))}


if __name__ == '__main__':
    issues = json.load(open(sys.argv[1], encoding='utf-8'))
    if issues and isinstance(issues[0], list):
        issues = [one for page in issues for one in page]
    catalogue = json.load(open('catalogue.json', encoding='utf-8'))
    try:
        old = json.load(open('feed.json', encoding='utf-8'))
        before = {c['name'].lower(): c['since'] for c in old.get('channels', [])}
    except (OSError, ValueError, KeyError, TypeError):
        before = {}
    made = make(catalogue, votes(issues), sys.argv[2], before, int(time.time()) // 86400)
    text = json.dumps(made, ensure_ascii=False, separators=(',', ':')).replace('{"name"', '\n{"name"') + '\n'
    while len(text.encode()) > MOST_BYTES:
        made['channels'] = made['channels'][:len(made['channels']) * 9 // 10]
        text = json.dumps(made, ensure_ascii=False, separators=(',', ':')).replace('{"name"', '\n{"name"') + '\n'
    open('feed.json', 'w', encoding='utf-8', newline='\n').write(text)
    print(f'{len(made["channels"])} channels, {made["people"]} people')
