"""Tests on several machines (GitHub Actions): shares the classes out, runs one share, puts the results together, compares two runs.
Runs on Linux and Windows and needs only Python. How it works: vault/Tools/Tests on GitHub.md

  python tools/testq/shards.py run --task testAll --shard 1 --of 5          # one machine's share, with plain Gradle
  python tools/testq/shards.py merge --task testAll --of 5 --shards <dir>   # one result out of all shares
  python tools/testq/shards.py times                                      # the last run's times, for sharing out the next one
  python tools/testq/shards.py compare [<local dir>] [<github dir>]         # by test name; exit code 1 when they differ
"""
import argparse, collections, json, os, re, shutil, subprocess, sys, time
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
TASKS = {'testAll': set(), 'test': {'slow'}}   # what the task leaves out, as in build.gradle
MOST = 20                   # machines
UNKNOWN_SEC = 30            # a class nobody has timed yet
NAMES = re.compile(r'[A-Za-z_][\w.]*')
CLASSES = os.path.join('build', 'classes', 'java', 'test')
J = 'org/junit/jupiter/'
TESTS = {f'L{J}{n};' for n in ('api/Test', 'api/RepeatedTest', 'api/TestFactory', 'api/TestTemplate', 'params/ParameterizedTest')}


# ---------------------------------------------------------------- which classes have tests
class Reader:
    def __init__(self, data): self.d, self.i = data, 0
    def u(self, n): v = int.from_bytes(self.d[self.i:self.i + n], 'big'); self.i += n; return v


def constants(r):
    """The constant pool: texts, and for a class the number of its name."""
    pool, i, n = {}, 1, r.u(2)
    while i < n:
        t = r.u(1)
        if t == 1: k = r.u(2); pool[i] = r.d[r.i:r.i + k].decode('utf-8', 'replace'); r.i += k
        elif t == 7: pool[i] = r.u(2)
        elif t in (8, 16, 19, 20): r.i += 2
        elif t == 15: r.i += 3
        elif t in (3, 4, 9, 10, 11, 12, 17, 18): r.i += 4
        elif t in (5, 6): r.i += 8; i += 1
        else: raise ValueError(f'unknown constant {t}')
        i += 1
    return pool


def annotation(r, pool):
    """(type, tag names in it)"""
    kind, tags = pool[r.u(2)], []
    def value(name):
        t = chr(r.u(1))
        if t == '@':
            k, inner = annotation(r, pool); tags.extend(inner)
        elif t == '[':
            for _ in range(r.u(2)): value(name)
        elif t == 'e': r.i += 4
        else:
            v = pool.get(r.u(2))
            if t == 's' and name == 'value' and kind == f'L{J}api/Tag;': tags.append(v)
    for _ in range(r.u(2)): value(pool[r.u(2)])
    return kind, tags


def annotations(r, pool):
    kinds, tags = set(), set()
    for _ in range(r.u(2)):
        name, size = pool[r.u(2)], r.u(4); end = r.i + size
        if name == 'RuntimeVisibleAnnotations':
            for _ in range(r.u(2)):
                k, t = annotation(r, pool); kinds.add(k); tags.update(t)
        r.i = end
    return kinds, tags


def read_class(data):
    r = Reader(data)
    if r.u(4) != 0xCAFEBABE: raise ValueError('not a class file')
    r.i += 4; pool = constants(r); access = r.u(2); name = lambda i: pool[pool[i]] if i else None
    c = {'name': name(r.u(2)), 'abstract': bool(access & 0x600), 'parents': [name(r.u(2))]}
    c['parents'] += [name(r.u(2)) for _ in range(r.u(2))]
    for _ in range(r.u(2)): r.i += 6; annotations(r, pool)
    c['methods'] = {}
    for _ in range(r.u(2)):
        r.i += 2; key = pool[r.u(2)] + pool[r.u(2)]; kinds, tags = annotations(r, pool)
        c['methods'][key] = (bool(kinds & TESTS), tags)
    kinds, c['tags'] = annotations(r, pool); c['nested'] = f'L{J}api/Nested;' in kinds
    return c


