"""`testq.py github <task>`: the tests of the current commit on GitHub's machines. Only the client side; the scheduler knows nothing of it. How it works: vault/Tools/Tests on GitHub.md"""
import json, os, shutil, subprocess, sys, tempfile, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import shards

WORKFLOW = 'tests.yml'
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


class Client:
    def __init__(self, root): self.root = root
    def git(self, *a): return out('git', *a, cwd=self.root)
    def api(self, path): return json.loads(out('gh', 'api', 'repos/{owner}/{repo}/' + path, cwd=self.root))
    def runs(self, sha): return self.api(f'actions/workflows/{WORKFLOW}/runs?head_sha={sha}&per_page=50')['workflow_runs']

    def start(self, sha, task, machines):
        """Pushes the commit to a branch of its own, named after it: so it never needs force, and the run can't get another commit."""
        name = f'ci/{sha[:12]}'; self.git('push', '--quiet', 'origin', f'{sha}:refs/heads/{name}')
        out('gh', 'workflow', 'run', WORKFLOW, '--ref', name, '-f', f'task={task}', '-f', f'machines={machines}', cwd=self.root)

    def forget(self, sha):
        """Takes that branch away again; the run and its results stay."""
        name = f'refs/heads/ci/{sha[:12]}'
        try:
            if self.git('ls-remote', 'origin', name): self.git('push', '--quiet', 'origin', '--delete', name)
        except RuntimeError as e: print(f'  The branch {name} is still on GitHub: {e}')


def github(root, task, machines, again=False, client=None, sleep=time.sleep, clock=time.monotonic):
    g = client or Client(root)
    if g.git('status', '--porcelain'): stop('there is uncommitted work here. GitHub tests a commit, so commit first.')
    sha = g.git('rev-parse', 'HEAD')
    if not g.git('ls-tree', 'HEAD', f'.github/workflows/{WORKFLOW}'): stop(f'this commit has no {WORKFLOW}; rebase on main first.')
    try: before = g.runs(sha)
    except RuntimeError as e: stop(f'GitHub does not know {WORKFLOW} (it has to be on main there first) or does not answer. {e}')
    run, t0 = None if again else pick(before, sha, task), clock()
    if run: print(f'This commit already has a run of {task}, using it: {run["html_url"]}', flush=True)
    else:
        try: g.start(sha, task, machines)
        except RuntimeError as e: stop(str(e))
        old = {r['id'] for r in before}
        while not run:
            if clock() - t0 > APPEAR: print(f'RESULT: UNKNOWN: the run was started but does not show up. The same command looks for it again.'); return 4
            sleep(5)
            try: run = pick([r for r in g.runs(sha) if r['id'] not in old], sha, task)
            except RuntimeError: pass
        print(f'Run of {task} for {sha[:9]} on {machines} machines: {run["html_url"]}', flush=True)
    heard = clock()
    while run['status'] != 'completed':
        if clock() - heard > PATIENCE or clock() - t0 > LONGEST: print(f'RESULT: UNKNOWN: {"GitHub does not answer" if clock() - heard > PATIENCE else "the run takes too long"}: {run["html_url"]}. The same command waits for it again.'); return 4
        sleep(EVERY)
        try: run = g.api(f'actions/runs/{run["id"]}'); heard = clock()
        except (RuntimeError, ValueError): pass
    g.forget(sha)
    return report(g, root, task, run)


def report(g, root, task, run):
    url = run['html_url']
    if run['conclusion'] == 'cancelled': print(f'RESULT: CANCELLED on GitHub: {url}'); return 3
    to = os.path.join(root, 'build', 'test-results-github'); os.makedirs(os.path.dirname(to), exist_ok=True)
    tmp = tempfile.mkdtemp(prefix='github-', dir=os.path.dirname(to))
    try:
        try:
            for k in range(3):
                try: out('gh', 'run', 'download', str(run['id']), '-n', 'result', '-D', tmp, cwd=root); break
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
    print(f'RESULT: {"ok" if ok else "FAILED"}: {task} on GitHub: {shards.headline(r)}, on {r["machines"]} machines ({r["work"] // 60} min of test time). Details: {to} and {url}')
    return 0 if ok else 1
