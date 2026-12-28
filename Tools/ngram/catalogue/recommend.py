"""Makes feed.json out of the channels that people have recommended themselves: python recommend.py issues.json owner

issues.json is what GitHub answers about the Issues of the project. A recommendation is an Issue whose title begins with
[feed]; the app fills it in and the person sends it. No names of people get into feed.json.
decisions.json holds what the author has accepted and refused in the app. What nobody has decided about yet waits in feed.json
under "waiting", and the app shows it to the author.
"""
import json, re, sys, time
from calendar import timegm
from collections import Counter, defaultdict

from check import LANGUAGE, NAME, TOPICS, WIDER

MOST_CHANNELS = 60      # in one recommendation
MOST_OF_ONE = 200       # from one person
MOST_TOPICS = 5
RANKS = (1, .7, .5, .4, .3)     # what a topic is worth that a person has named first, second and so on
NEW = 14                # days
MOST_NEAR = 12
MOST_WAITING = 300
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
        found.setdefault(m[2].lower(), (m[1] == '+', m[2], [w for w in words if w in TOPICS][:MOST_TOPICS], [w for w in words if LANGUAGE.fullmatch(w)][:3]))
    return found


def votes(issues):
    """What every person has said about each channel in their open recommendations, the newest word counts: {who: {name: vote}}"""
    found = defaultdict(list)
    for issue in issues:
        who = (issue.get('user') or {}).get('login')
        if not who or (issue.get('user') or {}).get('type') == 'Bot' or 'pull_request' in issue or issue.get('state') != 'open' or not issue.get('title', '').lower().startswith('[feed]'):
            continue
        found[who].append((issue.get('created_at', ''), issue.get('body')))
    out = {}
    for who, all in found.items():
        said = {}
        for at, body in sorted(all, key=lambda one: one[0], reverse=True)[:50]:
            for key, vote in read(body).items():
                if len(said) < MOST_OF_ONE:
                    said.setdefault(key, (*vote, day(at)))
        if said:
            out[who] = said
    return out


def day(at):
    """Of a time as GitHub writes it, counted from 1970; 0 when it is not one."""
    try:
        return timegm(time.strptime(at[:10], '%Y-%m-%d')) // 86400
    except ValueError:
        return 0


def shares(named):
    """The topics of a channel with their shares in percent, the main one first. A narrow topic brings its wide one for older apps."""
    if not named:
        return {}
    top = max(named.values())
    kept = dict(sorted(((t, n) for t, n in named.items() if n >= .25 * top), key=lambda one: (-one[1], one[0]))[:MOST_TOPICS])
    # something is always better than anything else
    if len(kept) > 1:
        kept.pop('OTHER', None)
    whole = sum(kept.values())
    out = {t: max(1, round(100 * n / whole)) for t, n in kept.items()}
    for t in list(out):
        if WIDER.get(t):
            out.setdefault(WIDER[t], 0)
    return out


def decided(decisions):
    """(accepted: {name: channel}, topics put right: {name: topics}, blocked, refused, auto) out of decisions.json"""
    accepted, right, refused = {}, {}, set()
    if not isinstance(decisions, dict):
        decisions = {}
    channels = decisions.get('channels')
    for key, one in (channels.items() if isinstance(channels, dict) else ()):
        if not isinstance(one, dict) or not isinstance(one.get('name'), str) or not NAME.fullmatch(one['name']) or one['name'].lower() != key:
            continue
        about = [t for t in str(one.get('topics', '')).split() if t in TOPICS][:MOST_TOPICS]
        if not about:
            continue
        right[key] = about
        if one.get('listed', True):
            accepted[key] = {'name': one['name'], 'topics': about, 'languages': [l for l in str(one.get('languages', '')).split() if LANGUAGE.fullmatch(l)][:3]}
    settled = decisions.get('settled')
    for key in settled if isinstance(settled, dict) else ():
        if key[:1] == '+' and key[1:] not in accepted:
            refused.add(key[1:])
    blocked = decisions.get('blocked')
    blocked = {name.lower() for name in blocked if isinstance(name, str)} if isinstance(blocked, list) else set()
    return accepted, right, blocked, refused, decisions.get('auto', False) is True