def test_classes(folder, without=()):
    """Top classes that have at least one test without these tags, from the compiled classes. @Nested tests belong to their outer class."""
    found = {}
    for d, _, files in os.walk(folder):
        for f in files:
            if f.endswith('.class'):
                with open(os.path.join(d, f), 'rb') as x: c = read_class(x.read())
                found[c['name']] = c
    def tags(n): return set() if n not in found else found[n]['tags'].union(*map(tags, found[n]['parents']))
    def methods(n):
        if n not in found: return {}
        m = {}
        for p in reversed(found[n]['parents']): m.update(methods(p))
        return {**m, **found[n]['methods']}
    out = set()
    for n, c in found.items():
        outer = n
        if c['abstract'] or '$' in n and not c['nested']: continue
        own = tags(n)
        while '$' in outer: outer = outer.rsplit('$', 1)[0]; own = own | tags(outer)
        if any(test and not (own | t) & set(without) for test, t in methods(n).values()): out.add(outer.replace('/', '.'))
    return sorted(out)


def source_classes(folder, without=()):
    """Files with a test in them, read as text: a second look that doesn't depend on the compiled classes. Files that name a left-out tag
    are not looked at: the text can't say whether a test without it remains."""
    out = []
    for d, _, files in os.walk(folder):
        for f in files:
            if not f.endswith('.java'): continue
            with open(os.path.join(d, f), encoding='utf-8') as x: t = x.read()
            t = re.sub(r'/\*.*?\*/', '', t, flags=re.S)
            if any(re.search(rf'\bTag\(\s*"{re.escape(w)}"', t) for w in without): continue
            if re.search(r'^\s*@(Test|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate)\b', t, re.M) and not re.search(r'^(public\s+)?abstract class', t, re.M):
                out.append('.'.join(os.path.relpath(os.path.join(d, f[:-5]), folder).split(os.sep)))
    return sorted(out)


# ---------------------------------------------------------------- sharing out
def load_times(path):
    t = {}
    with open(path, encoding='utf-8') as f:
        for l in f:
            p = l.rstrip('\n').split('\t')
            if len(p) == 2: t[p[0]] = float(p[1])
    return t


def times_file(root):
    """GitHub's machines are not simply slower: some classes take twice as long there, some the same. So it has times of its own."""
    own = os.path.join(root, 'tools', 'test-times-github.tsv')
    return own if os.path.exists(own) else os.path.join(root, 'tools', 'test-times.tsv')


def all_times(root):
    """The times here for every class, and GitHub's own where a run there has measured one: a class that is new there still counts."""
    t = load_times(os.path.join(root, 'tools', 'test-times.tsv')); own = times_file(root)
    return {**t, **load_times(own)}


def times_command(a):
    """Writes the times of a downloaded run to tools/test-times-github.tsv; classes that were not in it keep theirs."""
    new = collections.Counter()
    for name, sec, _ in read_results(a.folder): new[name.split('$')[0]] += sec
    if not new: print(f'RESULT: no results in {a.folder}'); return 2
    path = os.path.join(ROOT, 'tools', 'test-times-github.tsv'); all = {**(load_times(path) if os.path.exists(path) else {}), **new}
    with open(path, 'w', encoding='utf-8', newline='\n') as f: f.writelines(f'{c}\t{max(0.1, s):.1f}\n' for c, s in sorted(all.items()))
    print(f'{len(new)} classes, {sum(new.values()):.0f} s, written to {path}'); return 0


def chosen(found, text):
    """The classes asked for, all of them when nothing is named. A name that is not there is an error, never skipped."""
    want = text.split()
    for c in want:
        if not NAMES.fullmatch(c): raise SystemExit(f'not a class name: {c[:80]!r}')
    missing = sorted(set(want) - set(found))
    if missing: raise SystemExit('these classes have no such tests here: ' + ' '.join(missing[:10]))
    return sorted(set(want)) or found


def split(classes, times, n):
    """The longest class first, each to the machine with the least work. The same on every machine."""
    shares, load = [[] for _ in range(n)], [0.0] * n
    for c in sorted(set(classes), key=lambda c: (-times.get(c, UNKNOWN_SEC), c)):
        i = min(range(n), key=lambda i: (load[i], len(shares[i]), i)); shares[i].append(c); load[i] += times.get(c, UNKNOWN_SEC)
    return shares


def forks(cpus, gb):
    """Test processes: 2 GB heap each and 2 GB for Gradle and the system; from 4 processors on one stays free. GitHub: private 2 cpu/8 GB = 2, public 4/16 = 3."""
    return max(1, min(cpus if cpus < 4 else cpus - 1, 3, int((gb - 2) / 2.5)))


