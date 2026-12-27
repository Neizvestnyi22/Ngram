"""Merges the newest code of Telegram for Android or of exteraGram into Ngram, new features included.

    python Tools/ngram/upstream.py telegram|exteragram [--new <commit>]

Tools/ngram/upstream.txt keeps the commits that were merged last. The published history of Ngram has no commits of the others,
so the three trees (last merged, ours, newest) are merged as if they had a common history. The result is left in the working
tree and, without conflicts, committed. Writes state, version, conflicts and news for GitHub Actions.

State: none - nothing new, clean - merged, conflict - somebody has to look at the listed files.
"""
import os, re, subprocess, sys

SOURCES = {
    'telegram': ('Telegram', 'https://github.com/DrKLO/Telegram.git', 'refs/heads/master'),
    'exteragram': ('exteraGram', 'https://github.com/exteraSquad/exteraGram.git', 'refs/heads/main'),
}
KEPT = 'Tools/ngram/upstream.txt'
# these are Ngram's own whatever the others do with them
OURS = ['gradle.properties', 'README.md', 'README.en.md', '.gitignore', 'Dockerfile', 'settings.gradle', 'TMessagesProj/google-services.json']


def git(*args, check=True):
    done = subprocess.run(['git', *args], capture_output=True, text=True, encoding='utf-8', errors='replace')
    if check and done.returncode:
        sys.exit(f'git {args[0]}: {done.stderr.strip()[-800:]}')
    return done.stdout.strip()


def tell(**values):
    for name, value in values.items():
        print(f'{name}: {value}')
    if 'GITHUB_OUTPUT' in os.environ:
        with open(os.environ['GITHUB_OUTPUT'], 'a', encoding='utf-8') as out:
            for name, value in values.items():
                out.write(f'{name}<<END_OF_VALUE\n{value}\nEND_OF_VALUE\n')


def have(commit):
    return subprocess.run(['git', 'cat-file', '-e', commit + '^{commit}'], capture_output=True).returncode == 0


def number(text, name):
    return int(re.search(rf'^{name}=(\d+)', text, re.M).group(1))


def parts_of(version):
    return [int(part) for part in version.split('.')]


def news(old, new):
    """The texts that the new version brings: they tell best what is new in it."""
    lines = []
    for folder in ('TMessagesProj/src/main/res/values', 'TMessagesProj/src/main/res/values-en'):
        for line in git('diff', '-U0', old, new, '--', folder).splitlines():
            found = re.fullmatch(r'\+\s*<string name="\w+">(.*)</string>', line)
            if found and len(found.group(1)) > 3:
                lines.append('- ' + re.sub(r'[`@<>\[\]]', '', found.group(1))[:160])
    return '\n'.join(lines[:80])


TEXT = re.compile(r'^[ \t]*<string name="(\w+)"[^>]*>.*?</string>[ \t]*\n', re.M | re.S)


def texts(old, ours, new):
    """Both sides write their new texts at the end of the same file, so these are merged by name."""
    before, after = ({m.group(1): m.group(0) for m in TEXT.finditer(text)} for text in (old, new))
    mine = {m.group(1) for m in TEXT.finditer(ours)}

    def pick(found):
        name, line = found.group(1), found.group(0)
        # what only they have changed is theirs, what they have removed may still be used by Ngram
        return after[name] if name in after and before.get(name, '').strip() == line.strip() else line
    merged = TEXT.sub(pick, ours)
    added = ''.join(line for name, line in after.items() if name not in mine and name not in before)
    at = merged.rindex('</resources>')
    return merged[:at] + added + merged[at:]


