"""The tests on GitHub's machines: `testq.py github <task>`, and jobs that would wait on this PC. Only the client side; the scheduler knows nothing of it.
How it works: vault/Tools/Tests on GitHub.md"""
import getpass, json, os, re, shutil, subprocess, sys, tempfile, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import shards

WORKFLOW = 'tests.yml'
REPO = 'judeward201-cloud/e-rrain'          # public: its machines cost nothing, and EVERYTHING sent there can be read by anybody
NEEDED = ('src', 'gradle', 'tools', '.github', 'build.gradle', 'settings.gradle', 'gradle.properties', 'gradlew', 'gradlew.bat', '.gitattributes', '.gitignore',
          'vault/Reference/Biomes/biome-rules.json')   # what a test run needs; the rest stays here. BiomeRulesTest reads the last one
KEYS = r'gh[opsu]_[A-Za-z0-9]{20}|github_pat_[A-Za-z0-9]{10}|sk-[A-Za-z0-9-]{20}|AKIA[0-9A-Z]{16}|BEGIN [A-Z ]*PRIVATE KEY'
MAIL = r'[A-Za-z0-9._%+-]+@(?:[A-Za-z0-9-]+\.)+[A-Za-z]{2,}'
OPEN_MAIL = ('noreply@anthropic.com', '@users.noreply.github.com', '@example.com')
PER_MACHINE = 330                           # seconds of test time that are worth a machine of their own
EVERY, APPEAR, PATIENCE, LONGEST = 30, 180, 900, 3 * 3600   # seconds: between looks, until a new run shows up, without an answer from GitHub, in all


def out(*cmd, cwd=None):
    r = subprocess.run(cmd, cwd=cwd, capture_output=True, encoding='utf-8', errors='replace', stdin=subprocess.DEVNULL)
    if r.returncode: raise RuntimeError(f'{" ".join(cmd[:3])}: {(r.stderr or r.stdout).strip()[:500]}')
    return r.stdout.strip()


def stop(text): raise SystemExit('RESULT: NOT STARTED: ' + text)


def pick(runs, sha, task):
    """The newest run of this commit and task that is running or has a result; one that was cancelled or never started doesn't count."""
    good = [r for r in runs if r['head_sha'] == sha and r['event'] == 'workflow_dispatch' and r['display_title'].split(' ')[0] == task and
            (r['status'] != 'completed' or r['conclusion'] in ('success', 'failure'))]
    return max(good, key=lambda r: r['id'], default=None)


def private_words(root):
    """What must never be sent: this PC's user name and home folder, the addresses git knows, and the lines of testq-private.txt in the .git folder.
    None when that list is missing: then nothing is sent."""
    try:
        with open(os.path.join(os.path.abspath(os.path.join(root, out('git', 'rev-parse', '--git-common-dir', cwd=root))), 'testq-private.txt'), encoding='utf-8') as f: words = {l.strip() for l in f if l.strip()}
    except OSError: return None
    words |= {getpass.getuser(), os.path.expanduser('~'), os.path.expanduser('~').replace('\\', '/')}
    r = subprocess.run(['git', 'config', '--get-all', 'user.email'], cwd=root, capture_output=True, encoding='utf-8')
    return words | {m for m in r.stdout.split() if not m.endswith(OPEN_MAIL)}


def personal(name, data, words):
    """What in this file must not become public: (file, what kind). Never the word itself: this text ends up in logs."""
    found, text = [], (name + '\n').encode() + data
    for w in words:
        if re.search(rb'(?<![A-Za-z0-9])' + re.escape(w.encode()) + rb'(?![A-Za-z0-9])', text, re.I): found.append('a private word'); break
    if b'\0' not in data[:8000]:
        t = text.decode('utf-8', 'replace')
        if re.search(KEYS, t): found.append('a key')
        if any(not m.endswith(OPEN_MAIL) for m in re.findall(MAIL, t)): found.append('an email address')
    return [(name, x) for x in found]