def machine_forks():
    try: gb = os.sysconf('SC_PAGE_SIZE') * os.sysconf('SC_PHYS_PAGES') / 1024 ** 3
    except (AttributeError, ValueError): return 1   # Windows: only tried out there
    return forks(os.cpu_count() or 1, gb)


# ---------------------------------------------------------------- results
def read_results(folder):
    """[(class of the file, seconds, [(class, name, outcome, message)])] of one folder of JUnit XML files"""
    out = []
    for f in sorted(os.listdir(folder)) if os.path.isdir(folder) else []:
        if not (f.startswith('TEST-') and f.endswith('.xml')): continue
        root = ET.parse(os.path.join(folder, f)).getroot(); cases = []
        for c in root.iter('testcase'):
            bad = c.find('failure'); bad = c.find('error') if bad is None else bad
            how = 'failed' if bad is not None else 'skipped' if c.find('skipped') is not None else 'passed'
            cases.append((c.get('classname'), c.get('name'), how, '' if bad is None else bad.get('message') or (bad.text or '').strip()))
        out.append((root.get('name'), float((root.get('time') or '0').replace(',', '')), cases))
    return out


def gradle(root, *args):
    """Runs Gradle, shows its output and returns its exit code and its last lines."""
    exe = [os.path.join(root, 'gradlew.bat')] if os.name == 'nt' else ['sh', os.path.join(root, 'gradlew')]
    p = subprocess.Popen([*exe, *args, '--console=plain', '--no-configuration-cache'], cwd=root, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, encoding='utf-8', errors='replace')
    last = collections.deque(maxlen=400)
    for l in p.stdout: print(l, end='', flush=True); last.append(l.rstrip())
    return p.wait(), [l.strip()[:300] for l in last if re.search(r'error:|What went wrong|^> (?!Task)|not found', l)][:15]


def run_shard(a):
    root, out = ROOT, os.path.abspath(a.out); shutil.rmtree(out, ignore_errors=True); os.makedirs(out)
    note = {'task': a.task, 'shard': a.shard, 'of': a.of, 'classes': [], 'plan': [], 'exit': None, 'errors': []}
    def save():
        with open(os.path.join(out, 'shard.json'), 'w', encoding='utf-8') as f: json.dump(note, f, indent=1)
    save(); start = time.time()
    code, errors = gradle(root, 'testClasses')
    if code: note.update(exit=code, errors=errors or ['Gradle failed'], stage='compile'); save(); return code
    note['classes'] = chosen(test_classes(os.path.join(root, CLASSES), TASKS[a.task]), os.environ.get('CLASSES', ''))
    if not note['classes']: note.update(exit=1, errors=['no test classes found'], stage='compile'); save(); return 1
    note['plan'] = mine = split(note['classes'], all_times(root), a.of)[a.shard - 1]
    n = a.forks or machine_forks(); note.update(forks=n, compile=round(time.time() - start), stage='test'); save()
    print(f'Machine {a.shard} of {a.of}: {len(mine)} of {len(note["classes"])} classes, {n} at once', flush=True)
    results = os.path.join(root, 'build', 'test-results', a.task); shutil.rmtree(results, ignore_errors=True)
    code, errors = gradle(root, a.task, '--rerun', '--continue', f'-PtestForks={n}', *(x for c in mine for x in ('--tests', c))) if mine else (0, [])
    if os.path.isdir(results):
        os.makedirs(os.path.join(out, 'xml'))
        for f in os.listdir(results):
            if f.endswith('.xml'): shutil.copy2(os.path.join(results, f), os.path.join(out, 'xml', f))
    note.update(exit=code, errors=errors if code else [], seconds=round(time.time() - start)); save()
    return code


