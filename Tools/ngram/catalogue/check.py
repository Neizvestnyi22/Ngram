"""Checks catalogue.json and board.json: python check.py"""
import json, re, sys

TOPICS = set('''NEWS HUMOR TECH SCIENCE GAMES MOVIES MUSIC SPORT TRAVEL FOOD ANIMALS ART CARS DIY POLITICS BUSINESS CRYPTO HEALTH FASHION
EDUCATION BOOKS PSYCHOLOGY HISTORY FAMILY NATURE ANIME STARS HOME DANCE AI BIOTECH INSPIRATION
CODE SPACE FOOTBALL FITNESS PHOTO ARCHITECTURE BEAUTY GARDEN MOTO TRANSPORT WEATHER LAW JOBS SHOPPING LANGUAGES THEATRE CARTOONS CALM FISHING
EXTREME MARKETING MYSTERY CRAFTS TALKS OTHER'''.split())
# the wider topic that a narrow one belongs to; older versions of the app know only the wide ones
WIDER = dict(CODE='TECH', SPACE='SCIENCE', FOOTBALL='SPORT', FITNESS='SPORT', PHOTO='ART', ARCHITECTURE='ART', BEAUTY='FASHION', GARDEN='NATURE', MOTO='CARS',
             JOBS='BUSINESS', LANGUAGES='EDUCATION', FISHING='NATURE', EXTREME='SPORT', MARKETING='BUSINESS', CRAFTS='DIY')
NAME = re.compile(r'[A-Za-z][A-Za-z0-9_]{3,31}')
WORD = re.compile(r'\w{2,40}')
LANGUAGE = re.compile(r'[a-z]{2,3}')
PHRASE = re.compile(r'[^\n,|]{3,40}')
ID = re.compile(r'[a-z][a-z0-9_]{1,30}')
bad = []


def once(pairs):
    names = [name for name, _ in pairs]
    for name in {n for n in names if names.count(n) > 1}:
        bad.append(f'"{name}" stands twice in one place')
    return dict(pairs)


def main():
    text = open('catalogue.json', encoding='utf-8').read()
    try:
        data = json.loads(text, object_pairs_hook=once)
    except json.JSONDecodeError as e:
        sys.exit(f'Not a correct JSON: line {e.lineno}, {e.msg}')
    if len(text.encode()) > 1_900_000:
        bad.append('The file is larger than the app reads')
    for topic, languages in data.get('tags', {}).items():
        if topic not in TOPICS:
            bad.append(f'Unknown topic {topic}')
        for language, words in languages.items():
            if not LANGUAGE.fullmatch(language):
                bad.append(f'{topic}: unknown language {language}')
            for word in words:
                if not isinstance(word, str) or not WORD.fullmatch(word):
                    bad.append(f'{topic}/{language}: {word!r} is not one word')
            if len(words) > 40:
                bad.append(f'{topic}/{language}: more than 40 words')
    seen = set()
    for channel in data.get('channels', []):
        name = channel.get('name', '')
        if not NAME.fullmatch(name):
            bad.append(f'{name!r} is not the name of a public channel')
        if name.lower() in seen:
            bad.append(f'{name} stands twice')
        seen.add(name.lower())
        topics = channel.get('topics', [])
        if not topics or set(topics) - TOPICS:
            bad.append(f'{name}: topics are {topics}')
        if not all(LANGUAGE.fullmatch(l) for l in channel.get('languages', [])):
            bad.append(f'{name}: languages are {channel["languages"]}')
        if set(channel) - {'name', 'topics', 'languages'}:
            bad.append(f'{name}: only name, topics and languages are allowed')
    for name in data.get('blocked', []):
        if not NAME.fullmatch(name):
            bad.append(f'blocked: {name!r} is not the name of a public channel')
    ids = set()
    for kind, inside, form, most in (('collections', 'channels', NAME, 60), ('packs', 'words', PHRASE, 200)):
        for one in data.get(kind, []):
            about = f'{kind}: {one.get("id")!r}'
            if not ID.fullmatch(str(one.get('id', ''))) or (kind, one['id']) in ids:
                bad.append(f'{about} must be short, in small Latin letters, and stand once')
            ids.add((kind, one.get('id')))
            title = one.get('title', {})
            if 'en' not in title or not all(LANGUAGE.fullmatch(l) and 0 < len(t) <= 60 for l, t in title.items()):
                bad.append(f'{about}: the title is needed in English, up to 60 letters')
            if not one.get(inside) or len(one[inside]) > most or not all(isinstance(w, str) and form.fullmatch(w) for w in one[inside]):
                bad.append(f'{about}: something is wrong in {inside}')
            if one.get('until') and not re.fullmatch(r'20\d\d-[01]\d-[0-3]\d', one['until']):
                bad.append(f'{about}: until is written as 2027-01-31')
    for name, value in data.get('recipe', {}).items():
        if name not in ('taste', 'fresh', 'popular', 'variety', 'explore') or not isinstance(value, (int, float)) or not .5 <= value <= 1.5:
            bad.append(f'recipe: {name} must be from 0.5 to 1.5')

    try:
        board = json.loads(open('board.json', encoding='utf-8').read(), object_pairs_hook=once)
    except json.JSONDecodeError as e:
        sys.exit(f'board.json is not a correct JSON: line {e.lineno}, {e.msg}')
    if 'memo' in board:
        bad.append('board.json: remarks of the admin must not be here')
    for place, one in [*board.get('badges', {}).items(), *board.get('kinds', {}).items()]:
        if place in board.get('badges', {}) and not re.fullmatch(r'-?\d+', place):
            bad.append(f'board.json: {place} is not a number')
        if not str(one.get('emoji', '')).isdigit() and one.get('kind') not in board.get('kinds', {}):
            bad.append(f'board.json: {place} has no emoji')
    links = [one.get(key) for one in [*board.get('badges', {}).values(), *board.get('kinds', {}).values(), *board.get('notices', []), *board.get('links', [])] for key in ('link', 'url')]
    for link in links:
        if link and not link.startswith('https://'):
            bad.append(f'board.json: {link} must begin with https://')
    if bad:
        sys.exit('\n'.join(bad))
    print(f'All right: {len(seen)} channels, {len(board.get("badges", {}))} badges')


if __name__ == '__main__':
    main()