class Client:
    def __init__(self, root): self.root, self.url = root, f'https://github.com/{REPO}.git'
    def git(self, *a): return out('git', *a, cwd=self.root)
    def api(self, path): return json.loads(out('gh', 'api', f'repos/{REPO}/{path}', cwd=self.root))
    def runs(self, sha): return self.api(f'actions/workflows/{WORKFLOW}/runs?head_sha={sha}&per_page=50')['workflow_runs']

    def tree(self, commit=None):
        """The needed files as a tree in git: of a commit, or as they are on disk now, saved or not. The worktree's own index is not touched."""
        d = tempfile.mkdtemp(prefix='testq-'); env = {**os.environ, 'GIT_INDEX_FILE': os.path.join(d, 'index')}
        def g(*a): 
            r = subprocess.run(['git', *a], cwd=self.root, env=env, capture_output=True, encoding='utf-8', errors='replace', stdin=subprocess.DEVNULL)
            if r.returncode: raise RuntimeError(f'git {a[0]}: {r.stderr.strip()[:300]}')
            return r.stdout
        try:
            g('read-tree', commit or 'HEAD')
            if not commit: g('add', '-A', '--', *(p for p in NEEDED if os.path.exists(os.path.join(self.root, p))))
            other = [f for f in g('ls-files', '-z').split('\0') if f and f.split('/')[0] not in NEEDED and f not in NEEDED]
            for i in range(0, len(other), 100): g('rm', '--cached', '-q', '--', *other[i:i + 100])
            g('update-index', '--chmod=+x', 'gradlew'); return g('write-tree').strip()
        finally: shutil.rmtree(d, ignore_errors=True)

    def commit(self, tree):
        """That tree on top of the public main, with nothing of this repository's history, names or dates: the same files give the same commit."""
        self.git('fetch', '--quiet', '--no-tags', self.url, 'main'); base = self.git('rev-parse', 'FETCH_HEAD'); self.check(base, tree)
        mail, when = 'actions@users.noreply.github.com', self.git('log', '-1', '--format=%cI', base)
        env = {**os.environ, **{f'GIT_{x}_{k}': v for x in ('AUTHOR', 'COMMITTER') for k, v in (('NAME', 'test run'), ('EMAIL', mail), ('DATE', when))}}
        r = subprocess.run(['git', 'commit-tree', tree, '-p', base, '-m', 'Test run'], cwd=self.root, env=env, capture_output=True, encoding='utf-8')
        if r.returncode: raise RuntimeError(r.stderr.strip()[:300])
        return r.stdout.strip()

    def check(self, base, tree):
        words = private_words(self.root)
        if words is None: raise RuntimeError('there is no testq-private.txt in the .git folder (one private word per line: names, addresses), so nothing is sent to the public repository')
        rows = [l.split() for l in out('git', 'diff-tree', '-r', '--no-renames', '--diff-filter=d', base, tree, cwd=self.root).splitlines()]
        names = [f for f in out('git', '-c', 'core.quotePath=false', 'diff-tree', '-r', '--no-renames', '--diff-filter=d', '--name-only', base, tree, cwd=self.root).splitlines()]
        bad = []
        for row, name in zip(rows, names):
            data = subprocess.run(['git', 'cat-file', 'blob', row[3]], cwd=self.root, capture_output=True, check=True).stdout
            bad += personal(name, data, words)
        if bad: raise RuntimeError('not sent, because the repository there is public: ' + ', '.join(f'{x} in {n}' for n, x in bad[:8]))

    def start(self, sha, task, machines, classes=()):
        """Pushes the commit to a branch of its own, named after it: so it never needs force, and the run can't get another commit."""
        name = f'ci/{sha[:12]}'; self.git('push', '--quiet', self.url, f'{sha}:refs/heads/{name}')
        out('gh', 'workflow', 'run', WORKFLOW, '-R', REPO, '--ref', name, '-f', f'task={task}', '-f', f'machines={machines}', '-f', f'classes={" ".join(classes)}', cwd=self.root)

    def forget(self, sha):
        """Takes that branch away again; the run and its results stay."""
        name = f'refs/heads/ci/{sha[:12]}'
        try:
            if self.git('ls-remote', self.url, name): self.git('push', '--quiet', self.url, '--delete', name)
        except RuntimeError as e: print(f'  The branch {name} is still on GitHub: {e}')