def merge(folder, task, n, sources=()):
    """One result out of the folders of all machines. "wrong" is everything that makes the result unusable, whatever the tests say."""
    wrong, notes, seen, slow, cases = [], [], collections.defaultdict(list), [], []
    for d in sorted(os.listdir(folder)) if os.path.isdir(folder) else []:
        p = os.path.join(folder, d, 'shard.json')
        if not os.path.exists(p): continue
        with open(p, encoding='utf-8') as f: s = json.load(f)
        s['dir'] = os.path.join(folder, d); notes.append(s)
    for i in range(1, n + 1):
        k = sum(s['shard'] == i for s in notes)
        if k != 1: wrong.append(f'machine {i} of {n} left {"no result" if not k else f"{k} results"}')
    if any(s['task'] != task or s['of'] != n or not 1 <= s['shard'] <= n for s in notes): wrong.append('the machines did not run the same thing')
    compiled = [s for s in notes if s.get('stage') != 'compile']; failed_compile = [s for s in notes if s.get('stage') == 'compile']
    for s in failed_compile[:1]: wrong.append('it does not compile, or Gradle failed before the tests: ' + ' | '.join(s['errors'][:8]))
    lists = {tuple(s['classes']) for s in compiled}
    if len(lists) > 1: wrong.append('the machines found different test classes')
    classes = set().union(*lists) if lists else set()
    planned = collections.Counter(c for s in compiled for c in s['plan'])
    for s in compiled:
        failures = 0
        for name, sec, tests in read_results(os.path.join(s['dir'], 'xml')):
            top = name.split('$')[0]; seen[name].append(s['shard']); slow.append((sec, name)); cases += tests
            if not tests: wrong.append(f'{name} has a result without tests')
            if top not in s['plan']: wrong.append(f'{name} ran on machine {s["shard"]}, where it does not belong')
            failures += sum(t[2] == 'failed' for t in tests)
        if s['exit'] is None: wrong.append(f'machine {s["shard"]} stopped before it was done')
        elif s['exit'] and not failures: wrong.append(f'Gradle failed on machine {s["shard"]} without a failed test: ' + ' | '.join(s['errors'][:4]))
        elif failures and not s['exit']: wrong.append(f'machine {s["shard"]} has failed tests but Gradle says it passed')
    tops = {name.split('$')[0] for name in seen}
    if compiled:
        for c in sorted(classes - tops): wrong.append(f'{c} has no result')
        for c in sorted(tops - classes): wrong.append(f'{c} has a result but is not on the list')
        for c, k in sorted(planned.items()):
            if k > 1: wrong.append(f'{c} was given to {k} machines')
        for c in sorted(set(sources) - classes): wrong.append(f'{c} has tests in the sources but is not on the list')
    for name, where in sorted(seen.items()):
        if len(where) > 1: wrong.append(f'{name} has {len(where)} results')
    how = collections.Counter(t[2] for t in cases)
    if compiled and not cases: wrong.append('no test ran')
    return {'task': task, 'machines': n, 'ok': not wrong and not how['failed'], 'started': bool(compiled) or not failed_compile, 'tests': len(cases), 'failed': how['failed'], 'skipped': how['skipped'],
            'classes': len(classes), 'done': len(tops & classes), 'work': round(sum(x[0] for x in slow)), 'wrong': wrong,
            'failures': [{'class': t[0], 'name': t[1], 'message': t[3][:2000]} for t in cases if t[2] == 'failed'],
            'slowest': [[name, sec] for sec, name in sorted(slow, reverse=True)[:10]],
            'shards': [{k: s.get(k) for k in ('shard', 'forks', 'compile', 'seconds', 'exit')} for s in sorted(notes, key=lambda s: s['shard'])]}


def first_line(s): return next((l.strip()[:300] for l in (s or '').splitlines() if l.strip()), '')


def lines(r):
    """The failures in the words of testq.py."""
    out = [f'  FAIL {f["class"].split(".")[-1]}.{f["name"]}: {first_line(f["message"])}' for f in r['failures'][:20]]
    if len(r['failures']) > 20: out.append(f'  ... and {len(r["failures"]) - 20} more')
    out += [f'  WRONG {w}' for w in r['wrong'][:20]]
    if len(r['wrong']) > 20: out.append(f'  ... and {len(r["wrong"]) - 20} more')
    return out


def headline(r): return f'{r["tests"]} tests in {r["done"]}/{r["classes"]} classes, {r["failed"]} failed, {r["skipped"]} skipped'


def summary(r):
    """For the page of the run."""
    fence = '`' * 6
    out = [f'## {r["task"]}: {"passed" if r["ok"] else "FAILED"}', '', headline(r) + f', {r["work"] // 60} min of test time on {r["machines"]} machines.', '']
    if lines(r): out += [fence, *(l.strip().replace('`', "'") for l in lines(r)), fence, '']
    if r['slowest']: out += ['| Slowest classes | s |', '|---|---|', *(f'| {n.split(".")[-1]} | {s:.0f} |' for n, s in r['slowest']), '']
    out += ['| Machine | At once | Compile s | Total s |', '|---|---|---|---|', *(f'| {s["shard"]} | {s["forks"]} | {s["compile"]} | {s["seconds"]} |' for s in r['shards'])]
    return '\n'.join(out) + '\n'