def make(catalogue, people, owner, before, now, decisions=None):
    accepted, right, banned, refused, auto = decided(decisions)
    listed = {**{c['name'].lower(): c for c in catalogue.get('channels', [])}, **accepted}
    blocked = {name.lower() for name in catalogue.get('blocked', [])} | banned
    up, down, names, lately = Counter(), Counter(), {}, Counter()
    topics, languages = defaultdict(Counter), defaultdict(Counter)
    likes = {}
    for who, found in people.items():
        mine = set()
        for key, (liked, name, about, spoken, at) in found.items():
            if key in blocked:
                continue
            (up if liked else down)[key] += 1
            names.setdefault(key, name)
            if liked:
                mine.add(key)
                # everybody has one voice, however many topics they name
                whole = sum(RANKS[:len(about)])
                for topic, rank in zip(about, RANKS):
                    topics[key][topic] += rank / whole
                lately[key] += now - at < NEW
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
    out, waiting = [], []
    for key in sorted(set(listed) | set(up)):
        one = listed.get(key)
        if key in blocked or not one and key in refused or down[key] > up[key] + (2 if one else 0):
            continue
        # one stranger is not enough to put a channel into the feed of everybody: the author decides
        if not one and not (key in trusted or auto and up[key] >= 2):
            about = [t for t, _ in topics[key].most_common(MOST_TOPICS)]
            if about:
                waiting.append({'name': names[key], 'topics': about, 'languages': [l for l, _ in languages[key].most_common(2)], 'people': up[key]})
            continue
        named = Counter(topics[key])
        if one:
            # the list is made by hand: its word is that of two people
            whole = sum(RANKS[:len(one['topics'])])
            for topic, rank in zip(one['topics'], RANKS):
                named[topic] += 2 * rank / whole
        # the author has said it: that is not outvoted
        about = shares(Counter({t: r for t, r in zip(right[key], RANKS)}) if key in right else named)
        if not about:
            continue
        spoken = one.get('languages', []) if one else [l for l, _ in languages[key].most_common(2)]
        # the ones put on the list by hand begin as if two people had liked them
        plus = up[key] + (2 if one else 0)
        out.append({'name': one['name'] if one else names[key], 'topics': list(about), 'shares': list(about.values()), 'languages': spoken,
                    'score': round((plus + 1) / (plus + down[key] + 2), 3), 'since': before.get(key, now)})
        # two people at least, as everywhere: what one person has done lately is nobody's business
        if lately[key] >= 2:
            out[-1]['hot'] = round(lately[key] / (lately[key] + 3), 2)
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
    made = {'v': 1, 'people': len(likes), 'channels': sorted(out, key=lambda c: (-c['score'], c['name'].lower()))}
    if waiting:
        made['waiting'] = sorted(waiting, key=lambda c: (-c['people'], c['name'].lower()))[:MOST_WAITING]
    return made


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
    try:
        decisions = json.load(open('decisions.json', encoding='utf-8'))
    except (OSError, ValueError):
        decisions = {}
    made = make(catalogue, votes(issues), sys.argv[2], before, int(time.time()) // 86400, decisions)
    text = json.dumps(made, ensure_ascii=False, separators=(',', ':')).replace('{"name"', '\n{"name"') + '\n'
    while len(text.encode()) > MOST_BYTES:
        made['channels'] = made['channels'][:len(made['channels']) * 9 // 10]
        text = json.dumps(made, ensure_ascii=False, separators=(',', ':')).replace('{"name"', '\n{"name"') + '\n'
    open('feed.json', 'w', encoding='utf-8', newline='\n').write(text)
    print(f'{len(made["channels"])} channels, {made["people"]} people')