def machines_for(root, task, classes=()):
    """One for every PER_MACHINE seconds of test time, by the times measured on GitHub."""
    t = shards.all_times(root); mine = classes or t
    n = -(-sum(t.get(c, shards.UNKNOWN_SEC) for c in mine) // PER_MACHINE)
    return str(next((k for k in (1, 2, 3, 4, 5, 6, 8, 10) if k >= n), 10))


def begin(g, sha, task, machines, classes=(), again=False, sleep=time.sleep, clock=time.monotonic):
    """The run of this commit: one that is there already, or a new one."""
    before = g.runs(sha)
    run, t0 = None if again or classes else pick(before, sha, task), clock()
    if run: print(f'These files already have a run of {task}, using it: {run["html_url"]}', flush=True); return run
    g.start(sha, task, machines, classes)
    old = {r['id'] for r in before}
    while not run:
        if clock() - t0 > APPEAR: return None
        sleep(5)
        try: run = pick([r for r in g.runs(sha) if r['id'] not in old], sha, task)
        except RuntimeError: pass
    print(f'Run of {task} on {machines} machines: {run["html_url"]}', flush=True)
    return run


def github(root, task, machines=None, again=False, client=None, sleep=time.sleep, clock=time.monotonic):
    g = client or Client(root)
    if g.git('status', '--porcelain'): stop('there is uncommitted work here. This tests a commit, so commit first.')
    try: sha = g.commit(g.tree('HEAD')); run = begin(g, sha, task, machines or machines_for(root, task), again=again, sleep=sleep, clock=clock)
    except RuntimeError as e: stop(str(e))
    if not run: print('RESULT: UNKNOWN: the run was started but does not show up. The same command looks for it again.'); return 4
    return follow(g, root, task, sha, run, sleep, clock)


def follow(g, root, task, sha, run, sleep=time.sleep, clock=time.monotonic, part=None):
    """part: what the job was called when it is not the whole task; its results get a folder of their own."""
    t0 = clock()
    heard = clock()
    while run['status'] != 'completed':
        if clock() - heard > PATIENCE or clock() - t0 > LONGEST: print(f'RESULT: UNKNOWN: {"GitHub does not answer" if clock() - heard > PATIENCE else "the run takes too long"}: {run["html_url"]}. The same command waits for it again.'); return 4
        sleep(EVERY)
        try: run = g.api(f'actions/runs/{run["id"]}'); heard = clock()
        except (RuntimeError, ValueError): pass
    g.forget(sha)
    return report(g, root, task, run, part) if part else report(g, root, task, run)


def report(g, root, task, run, part=None):
    url = run['html_url']
    if run['conclusion'] == 'cancelled': print(f'RESULT: CANCELLED on GitHub: {url}'); return 3
    to = os.path.join(root, 'build', 'test-results-github' + ('-part' if part else '')); os.makedirs(os.path.dirname(to), exist_ok=True)
    tmp = tempfile.mkdtemp(prefix='github-', dir=os.path.dirname(to))
    try:
        try:
            for k in range(3):
                try: out('gh', 'run', 'download', str(run['id']), '-R', REPO, '-n', 'result', '-D', tmp, cwd=root); break
                except RuntimeError:
                    if k == 2: raise
                    time.sleep(10)
            with open(os.path.join(tmp, 'summary.json'), encoding='utf-8') as f: r = json.load(f)
        except (RuntimeError, OSError, ValueError) as e:
            print(f'RESULT: NO RESULT: the run ended with "{run["conclusion"]}" but its results can\'t be read ({e}). See {url}; --again starts a new one.'); return 2
        shutil.rmtree(to, ignore_errors=True); shutil.move(tmp, to)
    finally: shutil.rmtree(tmp, ignore_errors=True)
    print(*shards.lines(r), sep='\n')
    ok = r['ok'] and run['conclusion'] == 'success' and r['task'] == task
    if r['ok'] and not ok: print(f'  WRONG the tests passed but the run ended with "{run["conclusion"]}"')
    if not r['started']: print(f'RESULT: NOT STARTED: Gradle failed (compile error?). {url}'); return 2
    print(f'RESULT: {"ok" if ok else "FAILED"}: {part or task} on GitHub: {shards.headline(r)}, on {r["machines"]} machines ({r["work"] // 60} min of test time). Details: {to} and {url}')
    return 0 if ok else 1