def merge_command(a):
    only = os.environ.get('CLASSES', '').split()   # with a list the sources can't say what belongs to it; the list itself does
    r = merge(a.shards, a.task, a.of, only or source_classes(os.path.join(ROOT, 'src', 'test', 'java'), TASKS[a.task]))
    out = os.path.abspath(a.out); shutil.rmtree(out, ignore_errors=True); os.makedirs(os.path.join(out, a.task))
    for d in sorted(os.listdir(a.shards)) if os.path.isdir(a.shards) else []:
        x = os.path.join(a.shards, d, 'xml')
        for f in os.listdir(x) if os.path.isdir(x) else []:
            if f.endswith('.xml'): shutil.copy2(os.path.join(x, f), os.path.join(out, a.task, f))
    with open(os.path.join(out, 'summary.json'), 'w', encoding='utf-8') as f: json.dump(r, f, indent=1)
    if os.environ.get('GITHUB_STEP_SUMMARY'):
        with open(os.environ['GITHUB_STEP_SUMMARY'], 'a', encoding='utf-8') as f: f.write(summary(r))
    print(*lines(r), f'{"ok" if r["ok"] else "FAILED"}: {headline(r)}', sep='\n')
    return 0 if r['ok'] else 1


def compare(a, b):
    """What differs between two folders of results, by test name: (missing in b, extra in b, [(test, outcome in a, outcome in b)])"""
    def tests(folder):
        t = collections.defaultdict(list)
        for _, _, cases in read_results(folder):
            for c, name, how, _ in cases: t[f'{c}.{name}'].append(how)
        return {k: sorted(v) for k, v in t.items()}
    a, b = tests(a), tests(b)
    return sorted(a.keys() - b.keys()), sorted(b.keys() - a.keys()), [(k, ' '.join(a[k]), ' '.join(b[k])) for k in sorted(a.keys() & b.keys()) if a[k] != b[k]], (len(a), len(b))


def compare_command(a):
    missing, extra, other, (n, m) = compare(a.local, a.github)
    if not n or not m: print(f'RESULT: NOTHING TO COMPARE: {n} tests in {a.local}, {m} in {a.github}'); return 2
    for title, rows in (('MISSING on GitHub', missing), ('EXTRA on GitHub', extra), ('DIFFERENT', [f'{k}: here {x}, GitHub {y}' for k, x, y in other])):
        for r in rows[:30]: print(f'  {title}: {r}')
        if len(rows) > 30: print(f'  ... and {len(rows) - 30} more')
    same = not (missing or extra or other)
    print(f'RESULT: {"the same" if same else "DIFFERENT"}: {n} tests here, {m} on GitHub, {len(missing)} missing, {len(extra)} extra, {len(other)} with another outcome')
    return 0 if same else 1


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter); sub = p.add_subparsers(dest='cmd', required=True)
    r = sub.add_parser('run'); r.add_argument('--shard', type=int, required=True); r.add_argument('--forks', type=int); r.add_argument('--out', default=os.path.join(ROOT, 'build', 'shard'))
    m = sub.add_parser('merge'); m.add_argument('--shards', required=True); m.add_argument('--out', default=os.path.join(ROOT, 'build', 'test-results-github'))
    for x in (r, m): x.add_argument('--task', choices=list(TASKS), required=True); x.add_argument('--of', type=int, required=True)
    c = sub.add_parser('compare'); c.add_argument('local', nargs='?', default=os.path.join(ROOT, 'build', 'test-results', 'testAll')); c.add_argument('github', nargs='?', default=os.path.join(ROOT, 'build', 'test-results-github', 'testAll'))
    t = sub.add_parser('times'); t.add_argument('folder', nargs='?', default=os.path.join(ROOT, 'build', 'test-results-github', 'testAll'))
    a = p.parse_args(argv)
    if a.cmd == 'times': return times_command(a)
    if a.cmd == 'compare': return compare_command(a)
    if not 1 <= a.of <= MOST or a.cmd == 'run' and not 1 <= a.shard <= a.of: p.error('no such machine')
    return run_shard(a) if a.cmd == 'run' else merge_command(a)


if __name__ == '__main__':
    for o in (sys.stdout, sys.stderr): o.reconfigure(encoding='utf-8', errors='replace')
    sys.exit(main())