def main():
    if len(sys.argv) < 2 or sys.argv[1] not in SOURCES:
        sys.exit('Which one: ' + ' or '.join(SOURCES))
    key = sys.argv[1]
    title_of, source, ref = SOURCES[key]
    kept = [line.split() for line in open(KEPT, encoding='utf-8') if line.strip()]
    old = next(line[1] for line in kept if line[0] == key)
    new = sys.argv[sys.argv.index('--new') + 1] if '--new' in sys.argv else git('ls-remote', source, ref).split()[0]
    if not re.fullmatch(r'[0-9a-f]{40}', new):
        sys.exit('No commit of ' + title_of)
    if new == old:
        return tell(state='none')
    if git('status', '--porcelain', '--untracked-files=no'):
        sys.exit('The working tree has changes')
    for commit in (old, new):
        if not have(commit):
            git('fetch', '--depth', '1', source, commit)

    # the commits are called "update to 13.4.6 (7421)" and "release exteraGram 13.2.2 source"
    title = git('show', '-s', '--format=%s', new)
    found = re.search(r'\d+\.\d+(\.\d+)?', title)
    version = found.group(0) if found else new[:8]

    head = git('rev-parse', 'HEAD')
    base = git('commit-tree', old + '^{tree}', '-m', 'last merged')
    ours = git('commit-tree', head + '^{tree}', '-p', base, '-m', 'ours')
    theirs = git('commit-tree', new + '^{tree}', '-p', base, '-m', 'theirs')
    branch = git('rev-parse', '--abbrev-ref', 'HEAD')
    git('checkout', '-q', '--detach', ours)
    git('-c', 'merge.renames=true', '-c', 'merge.renameLimit=20000', 'merge', '--no-commit', '--no-ff', theirs, check=False)
    for path in OURS:
        if git('ls-tree', head, '--', path):
            git('checkout', head, '--', path)
        elif os.path.exists(path):
            git('rm', '-q', '-f', '--', path)
    left = sorted(set(git('diff', '--name-only', '--diff-filter=U').splitlines()))
    for path in [path for path in left if re.fullmatch(r'.*/res/values[\w-]*/strings\.xml', path)]:
        versions = [git('show', commit + ':' + path, check=False) + '\n' for commit in (old, head, new)]
        if all('</resources>' in version for version in versions):
            os.makedirs(os.path.dirname(path), exist_ok=True)
            with open(path, 'w', encoding='utf-8', newline='\n') as out:
                out.write(texts(*versions))
            git('add', '--sparse', '--', path)
            left.remove(path)
    if left:
        git('merge', '--abort', check=False)
        git('reset', '-q', '--hard', head)
        git('checkout', '-q', branch if branch != 'HEAD' else head)
        return tell(state='conflict', version=version, commit=new, conflicts='\n'.join(left), news=news(old, new))

    # a newer number, so that phones see the update
    text = open('gradle.properties', encoding='utf-8').read()
    code = max(number(text, 'APP_VERSION_CODE'), number(git('show', new + ':gradle.properties'), 'APP_VERSION_CODE')) + 1
    text = re.sub(r'^APP_VERSION_CODE=\d+', f'APP_VERSION_CODE={code}', text, flags=re.M)
    name = re.search(r'^APP_VERSION_NAME=(\S+)', git('show', new + ':gradle.properties'), re.M)
    now = re.search(r'^APP_VERSION_NAME=([\d.]+)', text, re.M)
    if name and now and re.fullmatch(r'[\d.]+', name.group(1)) and parts_of(name.group(1)) > parts_of(now.group(1)):
        text = re.sub(r'^APP_VERSION_NAME=\S+', 'APP_VERSION_NAME=' + name.group(1), text, flags=re.M)
    parts = re.search(r'^NGRAM_VERSION=([\d.]+)', text, re.M).group(1).split('.')
    parts = (parts + ['0', '0'])[:3]
    parts[2] = str(int(parts[2]) + 1)
    text = re.sub(r'^NGRAM_VERSION=[\d.]+', 'NGRAM_VERSION=' + '.'.join(parts), text, flags=re.M)
    open('gradle.properties', 'w', encoding='utf-8', newline='\n').write(text)
    open(KEPT, 'w', encoding='utf-8', newline='\n').writelines(' '.join([key, new, version] if line[0] == key else line) + '\n' for line in kept)
    git('add', '-A')
    tree = git('write-tree')
    done = git('commit-tree', tree, '-p', head, '-m', f'{title_of} {version}')
    git('reset', '-q', '--hard', done)
    if branch != 'HEAD':
        git('branch', '-f', branch, done)
        git('checkout', '-q', branch)
    tell(state='clean', version=version, commit=new, ngram='.'.join(parts), news=news(old, new))


main()
