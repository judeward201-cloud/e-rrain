"""One queue for the unit tests and headless tools of every worktree on this PC. How it works: vault/Tools/Test scheduler.md

  python tools/testq.py test testAll                      # returns when done; exit code 0 passed, 1 failed, 2 not started, 3 cancelled
  python tools/testq.py test test --slow --tests *RiverEndsTest
  python tools/testq.py tool runGenTool --args="--seed 42 --out maps/"
  python tools/testq.py run --mem 6 -- python tools/riverscan.py ...
  python tools/testq.py github testAll [--machines 5]      # the current commit on GitHub's machines instead of this PC (testq/github.py)
  python tools/testq.py status | priority <job> high|normal|low | workers <n|auto> [--job <job>]
  python tools/testq.py pause [minutes] | resume | cancel <job> | wait <job>
"""
import argparse, collections, ctypes, ctypes.wintypes as wt, hashlib, json, math, msvcrt, os, queue, re, shlex, shutil, subprocess, sys, threading, time
import xml.sax.saxutils as sx

VERSION = 8                 # raise it with every change to the scheduler: an older one finishes its running classes and makes room
GB = 1 << 30
HERE = os.path.dirname(os.path.abspath(__file__))
RESERVE, RESERVE_GAME = 3.0, 5.0        # GB that stay free for the user
DANGER, DANGER_GAME = 1.5, 2.5          # below this a running class is stopped
if os.environ.get('TESTQ_DIR') and os.environ.get('TESTQ_RESERVE'):   # "reserve,danger": only to try the scheduler out on a queue of its own
    RESERVE, DANGER = map(float, os.environ['TESTQ_RESERVE'].split(',')); RESERVE_GAME, DANGER_GAME = RESERVE, DANGER
CPU_MAX, CPU_MAX_GAME = 95, 70          # no new worker above this processor use (%)
CAP, CAP_GAME = max(1, (os.cpu_count() or 8) // 2), max(1, (os.cpu_count() or 8) // 4)
UNKNOWN_SEC = 30            # a class nobody has timed yet
LIMIT_MIN, LIMIT_TIMES, LIMIT_UNKNOWN, LIMIT_TOOL = 600, 6, 2700, 10800   # seconds a class or tool may compute
SETTLED, MARGIN = 60, 1.25  # after so many seconds a tool counts for its own peak times this (plus 0.3 GB), not for what was asked
FIRST = 3.0                 # GB a tool nobody has measured starts with, however much was asked for it (2026-12-28: scans asked 5 to 7 and used 2)
SPARE = 2                   # so many test workers at once may need all their heap instead of what their class usually takes
BIG_SOON, BIG_PATIENCE = 120, 1200   # others hold back for a big job when the running work ends this soon, or when it waited this long
QUIET = 300                 # seconds without any computing: it hangs
CLIENT_GRACE, IDLE_EXIT, HOLD_AFTER_KILL, STICK, BIG_WAIT = 60, 300, 30, 30, 120
LEVEL = {'batch': 3, 'high': 2, 'normal': 1, 'low': 0}   # a higher priority always goes first
BATCH = 'feat/terrain-batch'   # every job of such a branch goes before all others, whatever was asked
ENDING = 2                  # a job with so few classes left keeps its worker until it is done
SMALL = 4                   # a job with less than a quarter of the work of the largest one that waits is small
KEEP_JOBS = 30
NO_WINDOW, BELOW_NORMAL, DETACHED, BREAKAWAY = 0x08000000, 0x4000, 0x8, 0x01000000

# ---------------------------------------------------------------- Windows
k32 = ctypes.WinDLL('kernel32', use_last_error=True); u32 = ctypes.WinDLL('user32')
k32.OpenProcess.restype = k32.CreateJobObjectW.restype = wt.HANDLE
k32.OpenProcess.argtypes = [wt.DWORD, wt.BOOL, wt.DWORD]
k32.CreateJobObjectW.argtypes = [ctypes.c_void_p, wt.LPCWSTR]
for f, a in {'CloseHandle': [wt.HANDLE], 'TerminateProcess': [wt.HANDLE, wt.UINT], 'WaitForSingleObject': [wt.HANDLE, wt.DWORD], 'AssignProcessToJobObject': [wt.HANDLE, wt.HANDLE],
             'TerminateJobObject': [wt.HANDLE, wt.UINT], 'SetInformationJobObject': [wt.HANDLE, ctypes.c_int, ctypes.c_void_p, wt.DWORD],
             'QueryInformationJobObject': [wt.HANDLE, ctypes.c_int, ctypes.c_void_p, wt.DWORD, ctypes.c_void_p],
             'GetProcessTimes': [wt.HANDLE] + [ctypes.c_void_p] * 4, 'K32GetProcessMemoryInfo': [wt.HANDLE, ctypes.c_void_p, wt.DWORD],
             'QueryFullProcessImageNameW': [wt.HANDLE, wt.DWORD, wt.LPWSTR, ctypes.c_void_p], 'GetSystemTimes': [ctypes.c_void_p] * 3}.items():
    getattr(k32, f).argtypes = a


class MemStatus(ctypes.Structure):
    _fields_ = [('n', wt.DWORD), ('load', wt.DWORD)] + [(k, ctypes.c_uint64) for k in ('phys', 'freePhys', 'page', 'freePage', 'virt', 'freeVirt', 'ext')]


class ProcMem(ctypes.Structure):
    _fields_ = [('cb', wt.DWORD), ('faults', wt.DWORD)] + [(k, ctypes.c_size_t) for k in ('peakWs', 'ws', 'a', 'b', 'c', 'd', 'pagefile', 'peakPagefile', 'private')]


class Limits(ctypes.Structure):   # JOBOBJECT_EXTENDED_LIMIT_INFORMATION
    _fields_ = [('t1', ctypes.c_int64), ('t2', ctypes.c_int64), ('flags', wt.DWORD), ('minWs', ctypes.c_size_t), ('maxWs', ctypes.c_size_t), ('active', wt.DWORD),
                ('affinity', ctypes.c_size_t), ('prio', wt.DWORD), ('sched', wt.DWORD), ('io', ctypes.c_uint64 * 6), ('procMem', ctypes.c_size_t), ('jobMem', ctypes.c_size_t),
                ('peakProc', ctypes.c_size_t), ('peakJob', ctypes.c_size_t)]


class Accounting(ctypes.Structure):
    _fields_ = [('user', ctypes.c_int64), ('kernel', ctypes.c_int64), ('pu', ctypes.c_int64), ('pk', ctypes.c_int64), ('faults', wt.DWORD), ('total', wt.DWORD), ('active', wt.DWORD), ('term', wt.DWORD)]


class PidList(ctypes.Structure):
    _fields_ = [('assigned', wt.DWORD), ('n', wt.DWORD), ('pids', ctypes.c_size_t * 256)]


def free_memory():
    """(physical, commit) GB free."""
    m = MemStatus(); m.n = ctypes.sizeof(m); k32.GlobalMemoryStatusEx(ctypes.byref(m))
    return m.freePhys / GB, m.freePage / GB


def cpu_times():
    i, k, u = ctypes.c_uint64(), ctypes.c_uint64(), ctypes.c_uint64()
    k32.GetSystemTimes(ctypes.byref(i), ctypes.byref(k), ctypes.byref(u))
    return i.value, k.value + u.value


def born(pid):
    """Start time of a running process, or None. A pid is only the same process with the same start time."""
    h = k32.OpenProcess(0x101000, False, pid)   # limited information, synchronize
    if not h: return None
    try:
        t = [ctypes.c_uint64() for _ in range(4)]
        if k32.WaitForSingleObject(h, 0) != 258 or not k32.GetProcessTimes(h, *map(ctypes.byref, t)): return None
        return t[0].value
    finally: k32.CloseHandle(h)


def alive(who): return bool(who) and born(who['pid']) == who['born']


def me(): return {'pid': os.getpid(), 'born': born(os.getpid())}


def stop_exact(who):
    """Ends one process, only if it still is the one we mean."""
    if not alive(who): return
    h = k32.OpenProcess(1, False, who['pid'])
    if h: k32.TerminateProcess(h, 1); k32.CloseHandle(h)


def game_running():
    """A visible Minecraft window of a Java process."""
    hit = []

    @ctypes.WINFUNCTYPE(wt.BOOL, wt.HWND, wt.LPARAM)
    def each(w, _):
        if not u32.IsWindowVisible(w): return True
        b = ctypes.create_unicode_buffer(200); u32.GetWindowTextW(w, b, 200)
        if 'Minecraft' not in b.value: return True
        pid = wt.DWORD(); u32.GetWindowThreadProcessId(w, ctypes.byref(pid))
        h = k32.OpenProcess(0x1000, False, pid.value)
        if h:
            p = ctypes.create_unicode_buffer(600); n = wt.DWORD(600)
            if k32.QueryFullProcessImageNameW(h, 0, p, ctypes.byref(n)) and re.search(r'\\javaw?\.exe$', p.value, re.I): hit.append(pid.value)
            k32.CloseHandle(h)
        return not hit
    u32.EnumWindows(each, 0)
    return bool(hit)


class Tree:
    """A process with everything it starts, in a Windows job object: it can't outlive the scheduler."""
    def __init__(self, cmd, **kw):
        self.h = k32.CreateJobObjectW(None, None)
        l = Limits(); l.flags = 0x2000   # kill on close
        k32.SetInformationJobObject(self.h, 9, ctypes.byref(l), ctypes.sizeof(l))
        self.p = subprocess.Popen(cmd, creationflags=NO_WINDOW | BELOW_NORMAL, **kw)
        if not k32.AssignProcessToJobObject(self.h, int(self.p._handle)):
            self.p.kill(); raise OSError('could not put the worker in a job object')

    def memory(self):
        """(working set, private) GB of the whole tree."""
        l = PidList(); k32.QueryInformationJobObject(self.h, 3, ctypes.byref(l), ctypes.sizeof(l), None)
        ws = pr = 0
        for pid in l.pids[:min(l.n, 256)]:
            h = k32.OpenProcess(0x1000, False, pid)
            if not h: continue
            m = ProcMem(); m.cb = ctypes.sizeof(m)
            if k32.K32GetProcessMemoryInfo(h, ctypes.byref(m), m.cb): ws += m.ws; pr += m.private
            k32.CloseHandle(h)
        return ws / GB, pr / GB

    def cpu(self):
        a = Accounting(); k32.QueryInformationJobObject(self.h, 1, ctypes.byref(a), ctypes.sizeof(a), None)
        return (a.user + a.kernel) / 1e7

    def kill(self): k32.TerminateJobObject(self.h, 1)

    def close(self):
        if self.h: k32.CloseHandle(self.h); self.h = None


# ---------------------------------------------------------------- files
def write_json(path, data):
    tmp = f'{path}.{os.getpid()}.tmp'
    with open(tmp, 'w', encoding='utf-8') as f: json.dump(data, f)
    for i in range(50):
        try: os.replace(tmp, path); return
        except PermissionError: time.sleep(0.02)   # somebody is reading it
    os.remove(tmp); raise OSError(f'could not write {path}')


def read_json(path, default=None):
    for i in range(5):
        try:
            with open(path, encoding='utf-8') as f: return json.load(f)
        except FileNotFoundError: return default
        except (PermissionError, ValueError): time.sleep(0.02)
    return default


def waiting_clients(job):
    """The commands that wait for this job: the one that submitted it and any `wait`."""
    return [c for c in (read_json(os.path.join(job, f)) for f in os.listdir(job) if f.startswith('client-') and f.endswith('.json')) if alive(c)]


def git(*a, cwd=None): return subprocess.run(['git', *a], cwd=cwd, capture_output=True, text=True, check=True).stdout.strip()


def branch(worktree):
    """The branch a worktree is on, read from its files; '' when there is none."""
    try:
        g = os.path.join(worktree, '.git')
        if os.path.isfile(g):
            with open(g, encoding='utf-8') as f: g = os.path.join(worktree, f.read().split('gitdir:', 1)[1].strip())
        with open(os.path.join(g, 'HEAD'), encoding='utf-8') as f: return f.read().strip().removeprefix('ref: refs/heads/')
    except (OSError, IndexError): return ''


def queue_dir(cwd=None):
    """Beside the worktrees: seen by every program (a new folder in AppData would only exist for the app that made it)."""
    d = os.environ.get('TESTQ_DIR')
    if not d:
        try: d = os.path.dirname(git('rev-parse', '--path-format=absolute', '--git-common-dir', cwd=cwd)) + '-worktrees/.queue'
        except subprocess.CalledProcessError: raise SystemExit('testq: run this in a worktree of the mod')
    d = os.path.abspath(d); os.makedirs(os.path.join(d, 'jobs'), exist_ok=True); os.makedirs(os.path.join(d, 'commands'), exist_ok=True)
    return d


def load_times(root):
    t = {}
    try:
        for l in open(os.path.join(root, 'tools', 'test-times.tsv'), encoding='utf-8'):
            p = l.rstrip('\n').split('\t')
            if len(p) == 2: t[p[0]] = float(p[1])
    except (OSError, ValueError): pass
    return t


def command_key(cmd, root):
    """The same command in any worktree."""
    t = ' '.join(cmd).replace('\\', '/').lower().replace(root.replace('\\', '/').lower(), '')
    return hashlib.sha1(t.encode()).hexdigest()[:12]


def short(name): return name if name.endswith(('.py', '.ps1')) else name.split('.')[-1]


def clear_title(cmd, usual):
    """What a command is, in a few words: its script or main class and the last three arguments. "run bash" says nothing."""
    rest, java = list(cmd[1:]), os.path.basename(cmd[0]).lower().startswith('java')
    while rest and rest[0][:1] in ('-', '@'):
        x = rest.pop(0)
        if x in ('-cp', '-classpath', '--class-path', '-p', '--module-path') and rest: rest.pop(0)
        elif x in ('-c', '-lc', '-Command', '-File', '-jar', '-m'): break
    if not rest: return usual
    name = rest[0].split('.')[-1] if java and not rest[0].endswith('.jar') else re.split(r'[\\/]', rest[0])[-1] if ' ' not in rest[0] else rest[0]
    text = ' '.join([name] + [re.split(r'[\\/]', x)[-1] for x in rest[1:][-3:]]).replace('\n', ' ')
    return text if len(text) <= 60 else text[:57] + '...'


def span(s):
    s = int(s)
    return f'{s} s' if s < 60 else f'{s // 60} min' if s < 3600 else f'{s // 3600} h {s % 3600 // 60} min'


# ---------------------------------------------------------------- scheduler: jobs and workers
class Unit:
    """One test class, or a whole tool."""
    def __init__(self, suite, name, sec, known):
        self.suite, self.name, self.sec, self.known = suite, name, sec, known
        self.state, self.bad, self.lost, self.result = 'todo', 0, [], None
        self.ram = None   # the most memory it took in earlier runs, GB

    def limit(self, kind):
        if kind != 'test': return LIMIT_TOOL
        return max(LIMIT_MIN, LIMIT_TIMES * self.sec) if self.known else LIMIT_UNKNOWN


class Job:
    def __init__(self, folder, learned):
        self.dir, self.id = folder, os.path.basename(folder)
        self.spec = s = read_json(os.path.join(folder, 'job.json'))
        if not s: raise ValueError('job.json is missing or damaged')
        first = s['suites'][0]
        if first['kind'] != 'test' and s['title'] in (f'run {first["task"]}', f'tool {first["task"]}'): s['title'] = clear_title(first['cmd'], s['title'])   # here, so also for jobs of an older testq.py
        self.prio, self.max = s.get('priority', 'normal'), s.get('max')
        for u in s['suites']:   # here, so also for jobs of an older testq.py
            if u['kind'] != 'test' and 'cmd ' + u.get('key', '') not in learned: u['asked'] = max(u['mem'], u.get('asked', 0)); u['mem'] = min(u['mem'], FIRST)
        self.units = []
        for i, u in enumerate(s['suites']):
            # A class without its slow tests is another class, as far as time goes: "times" says which of the two this is.
            times = load_times(s['worktree']); times.update({k: v for k, v in learned.items() if k.startswith('tool ')})
            if u.get('times'): times.update({k[len(u['times']) + 1:]: v for k, v in learned.items() if k.startswith(u['times'] + ' ')})
            if u['kind'] == 'test': self.units += [Unit(i, c, max(0.1, times.get(c, UNKNOWN_SEC)), c in times) for c in u['classes']]
            else: self.units.append(Unit(i, u['task'], times.get('tool ' + u['task'], 120), False))
        self.by = {(u.suite, u.name): u for u in self.units}
        for u in self.units: u.ram = learned.get(f'ram {s["suites"][u.suite].get("times") or "all"} {u.name}')
        self.started, self.served, self.away, self.alone, self.blocked, self.held = None, s['submitted'], 0, True, None, ''
        self.usual = self.took = self.work = 0.0
        if branch(s['worktree']).startswith(BATCH): self.prio = 'batch'   # found out here, so it also holds for jobs of an older testq.py
        self.replay()

    def path(self, *p): return os.path.join(self.dir, *p)

    def note(self, **e):
        with open(self.path('journal.jsonl'), 'a', encoding='utf-8') as f: f.write(json.dumps(e) + '\n')

    def replay(self):
        try:
            with open(self.path('journal.jsonl'), encoding='utf-8') as f: lines = f.read().split('\n')
        except FileNotFoundError: return
        if lines[-1]:   # half a line, written while the scheduler died: end it, so the next one starts fresh
            with open(self.path('journal.jsonl'), 'a', encoding='utf-8') as f: f.write('\n')
        for l in lines:
            try: e = json.loads(l)
            except ValueError: continue
            u = self.by.get((e.get('s'), e.get('c')))
            if e['t'] == 'start': self.started = self.started or e['at']; u.state = 'run'
            elif e['t'] == 'done': u.state, u.result = 'done', e['r']; self.work += e['r'].get('sec', 0)
            elif e['t'] == 'lost': u.state = 'todo'; u.bad += e['bad']; u.lost.append(e['why'])
            elif e['t'] == 'set': self.prio, self.max = e['prio'], e['max']
        for u in self.units:
            if u.state == 'run': self.lose(u, 'the scheduler stopped', False)

    def lose(self, u, why, bad):
        u.state = 'todo'; u.bad += bad; u.lost.append(why)
        self.note(t='lost', s=u.suite, c=u.name, why=why, bad=int(bad), at=time.time())

    def finish(self, u, r):
        if u.state == 'done': raise RuntimeError(f'{u.name} has two results')
        u.state, u.result = 'done', r; self.work += r.get('sec', 0)
        self.note(t='done', s=u.suite, c=u.name, r=r, at=time.time())

    def client_alive(self): return bool(waiting_clients(self.dir))


class Worker:
    n = 0

    def __init__(self, job, suite, events):
        Worker.n += 1; self.id, self.job, self.suite = Worker.n, job, suite
        s = self.spec = job.spec['suites'][suite]; self.kind, self.est, self.most = s['kind'], s['mem'], max(s['mem'], s.get('asked', 0))   # est: the scheduler may correct it
        self.unit, self.ran, self.busy, self.born, self.end = None, 0, 0.0, time.time(), None
        self.ws = self.private = self.peak = self.peak_ws = self.cpu = self.ran_for = self.quiet = 0.0; self.ready = False; self.top = 0.0   # top: the most since its class began
        env = {**os.environ, **s.get('env', {})}
        log = s.get('log') or job.path('logs', f'worker-{self.id}-{int(self.born)}.log'); os.makedirs(os.path.dirname(log), exist_ok=True)
        self.log = log
        if self.kind == 'test':
            with open(log, 'wb') as err:
                self.t = Tree([s['java'], *s['jvmArgs'], '@' + job.path(f'cp-{suite}.txt'), 'TestWorker', 'serve', job.path(f'config-{suite}.txt'), job.path('out', str(suite))],
                              cwd=s['workingDir'], env=env, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=err)
        else:
            with open(log, 'wb') as out:
                self.t = Tree(s['cmd'], cwd=s['workingDir'], env=env, stdin=subprocess.DEVNULL, stdout=out, stderr=subprocess.STDOUT)
            self.ready = True
        threading.Thread(target=self.listen, args=(events,), daemon=True).start()

    def listen(self, events):
        if self.kind == 'test':
            for l in self.t.p.stdout:
                l = l.decode('utf-8', 'replace').rstrip('\r\n')
                if l.startswith('@@'): events.put((self, l.split('\t')))
        events.put((self, ['exit', self.t.p.wait()]))

    def give(self, u):
        self.unit, self.busy, self.ran_for, self.quiet, self.top, u.state = u, 0.0, 0.0, 0.0, 0.0, 'run'
        self.job.started = self.job.started or time.time()
        self.job.note(t='start', s=u.suite, c=u.name, w=self.id, at=time.time())
        if self.kind == 'test':
            try: self.t.p.stdin.write((u.name + '\n').encode()); self.t.p.stdin.flush()
            except OSError: pass   # it just died; its exit event puts the class back

    def measure(self):
        self.ws, self.private = self.t.memory(); self.peak = max(self.peak, self.private); self.peak_ws = max(self.peak_ws, self.ws); self.top = max(self.top, self.ws)

    def grow(self):
        """GB it may still take. A test class that ran before takes about what it took then; without a class, what the worker has.
        An unknown one may fill its heap; a worker that is still small after two minutes rarely gets there: half of it.
        A tool counts for what it has really used, with a margin: what people ask for is mostly a guess."""
        if self.kind != 'test' and time.time() - self.born > SETTLED: return max(0.0, min(self.most, self.peak_ws * MARGIN + 0.3) - self.ws)
        if self.kind == 'test' and self.ran and not self.unit: return 0.0
        if self.kind == 'test' and usual(self.job, self.unit): return max(0.0, usual(self.job, self.unit) - self.ws)
        return max(0.0, self.est - self.ws) * (0.5 if time.time() - self.born > 120 else 1)

    def spare(self):
        """GB a known test class might take on top of its usual peak."""
        u = self.kind == 'test' and usual(self.job, self.unit)
        return max(0.0, self.est - max(u, self.ws)) if u else 0.0

    def retire(self, why):
        """No more classes: the JVM ends by itself."""
        self.end = why
        try: self.t.p.stdin.close()
        except OSError: pass


def ending(job):
    """Is it nearly done? Then it is quicker for everybody to let it finish than to have it wait for one more worker."""
    return any(u.state == 'done' for u in job.units) and sum(u.state != 'done' for u in job.units) <= ENDING


def usual(job, u):
    """GB a test class is expected to take, from its earlier runs; None when nobody knows, or when memory ran out on it."""
    if not u or not u.ram or any('memory' in x for x in u.lost): return None
    return min(job.spec['suites'][u.suite]['mem'], 1.1 * u.ram + 0.1)


def growth(workers):
    """GB the workers may still take. They don't peak together: each its usual peak, and only the largest few their whole heap."""
    return sum(w.grow() for w in workers) + sum(sorted((w.spare() for w in workers), reverse=True)[:SPARE])


def left(job):
    """Seconds of work not finished yet, by the usual times."""
    return sum(u.sec for u in job.units if u.state != 'done')


def share(job, n):
    """The work left per worker, if this job had one more."""
    return sum(u.sec for u in job.units if u.state == 'todo') / (n + 1)


def choose(jobs, count, running):
    """The jobs that may use one more worker, best first. count: workers per job id. running: (worktree, class) now running.

    A higher priority always goes first. Within one priority a job without a worker goes before a second worker for another, but
    small jobs (less than a quarter of the work of the largest one that waits) get about a third of the workers together, no more."""
    may = [(j, next_unit(j, running)) for j in jobs if j.max is None or count.get(j.id, 0) < j.max]
    out = []
    for level in sorted({LEVEL[j.prio] for j, u in may if u}, reverse=True):
        mine = [(j, u) for j, u in may if u and LEVEL[j.prio] == level]; every = [j for j in jobs if LEVEL[j.prio] == level]
        largest = max((j for j, _ in mine), key=left); size = left(largest)
        small = {j.id for j in every if SMALL * left(j) < size}
        total, few = sum(count.get(j.id, 0) for j in every), sum(count.get(j.id, 0) for j in every if j.id in small)
        room = few < max(1, (total + 1) // 3)
        if total == 0 and small:   # room for one worker only: small and large take turns
            last = max(every, key=lambda j: j.served); room = last.id not in small or any(j.blocked for j in every if j.id in small)
        rows = []
        for j, u in mine:
            n = count.get(j.id, 0)
            if j.id in small and not room: continue
            first = total == 0 and room and j.id in small
            rows.append(((0 if first else 1 if n == 0 else 2, j.spec['submitted'] if n == 0 else -share(j, n), j.spec['submitted']), j, u))
        out += [(j, u) for _, j, u in sorted(rows, key=lambda x: x[0])]
    return out


def need(job, u):
    """GB to start a class or tool with. One that was stopped for memory gets all that was asked for it."""
    s = job.spec['suites'][u.suite]
    return max(s['mem'], s.get('asked', 0)) if any('memory was low' in x for x in u.lost) else s['kind'] == 'test' and usual(job, u) or s['mem']


def held(job, n, running):
    """Why a job with work left may not use one more worker, whatever is free; '' when it may."""
    if job.max is not None and n >= job.max: return f'job {job.id} may use at most {job.max} worker(s)'
    if next_unit(job, running): return ''
    c = max((u for u in job.units if u.state == 'todo'), key=lambda u: u.sec, default=None)
    if not c: return ''   # its last class was just handed out
    return f'{short(c.name)} of job {job.id} already runs for another job of the same worktree, one at a time'


def stays(own, best, count):
    """Does a worker go on with its own job? A change costs a new JVM, so only for a job without a worker or with clearly more work."""
    if LEVEL[best.prio] != LEVEL[own.prio]: return LEVEL[own.prio] > LEVEL[best.prio]
    return best is own or count[best.id] > 0 and share(best, count[best.id]) < 1.5 * share(own, count[own.id])


def next_unit(job, running, suite=None):
    """The longest class that waits. The same class of the same worktree never runs twice at once (they write the same files)."""
    c = [u for u in job.units if u.state == 'todo' and suite in (None, u.suite) and (job.spec['worktree'], u.name) not in running]
    return max(c, key=lambda u: u.sec, default=None)


def fits(free, grow, reserve, est):
    """free = (physical, commit) GB. Commit is what Windows can still promise; it keeps half the reserve."""
    return min(free[0] - reserve, free[1] - reserve / 2) - grow >= est


class Scheduler:
    def __init__(self, qdir):
        self.q, self.events = qdir, queue.Queue()
        self.jobs, self.workers = {}, []
        self.learned = read_json(self.p('times.json'), {})
        s = read_json(self.p('settings.json'), {})
        self.limit, self.paused = s.get('workers'), s.get('paused', 0)
        self.me, self.began = me(), time.time()
        self.idle = self.low = 0.0; self.hold = 0.0; self.cpu, self.cpus, self.game, self.why, self.game_at = 0, collections.deque(maxlen=6), False, '', 0
        self.free, self.last_add, self.errors, self.cpu_at, self.drain = (0, 0), 0, 0, 0, False

    def p(self, *a): return os.path.join(self.q, *a)

    def log(self, *a):
        try:
            f = self.p('scheduler.log')
            if os.path.exists(f) and os.path.getsize(f) > 2_000_000: os.replace(f, f + '.old')
            with open(f, 'a', encoding='utf-8') as o: print(time.strftime('%Y-%m-%d %H:%M:%S'), *a, file=o)
        except OSError: pass

    # ---- one step, about once a second
    def tick(self, dt):
        self.commands(); self.new_jobs()
        while True:
            try: w, e = self.events.get_nowait()
            except queue.Empty: break
            self.event(w, e)
        self.look(dt)
        for w in list(self.workers):
            if not w.unit: continue
            # Only time in which it really got to compute counts (at most one core): a busy PC makes no class late.
            cpu = w.t.cpu(); used, w.cpu = cpu - w.cpu, cpu
            w.busy += dt; w.ran_for += min(dt, used); w.quiet = 0 if used > 0.02 * dt else w.quiet + dt
            if w.quiet > QUIET: self.stop(w, f'did nothing for {span(QUIET)}', True)
            elif w.ran_for > w.unit.limit(w.kind): self.stop(w, f'computed longer than {span(w.unit.limit(w.kind))}', True)
        for j in list(self.jobs.values()):
            j.alone = not j.client_alive(); j.away = j.away + dt if j.alone else 0
            if j.away > CLIENT_GRACE: self.close(j, cancelled='the session that asked for it is gone')
            elif all(u.state == 'done' for u in j.units): self.close(j)
        self.memory(dt); self.assign()
        if not self.jobs and not self.workers:
            self.idle += dt
            if self.limit is not None or self.paused:   # settings are for the queue they were made for
                self.limit, self.paused = None, 0; self.save()
        else: self.idle = 0
        self.publish()

    def look(self, dt):
        self.free = free_memory()
        t = cpu_times()
        if time.time() - self.cpu_at > 0.9: self.cpus.append(t); self.cpu_at = time.time()
        a, b = self.cpus[0], t
        if b[1] > a[1]: self.cpu = 100 * (1 - (b[0] - a[0]) / (b[1] - a[1]))
        if time.time() - self.game_at > 5: self.game, self.game_at = game_running(), time.time()
        for w in self.workers: w.measure()

    # ---- what clients ask
    def commands(self):
        for f in sorted(os.listdir(self.p('commands'))):
            if not f.endswith('.json'): continue
            c = read_json(self.p('commands', f), {}); os.remove(self.p('commands', f))
            if time.time() - c.get('at', 0) > 600: continue
            self.log('command', c)
            j = self.jobs.get(str(c.get('job')))
            if c.get('cmd') == 'workers' and c.get('job') is None: self.limit = c['n']; self.save()
            elif c.get('cmd') == 'pause': self.paused = time.time() + 60 * c['minutes']; self.save()
            elif c.get('cmd') == 'resume': self.paused = 0; self.save()
            elif j and c['cmd'] == 'cancel': self.close(j, cancelled='cancelled by command')
            elif j and c['cmd'] in ('priority', 'workers'):
                if c['cmd'] == 'priority': j.prio = c['level']
                else: j.max = c['n']
                j.note(t='set', prio=j.prio, max=j.max)

    def save(self): write_json(self.p('settings.json'), {'workers': self.limit, 'paused': self.paused})

    def new_jobs(self):
        for n in os.listdir(self.p('jobs')):
            if n in self.jobs or not n.isdigit() or os.path.exists(self.p('jobs', n, 'done.json')): continue
            try:
                self.jobs[n] = Job(self.p('jobs', n), self.learned); self.log(f'job {n}:', self.jobs[n].spec['title'], self.jobs[n].spec['worktree'])
            except Exception as e:   # one bad job must not stop the queue
                self.log(f'job {n} is damaged: {e!r}')
                write_json(self.p('jobs', n, 'done.json'), {'code': 2, 'error': f'the job could not be read: {e!r}'})

    # ---- what workers say
    def event(self, w, e):
        if w not in self.workers: return
        j, u = w.job, w.unit
        if e[0] == '@@ready': w.ready = True
        elif e[0] == '@@done' and u and e[1] == u.name:
            tests, failed, skipped, ms, oom = int(e[2]), int(e[3]), int(e[4]), int(e[5]), e[6] == 'true'
            w.unit = None; w.ran += 1
            if oom and w.ran > 1 and not u.bad:   # kept regions of earlier classes filled the heap: once more, alone
                j.lose(u, 'out of memory after other classes', True); w.retire('out of memory'); return
            j.finish(u, {'tests': tests, 'failed': failed, 'skipped': skipped, 'sec': ms / 1000, 'w': w.id})
            j.usual += u.sec if u.known else 0; j.took += ms / 1000 if u.known else 0
            key = j.spec['suites'][u.suite].get('times')
            if not failed and key: self.learned[f'{key} {u.name}'] = round(ms / 1000, 1)
            if key and not oom: self.learned[f'ram {key} {u.name}'] = round(max(w.top, 0.8 * (u.ram or 0)), 2)
            if oom: w.retire('out of memory')
        elif e[0] == 'exit':
            self.workers.remove(w); cpu = w.t.cpu(); w.t.close()
            self.log(f'worker {w.id} (job {j.id}) ended: {w.end or "by itself"}, code {e[1]}, {w.ran} classes, peak {w.peak:.1f} GB, {cpu:.0f} s cpu')
            j.served = time.time()
            if not u or u.state != 'run': return
            if w.kind != 'test':
                if w.end: self.lost(w, u, w.end, w.bad)
                else:
                    j.finish(u, {'tests': 1, 'failed': int(e[1] != 0), 'skipped': 0, 'sec': time.time() - w.born, 'w': w.id, 'code': e[1], 'peak': round(w.peak, 2)})
                    if e[1] == 0: self.learned['tool ' + u.name] = round(time.time() - w.born, 1); self.learned['mem ' + u.name] = round(max(w.peak, 0.8 * self.learned.get('mem ' + u.name, 0)), 2); self.remember(w)
            else: self.lost(w, u, w.end or f'its process ended (code {e[1]})', w.bad if w.end else True)

    def remember(self, w):
        """What this exact command used, for the next time; the last 500 of them."""
        k = w.spec.get('key')
        if not k: return
        k = 'cmd ' + k; old = self.learned.pop(k, 0); self.learned[k] = round(max(w.peak, 0.8 * old), 2)
        for x in [x for x in self.learned if x.startswith('cmd ')][:-500]: del self.learned[x]

    def lost(self, w, u, why, bad):
        self.log(f'  {u.name} (job {w.job.id}) lost: {why}')
        w.job.lose(u, why, bad)
        if u.bad >= 2: self.give_up(w, u, why)

    def give_up(self, w, u, why):
        """Twice broken: a failure with a result file like any other, so nothing is silently missing."""
        text = f'{u.name} did not finish: {"; then ".join(x.lstrip("!") for x in u.lost)}. Worker log: {w.log}'
        if w.kind == 'test':
            f = w.job.path('out', str(u.suite), f'TEST-{u.name}.xml'); os.makedirs(os.path.dirname(f), exist_ok=True)
            with open(f, 'w', encoding='utf-8') as o:
                o.write(f'<?xml version="1.0" encoding="UTF-8"?>\n<testsuite name="{u.name}" tests="1" skipped="0" failures="1" errors="0" time="0">\n  <testcase name="did not finish" '
                        f'classname="{u.name}" time="0"><failure message={sx.quoteattr(text)} type="testq">{sx.escape(text)}</failure></testcase>\n</testsuite>\n')
        w.job.finish(u, {'tests': 1, 'failed': 1, 'skipped': 0, 'sec': 0, 'w': w.id, 'broken': why, 'code': 1})

    def stop(self, w, why, bad):
        """Ends a worker at once; its exit event puts the class back."""
        if w.end and w.end.startswith('!'): return
        self.log(f'stopping worker {w.id} (job {w.job.id}, {w.unit.name if w.unit else "no class"}): {why}')
        if bad and w.kind == 'test' and w.unit:
            try:   # where it hangs, for whoever reads the log
                r = subprocess.run([os.path.join(os.path.dirname(w.spec['java']), 'jcmd.exe'), str(w.t.p.pid), 'Thread.print'], capture_output=True, timeout=10, creationflags=NO_WINDOW)
                with open(w.job.path('logs', f'hang-{w.unit.name}-{w.id}.txt'), 'wb') as f: f.write(r.stdout)
            except (OSError, subprocess.SubprocessError): pass
        w.end, w.bad = '!' + why, bad; w.t.kill()

    # ---- memory
    def reserve(self): return RESERVE_GAME if self.game else RESERVE

    def memory(self, dt):
        danger = DANGER_GAME if self.game else DANGER
        self.low = self.low + dt if self.free[0] < danger or self.free[1] < 1 else 0
        if self.low < 2: return
        live = [w for w in self.workers if not (w.end or '').startswith('!')]
        if not live or any((w.end or '').startswith('!') for w in self.workers): return
        w = min(live, key=lambda w: (w.kind != 'test', w.busy if w.unit else -1))   # a test class before a tool, then the least work lost
        self.stop(w, f'memory was low ({min(self.free):.1f} GB free)', False)
        self.low, self.hold = 0, time.time() + HOLD_AFTER_KILL

    # ---- handing out
    def assign(self):
        active = [w for w in self.workers if not w.end]
        running = {(w.job.spec['worktree'], w.unit.name) for w in self.workers if w.unit and w.kind == 'test'}   # tools may run side by side
        jobs, now = list(self.jobs.values()), time.time()
        waiting = [j for j in jobs if not j.alone and any(u.state == 'todo' for u in j.units)]   # nobody waits for it: no new work
        cap = CAP_GAME if self.game else CAP
        cap = cap if self.limit is None else min(self.limit, 2 * CAP)
        paused = self.paused > now
        count = collections.Counter(w.job.id for w in active)
        theirs = [j for j in jobs if not j.alone and any(u.state != 'done' for u in j.units)]   # with those whose last class runs: they count for the share of small jobs
        level = lambda j: LEVEL[j.prio]
        below = lambda top: sum(level(w.job) < level(top) for w in active)   # workers of a lower priority
        spared = lambda top: 0 if top.prio == 'batch' and self.could_fit(top) else 1   # so many of those may work while the higher one waits for memory
        best = choose(theirs, count, running); may = [j for j, _ in best]
        for j in jobs:
            j.held = held(j, count[j.id], running) if j in waiting else ''
            if j in waiting and not j.held:
                if j not in may: j.held = 'larger jobs go first: small ones get about a third of the workers together'
                elif level(j) < level(may[0]): j.held = f'job {may[0].id} has a higher priority'
        big = next((j for j in may if j.blocked and now - j.blocked > BIG_WAIT and self.could_fit(j) and (self.room_soon() or now - j.blocked > BIG_PATIENCE)), None)
        # Workers that just finished a class: the next one, or room for somebody else.
        for w in [w for w in active if w.ready and not w.unit]:
            count[w.job.id] -= 1
            grow, u = growth([x for x in self.workers if x is not w]), next_unit(w.job, running, w.suite)
            free = (self.free[0] + w.ws, self.free[1] + w.private)
            others = len(active) - 1
            if paused: why = 'paused'
            elif self.drain: why = 'a newer scheduler takes over'
            elif w.job.id not in self.jobs: why = 'job over'
            elif w.job.alone: why = 'nobody waits for this job'
            elif w.job.max is not None and count[w.job.id] >= w.job.max: why = 'fewer workers wanted for this job'
            elif others >= cap: why = 'fewer workers wanted'
            elif big and big is not w.job and not (u and ending(w.job)) and level(big) >= level(w.job): why = f'job {big.id} needs the memory'
            elif others and not fits(free, grow, self.reserve(), need(w.job, u) if u else 0): why = f'less memory free ({min(self.free):.1f} GB)'
            else:
                best = choose(theirs, count, running); top = best[0][0] if best else None
                if not u: why = 'other work goes first' if best else 'nothing left to do'
                elif level(top) > level(w.job):   # it makes room, unless that would not be enough for the other one anyway
                    why = f'job {top.id} has a higher priority' if below(top) > spared(top) or fits(free, grow, self.reserve(), need(*best[0])) else None
                elif ending(w.job): why = None
                elif not any(j is w.job for j, _ in best): why = 'larger jobs go first'
                else: why = None if now - w.born < STICK or stays(w.job, top, count) else 'other work goes first'
            if why: w.retire(why); active.remove(w)
            else: w.give(u); running.add((w.job.spec['worktree'], u.name)); count[w.job.id] += 1
        # One new worker at a time, so its memory and processor use show before the next.
        self.why = ''
        if not waiting:
            if any(j.alone for j in jobs): self.why = 'The session of the last job is gone; the job is cancelled within a minute.'
            return
        if paused: self.why = f'Paused until {time.strftime("%H:%M", time.localtime(self.paused))} (testq.py resume).'; return
        if self.drain: self.why = 'A newer version of the scheduler takes over as soon as the running classes are done.'; return
        best = choose(theirs, count, running)
        if not best: self.why = 'No waiting job may use another worker: ' + '; '.join(sorted({held(j, count[j.id], running) for j in waiting} - {''})[:3]) + '.'; return
        if len(active) >= cap:
            self.why = f'All {cap} allowed workers are busy' + (' (set by command).' if self.limit is not None else ' (fewer because Minecraft is open).' if self.game else '.'); return
        grow = growth(self.workers)
        if now < self.hold and not fits(self.free, grow, self.reserve() + 1, need(*best[0])): self.why = 'Memory ran low a moment ago: waiting half a minute before starting a worker.'; return
        first = best[0][0].prio == 'batch' and below(best[0][0]) or not count[best[0][0].id] and all(level(w.job) < level(best[0][0]) for w in self.workers)   # only less important work runs: that must not keep it waiting
        if active and not first and self.cpu > (CPU_MAX_GAME if self.game else CPU_MAX): self.why = f'The processor is busy ({self.cpu:.0f}%).'; return
        if now - self.last_add < 1: self.why = 'Starting workers.'; return
        keep = self.reserve() if self.workers else (DANGER_GAME if self.game else DANGER) + 0.5
        if big: best = [(j, u) for j, u in best if level(j) > level(big)] + [(j, u) for j, u in best if j is big] or best
        lower = below(best[0][0])
        for j, u in best:
            if level(j) < level(best[0][0]) and lower >= spared(best[0][0]): break   # the memory is kept for the higher one
            est = need(j, u)
            if fits(self.free, grow, keep, est):
                j.blocked = None
                try: w = Worker(j, u.suite, self.events)
                except OSError as e:
                    self.log(f'job {j.id}: could not start {u.name}: {e!r}')
                    j.lose(u, f'could not start: {e}', True)
                    if u.bad >= 2: self.give_up(argparse.Namespace(job=j, kind=j.spec['suites'][u.suite]['kind'], log='none', id=0), u, str(e))
                    return
                w.bad = False; w.est = max(est, w.est) if w.kind == 'test' else est; self.workers.append(w); self.last_add = now; j.served = now
                w.give(u)   # a test worker finds it on its stdin when it is up
                self.log(f'worker {w.id} started for job {j.id}: {u.name}; {self.free[0]:.1f} GB free, cpu {self.cpu:.0f}%, {len(self.workers)} workers'); self.why = 'Starting workers.'; return
            if not count[j.id]: j.blocked = j.blocked or now
        j, u = best[0]; est = need(j, u)
        self.why = (f'{self.free[0]:.1f} GB memory free ({self.free[1]:.1f} GB can still be promised): {keep:.1f} GB stays free{" for Minecraft" if self.game else ""}, '
                    f'the running workers may still take {grow:.1f}, one more needs {est:.1f}.')

    def room_soon(self):
        """Does everything that runs end soon, by its usual time? Holding back behind a long class would only leave the PC idle."""
        return all(0 <= w.unit.sec - w.busy <= BIG_SOON for w in self.workers if w.unit)

    def could_fit(self, j):
        own = sum(w.ws for w in self.workers)
        return any(u.state == 'todo' and self.free[0] + own - self.reserve() >= need(j, u) for u in j.units)

    # ---- the end of a job
    def close(self, j, cancelled=None):
        for w in self.workers:
            if w.job is j and not (w.end or '').startswith('!') and (cancelled or w.unit): self.stop(w, cancelled or 'job over', False)
            elif w.job is j and not w.end: w.retire('job over')
        r = {'title': j.spec['title'], 'secs': time.time() - j.spec['submitted'], 'waited': (j.started or time.time()) - j.spec['submitted'], 'work': j.work}
        done = [u for u in j.units if u.state == 'done']
        r.update(classes=len(j.units), done=len(done), tests=sum(u.result['tests'] for u in done), failed=sum(u.result['failed'] for u in done), skipped=sum(u.result['skipped'] for u in done),
                 repeated=[f'{short(u.name)}: {"; ".join(x.lstrip("!") for x in u.lost)}' for u in j.units if u.lost])
        if cancelled: r.update(code=3, error=f'cancelled: {cancelled}')
        else:
            # Every class once, with a result file that says the same as the worker did.
            wrong = []
            for i, s in enumerate(j.spec['suites']):
                if s['kind'] != 'test': continue
                mine = {u.name: u for u in j.units if u.suite == i}
                have = {f[5:-4] for f in os.listdir(j.path('out', str(i))) if f.startswith('TEST-') and f.endswith('.xml')}
                wrong += [f'{c}: no result' for c in set(s['classes']) - have] + [f'{c}: not on the list' for c in have - set(s['classes'])]
                for c in have & set(mine):
                    with open(j.path('out', str(i), f'TEST-{c}.xml'), encoding='utf-8') as f: m = re.search(r'<testsuite [^>]*?tests="(\d+)"[^>]*?failures="(\d+)"', f.read(3000))
                    if not m or (int(m[1]), int(m[2])) != (mine[c].result['tests'], mine[c].result['failed']): wrong.append(f'{c}: result file does not match')
                try:
                    to = os.path.join(j.spec['worktree'], 'build', 'test-results', s['task']); os.makedirs(to, exist_ok=True)
                    for f in os.listdir(to):
                        if f.startswith('TEST-') and f.endswith('.xml'): os.remove(os.path.join(to, f))
                    for c in have: shutil.copy2(j.path('out', str(i), f'TEST-{c}.xml'), to)
                except OSError as e: wrong.append(f'could not copy the results to {to}: {e}')
            tool = next((u.result for u in done if 'code' in u.result and j.spec['suites'][u.suite]['kind'] != 'test'), None)
            r.update(wrong=wrong, code=tool['code'] if tool else 1 if r['failed'] or wrong else 0, peak=tool and tool.get('peak'))
        write_json(j.path('done.json'), r); self.jobs.pop(j.id, None)
        self.log(f'job {j.id} over: code {r["code"]}, {r["done"]}/{r["classes"]} classes, {r["failed"]} failed, {r["secs"]:.0f} s {r.get("error", "")}')
        write_json(self.p('times.json'), self.learned)
        self.clean()

    def clean(self):
        """Removes the jobs that ended longest ago. Not by number: a long job ends after many later ones, and its commands must still read the result."""
        ids = sorted((int(n) for n in os.listdir(self.p('jobs')) if n.isdigit() and os.path.exists(self.p('jobs', n, 'done.json'))), key=lambda n: os.path.getmtime(self.p('jobs', str(n), 'done.json')))
        old = [n for n in ids[:-KEEP_JOBS] if n != max(ids) and not waiting_clients(self.p('jobs', str(n)))]   # the highest number stays, so no number comes twice
        for n in old: shutil.rmtree(self.p('jobs', str(n)), ignore_errors=True)
        for n in set(ids) - set(old):   # the copied classes; a worker that is still ending may hold them until the next time
            for d in ('cp', 'worker'): shutil.rmtree(self.p('jobs', str(n), d), ignore_errors=True)
        for n in os.listdir(self.p('jobs')):
            if n.startswith('new-') and time.time() - os.path.getmtime(self.p('jobs', n)) > 7200: shutil.rmtree(self.p('jobs', n), ignore_errors=True)

    # ---- what status shows
    def publish(self):
        jobs = []
        for j in self.jobs.values():
            ws = [w for w in self.workers if w.job is j]
            left = [u.sec for u in j.units if u.state == 'todo'] + [max(0.1 * w.unit.sec, w.unit.sec - w.busy) for w in ws if w.unit]
            total = sum(u.sec for u in j.units); pace = min(5, max(0.3, j.took / j.usual)) if j.usual > 20 else 1
            jobs.append({'id': j.id, 'title': j.spec['title'], 'worktree': os.path.basename(j.spec['worktree']), 'priority': j.prio, 'max': j.max, 'workers': len([w for w in ws if w.unit]),
                         'classes': len(j.units), 'done': sum(u.state == 'done' for u in j.units), 'failed': sum(u.result['failed'] for u in j.units if u.result), 'share': 1 - sum(left) / total if total else 0,
                         'left': pace * max(sum(left) / max(1, len(ws)), max(left, default=0)), 'since': j.spec['submitted'], 'held': j.held, 'started': j.started, 'clientGone': j.away > 5,
                         'now': [[short(w.unit.name), round(w.busy)] for w in ws if w.unit]})
        write_json(self.p('state.json'), {'at': time.time(), 'version': VERSION, 'who': self.me, 'began': self.began, 'free': self.free, 'cpu': self.cpu, 'game': self.game, 'why': self.why,
                                          'limit': self.limit, 'paused': self.paused, 'jobs': jobs,
                                          'workers': [{'id': w.id, 'job': w.job.id, 'pid': w.t.p.pid, 'ws': round(w.ws, 2), 'unit': w.unit and w.unit.name, 'busy': round(w.busy), 'ending': w.end} for w in self.workers]})

    def outdated(self):
        try: m = re.search(r'^VERSION = (\d+)', open(self.p('bin', 'testq.py'), encoding='utf-8').read(), re.M)
        except OSError: return False
        return m and int(m[1]) > VERSION

    def loop(self):
        self.log(f'scheduler {VERSION} started, pid {os.getpid()}'); last = time.monotonic(); n = 0
        while True:
            now = time.monotonic(); dt = min(5, now - last); last = now; n += 1   # at most 5 s: a PC that slept makes no class late
            try: self.tick(dt); self.errors = 0
            except Exception:
                import traceback
                self.errors += 1; self.log(traceback.format_exc())
                if self.errors >= 20: self.log('20 errors in a row: a fresh scheduler takes over'); return 1
            if self.idle > IDLE_EXIT: self.log('nothing to do: scheduler ends'); return 0
            if n % 10 == 0 and not self.drain and self.outdated(): self.drain = True; self.log('a newer scheduler waits: no new classes')
            if self.drain and not self.workers: self.log('a newer scheduler takes over'); return 0
            end = time.monotonic() + 1
            while self.events.empty() and time.monotonic() < end: time.sleep(0.05)   # wakes up early for news


def scheduler(qdir):
    for d in ('jobs', 'commands'): os.makedirs(os.path.join(qdir, d), exist_ok=True)
    os.chdir(qdir)
    lock = open(os.path.join(qdir, 'scheduler.lock'), 'a+'); lock.seek(0)
    try: msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)   # Windows drops it when this process ends, however it ends
    except OSError: return 0   # there is one already
    return Scheduler(qdir).loop()


# ---------------------------------------------------------------- client
def bring_copy(qdir):
    """The scheduler runs from a copy in the queue's folder: a worktree can disappear. The highest VERSION wins."""
    b = os.path.join(qdir, 'bin'); os.makedirs(b, exist_ok=True); mine, copy = os.path.join(HERE, 'testq.py'), os.path.join(b, 'testq.py')
    if os.path.abspath(mine) != copy:
        v = lambda f: int(re.search(r'^VERSION = (\d+)', open(f, encoding='utf-8').read(), re.M)[1]) if os.path.exists(f) else 0
        try:
            if v(mine) > v(copy) or os.environ.get('TESTQ_DIR') and v(mine) == v(copy): shutil.copy2(mine, copy + f'.{os.getpid()}'); os.replace(copy + f'.{os.getpid()}', copy)
        except (OSError, TypeError): pass
    return copy


def start_scheduler(qdir):
    """Starts one outside this session's process tree."""
    copy = bring_copy(qdir)
    launch = [sys.executable, copy, '--launch', qdir]
    for flags in (DETACHED | BREAKAWAY, DETACHED):
        try: subprocess.run(launch, creationflags=flags, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=30, cwd=qdir); return
        except OSError: continue


class Watch:
    """Keeps a scheduler running while somebody waits for it."""
    def __init__(self, qdir): self.q, self.tries, self.wait, self.seen, self.same = qdir, 0, 0, None, 0.0

    def check(self, dt):
        s = read_json(os.path.join(self.q, 'state.json')) or {}
        self.wait -= dt
        if not alive(s.get('who')):
            if self.wait > 0: return
            if self.tries >= 8: raise SystemExit(f'testq: the scheduler does not start; see {self.q}\\scheduler.log')
            self.tries += 1; self.wait = 8; start_scheduler(self.q); return
        if s['at'] != self.seen: self.seen, self.same, self.tries = s['at'], 0.0, 0; return
        self.same += dt
        if self.same > 90: stop_exact(s['who']); self.same = 0.0   # it hangs; its workers end with it


def wait_for(qdir, jid, away=None):
    """away: takes the job to GitHub when it only waits here (see Away); None for jobs that stay."""
    d = os.path.join(qdir, 'jobs', jid)
    if not os.path.isdir(d): raise SystemExit(f'testq: there is no job {jid}')
    if not os.path.exists(os.path.join(d, 'done.json')): write_json(os.path.join(d, f'client-{os.getpid()}.json'), me())
    bring_copy(qdir); w, last = Watch(qdir), time.monotonic()
    while True:
        r = read_json(os.path.join(d, 'done.json'))
        if r: return report(d, jid, r)
        if not os.path.exists(os.path.join(d, 'job.json')): print(f'RESULT: UNKNOWN: job {jid} is over but its results were already removed; see scheduler.log and build\\test-results'); return 4
        now = time.monotonic(); w.check(min(5, now - last)); last = now
        if away:
            code = away.look(qdir, jid, d)
            if code is not None: return code
        time.sleep(1)


class Away:
    """Takes a test job to GitHub's machines when no worker here has begun it after WAITED seconds.

    It takes the files as they were when the job was submitted, and the job leaves the queue only once the run there has begun. Whatever goes wrong, it stays in the queue."""
    WAITED = 45

    def __init__(self, root):
        sys.path.insert(0, os.path.join(HERE, 'testq')); import github
        self.root, self.gh, self.since = root, github, None; self.g = github.Client(root); self.tree = self.g.tree()

    @staticmethod
    def idle(state, jid):
        """Does this job wait without any work done? Also while the queue is paused: GitHub does not disturb a game here."""
        j = next((j for j in state.get('jobs', []) if j['id'] == jid), None)
        return bool(j) and not j['workers'] and not j['done'] and not j['now']

    def look(self, qdir, jid, d):
        if self.g is None: return None
        if not self.idle(read_json(os.path.join(qdir, 'state.json')) or {}, jid): self.since = None; return None
        self.since = self.since or time.monotonic()
        if time.monotonic() - self.since < self.WAITED: return None
        g, self.g = self.g, None   # one try
        suites = read_json(os.path.join(d, 'job.json'))['suites']; classes = sorted({c.split('$')[0] for s in suites for c in s['classes']})
        part = read_json(os.path.join(d, 'job.json'))['title']; task = 'test' if all('slow' in s.get('without', []) for s in suites) else 'testAll'; whole = any(s['task'] == task and s['times'] for s in suites)
        if whole and len(suites) == 1: classes, part = (), None
        try:
            sha = g.commit(self.tree); run = self.gh.begin(g, sha, task, self.gh.machines_for(self.root, task, classes), classes)
        except (RuntimeError, OSError, subprocess.SubprocessError) as e: print(f'Job {jid} stays in the queue here; it could not go to GitHub: {e}', flush=True); return None
        if not run: print(f'Job {jid} stays in the queue here; its run on GitHub did not show up.', flush=True); return None
        if os.path.exists(os.path.join(d, 'done.json')): return None   # it got its turn and is over already
        write_json(os.path.join(qdir, 'commands', f'{time.time():.3f}-{os.getpid()}.json'), {'cmd': 'cancel', 'job': jid, 'at': time.time()})
        print(f'Job {jid} would have waited here, so it runs on GitHub instead.', flush=True)
        return self.gh.follow(g, self.root, task, sha, run, part=part)


def away_for(a, root):
    """Only tests: maps and measurements write files here. TESTQ_STAY=1 or --here keeps a job on this PC."""
    if a.cmd != 'test' or a.here or os.environ.get('TESTQ_STAY') or os.environ.get('TESTQ_DIR'): return None
    try: return Away(root)
    except (RuntimeError, OSError, ImportError) as e: print(f'This job stays on this PC: {e}', flush=True); return None


def report(d, jid, r):
    spec = read_json(os.path.join(d, 'job.json'), {})
    if r.get('error'): print(f'RESULT: job {jid} {r["error"]}'); return r['code']
    tools = [s for s in spec['suites'] if s['kind'] != 'test']
    if tools:
        print(f'RESULT: {"ok" if r["code"] == 0 else "FAILED, exit code " + str(r["code"])}: {r["title"]} in {span(r["secs"])} (waited {span(r["waited"])}, peak {r.get("peak") or 0:.1f} GB). Output: {tools[0]["log"]}')
        if r['code'] or spec.get('tail'):
            with open(tools[0]['log'], encoding='utf-8', errors='replace') as f: print(*('  ' + l.rstrip() for l in f.readlines()[-25:]), sep='\n')
        for x in r['repeated']: print(f'  repeated: {x}')
        return r['code']
    shown = 0
    for i, s in enumerate(spec['suites']):
        import xml.etree.ElementTree as ET
        for f in sorted(os.listdir(os.path.join(d, 'out', str(i)))):
            if not f.endswith('.xml'): continue
            p = os.path.join(d, 'out', str(i), f)
            for c in ET.parse(p).getroot().iter('testcase'):
                x = c.find('failure')
                if x is None: continue
                shown += 1
                if shown <= 20: print(f'  FAIL {c.get("classname").split(".")[-1]}.{c.get("name")}: {(x.get("message") or "").splitlines()[0][:300] if x.get("message") else ""}')
    if shown > 20: print(f'  ... and {shown - 20} more')
    for x in r['wrong']: print(f'  WRONG {x}')
    for x in r['repeated']: print(f'  repeated: {x}')
    print(f'RESULT: {"ok" if r["code"] == 0 else "FAILED"}: {r["title"]}: {r["tests"]} tests in {r["done"]}/{r["classes"]} classes, {r["failed"]} failed, {r["skipped"]} skipped, '
          f'in {span(r["secs"])} (waited {span(r["waited"])}, {span(r["work"])} of test time). Details: {spec["worktree"]}\\build\\test-results')
    return r['code']


def heap_gb(args):
    for a in reversed(args):
        m = re.fullmatch(r'-Xmx(\d+)([gGmMkK]?)', a)
        if m: return int(m[1]) * {'g': 1, 'm': 1 / 1024, 'k': 1 / 1024 ** 2, '': 1 / GB}[m[2].lower()]


def describe(root, new, tasks, extra):
    """Gradle compiles and writes down what it would run."""
    out, log = os.path.join(new, 'gradle.json'), os.path.join(root, 'build', 'testq-gradle.log'); os.makedirs(os.path.dirname(log), exist_ok=True)
    with open(log, 'wb') as f:
        c = subprocess.run([os.path.join(root, 'gradlew.bat'), '--init-script', os.path.join(HERE, 'testq', 'describe.gradle'), '--no-configuration-cache', 'testqDescribe', f'-PtestqTasks={",".join(tasks)}',
                            f'-PtestqOut={out}', *extra, '--console=plain', '-q'], cwd=root, stdin=subprocess.DEVNULL, stdout=f, stderr=subprocess.STDOUT, timeout=1800).returncode
    d = read_json(out)
    if c == 0 and d: return d
    t = open(log, encoding='utf-8', errors='replace').read().splitlines()
    print(*[f'  {l.strip()}' for l in t if re.search(r'error:|What went wrong|^> |not found', l)][:15], sep='\n')
    print(f'RESULT: NOT STARTED: Gradle failed (compile error?). Log: {log}'); shutil.rmtree(new, ignore_errors=True); raise SystemExit(2)


def java_arg(s): return '"' + s.replace('\\', '\\\\').replace('"', '\\"') + '"'


def snapshot(root, new, final, d, k):
    """The compiled classes of the worktree, copied, so the job runs what was submitted. Returns the classpath with the copies."""
    cp = []
    for p in d['classpath'] + d.get('testDirs', []):
        if os.path.isdir(p) and os.path.normcase(p).startswith(os.path.normcase(root) + os.sep):
            name = re.sub(r'\W+', '-', os.path.relpath(p, root))
            if not os.path.isdir(os.path.join(new, 'cp', name)): shutil.copytree(p, os.path.join(new, 'cp', name))
            cp.append(os.path.join(final, 'cp', name))
        else: cp.append(p)
    n = len(d['classpath']); return cp[:n], cp[n:]


def drop_twice(suites, desc):
    """A class that two of the tasks have runs once, in the task that runs all of it ("testChunk test --slow" ran 67 classes twice, 2026-12-28)."""
    own = ('-Dearth_terrain.testProgress=', '-Dearth_terrain.testTask=')   # differ for every task, and only say where it runs
    how = [([a for a in d['jvmArgs'] if not a.startswith(own)], d['java'], d['workingDir'], d['classpath']) for d in desc]
    def covers(k, i):
        """Task k runs at least the tests of a class that i runs."""
        a, b = desc[k], desc[i]
        return how[k] == how[i] and (not a['includeTags'] or a['includeTags'] == b['includeTags']) and set(a['excludeTags']) <= set(b['excludeTags']) and \
            (not a['exclude'] or a['exclude'] == b['exclude']) and (a['include'] == b['include'] or all(x.endswith('.*') for x in a['include']))
    lists = [set(s['classes']) for s in suites]; n = 0
    for i, s in enumerate(suites):
        better = [k for k in range(len(suites)) if k != i and covers(k, i) and (k < i or not covers(i, k))]
        keep = [c for c in s['classes'] if not any(c in lists[k] for k in better)]; n += len(s['classes']) - len(keep); s['classes'] = keep
    if n: print(f'{n} classes are in more than one of these tasks; each runs once.')
    return suites


def test_suites(root, new, final, desc, only):
    suites = []
    for i, d in enumerate(desc):
        cp, dirs = snapshot(root, new, final, d, i); here = lambda p: p.replace(final, new)
        if i == 0:
            os.makedirs(os.path.join(new, 'worker'))
            with open(os.path.join(new, 'javac.txt'), 'w', encoding='utf-8') as f: f.write('-cp ' + java_arg(os.pathsep.join(map(here, cp))))
            r = subprocess.run([os.path.join(os.path.dirname(d['java']), 'javac.exe'), '-nowarn', '-proc:none', '-d', os.path.join(new, 'worker'), '@' + os.path.join(new, 'javac.txt'),
                                os.path.join(HERE, 'testq', 'TestWorker.java')], capture_output=True, text=True)
            if r.returncode: raise SystemExit('testq: TestWorker.java does not compile:\n' + r.stderr[-2000:])
        cfg = [('dir', x) for x in dirs] + [('includeTag', x) for x in d['includeTags']] + [('excludeTag', x) for x in d['excludeTags']] + \
              [('include', x) for x in d['include']] + [('exclude', x) for x in d['exclude']] + [('only', x) for x in only]
        for base, suffix in ((new, '-now'), (final, '')):   # -now: for the discovery below, before the folder gets its name
            swap = here if suffix else (lambda p: p)
            with open(os.path.join(new, f'config-{i}{suffix}.txt'), 'w', encoding='utf-8') as f: f.writelines(f'{k}\t{swap(v)}\n' for k, v in cfg)
            with open(os.path.join(new, f'cp-{i}{suffix}.txt'), 'w', encoding='utf-8') as f: f.write('-cp ' + java_arg(os.pathsep.join([os.path.join(base, 'worker')] + [swap(p) for p in cp])))
        r = subprocess.run([d['java'], '-Xmx512m', '@' + os.path.join(new, f'cp-{i}-now.txt'), 'TestWorker', 'discover', os.path.join(new, f'config-{i}-now.txt')], cwd=d['workingDir'],
                           capture_output=True, encoding='utf-8', errors='replace')
        rows = [l.split('\t') for l in r.stdout.splitlines() if l.startswith('@@')]
        classes = [x[1] for x in rows if x[0] == '@@class']; broken = [x for x in rows if x[0] == '@@broken']; end = [x for x in rows if x[0] == '@@end']
        if r.returncode or not end or int(end[0][1]) != len(classes): raise SystemExit(f'testq: could not list the tests of {d["task"]}:\n{r.stdout[-1000:]}\n{r.stderr[-2000:]}')
        if broken: raise SystemExit(f'testq: {len(broken)} classes of {d["task"]} do not load:\n' + '\n'.join('  ' + ' '.join(x[1:]) for x in broken[:10]))
        if not classes: raise SystemExit(f'RESULT: NOT STARTED: no tests in {d["task"]} match {" ".join(only) or "its filters"}')
        # The scheduler's own progress folder: progress.ps1 reads the scheduler for these. Nothing else differs from Gradle.
        args = [f'-Dearth_terrain.testProgress={os.path.join(final, "progress")}' if a.startswith('-Dearth_terrain.testProgress=') else a for a in d['jvmArgs']]
        os.makedirs(os.path.join(new, 'out', str(i)))
        suites.append({'kind': 'test', 'task': d['task'], 'java': d['java'], 'jvmArgs': args, 'workingDir': d['workingDir'], 'classes': classes, 'times': None if only else 'fast' if d['excludeTags'] else 'all', 'without': d['excludeTags'], 'mem': round((heap_gb(args) or 2) + 0.4, 2)})
    return drop_twice(suites, desc)


def tool_env(): return {k: v for k, v in os.environ.items() if k.upper() in ('PATH', 'JAVA_HOME', 'SCAN_REGIONS')}   # not the whole environment: it can hold keys


def submit(a, qdir):
    root = os.path.abspath(git('rev-parse', '--show-toplevel'))
    new = os.path.join(qdir, 'jobs', f'new-{os.getpid()}'); shutil.rmtree(new, ignore_errors=True); os.makedirs(new)
    final = '\0final\0'
    try:
        a.priority = 'high' if branch(root).startswith(BATCH) else a.priority or 'normal'   # the scheduler makes it 'batch'; one before version 7 doesn't know that word
        if a.cmd == 'test':
            desc = describe(root, new, a.tasks, ['-Pslow'] if a.slow else [])
            if any(d['kind'] != 'test' for d in desc): raise SystemExit('testq: that is not a test task; use "tool"')
            suites = test_suites(root, new, final, desc, a.tests); title = ' '.join(a.tasks + (['--slow'] if a.slow else []) + [f'--tests {t}' for t in a.tests])
        else:
            log = os.path.abspath(a.log) if a.log else os.path.join(final, 'output.log')
            if a.cmd == 'tool':
                d = describe(root, new, [a.task], [])[0]
                if d['kind'] != 'tool': raise SystemExit('testq: that is a test task; use "test"')
                args = [x.strip('"\'') if len(x) > 1 and x[0] == x[-1] and x[0] in '"\'' else x for x in shlex.split(a.args, posix=False)] if a.args is not None else d['args']
                cp, _ = snapshot(root, new, final, d, 0)
                with open(os.path.join(new, 'cp-0.txt'), 'w', encoding='utf-8') as f: f.write('-cp ' + java_arg(os.pathsep.join(cp)))
                cmd, name, heap = [d['java'], *d['jvmArgs'], '@' + os.path.join(final, 'cp-0.txt'), d['mainClass'], *args], a.task, heap_gb(d['jvmArgs'])
            else:
                cmd = a.command[1:] if a.command[:1] == ['--'] else a.command
                if not cmd: raise SystemExit('testq: run what?')
                cmd[0] = shutil.which(cmd[0]) or cmd[0]; name, heap = os.path.basename(next((c for c in cmd[1:] if c.endswith(('.py', '.ps1'))), os.path.splitext(cmd[0])[0])), heap_gb(cmd)
            known = (read_json(os.path.join(qdir, 'times.json')) or {}).get('mem ' + name) if a.cmd == 'tool' or name.endswith(('.py', '.ps1')) else None   # "java" alone can be anything
            asked = a.mem or (heap + 0.4 if heap else max(1.0, 1.25 * known) if known else 4.0)
            key = command_key([a.cmd, name, *(args if a.cmd == 'tool' else cmd)], root); used = (read_json(os.path.join(qdir, 'times.json')) or {}).get('cmd ' + key)
            suites = [{'kind': 'tool', 'task': name, 'cmd': cmd, 'workingDir': root, 'key': key, 'asked': asked, 'mem': round(min(asked, max(0.5, MARGIN * used + 0.3)), 2) if used else asked, 'log': log, 'env': tool_env()}]
            title = a.title or f'{a.cmd} {name}'
        spec = {'title': title, 'worktree': root, 'submitted': time.time(), 'priority': a.priority, 'max': a.workers, 'suites': suites, 'tail': a.cmd != 'test' and a.tail}
        ids = [int(n) for n in os.listdir(os.path.join(qdir, 'jobs')) if n.isdigit()]; jid = max(ids, default=0) + 1
        while True:   # the folder's name is the job's number; a rename to a taken one fails, so two clients never share
            to = os.path.join(qdir, 'jobs', str(jid)); swap = lambda s: s.replace(final, to)
            for f in os.listdir(new):
                if f.endswith('.txt') and '-now' not in f and f != 'javac.txt':
                    p = os.path.join(new, f); t = open(p, encoding='utf-8').read(); src = os.path.join(new, f + '.src')
                    if os.path.exists(src): t = open(src, encoding='utf-8').read()
                    else: open(src, 'w', encoding='utf-8').write(t)
                    with open(p, 'w', encoding='utf-8') as o: o.write(t.replace(final, to.replace('\\', '\\\\') if f.startswith('cp-') else to))
            write_json(os.path.join(new, 'job.json'), json.loads(json.dumps(spec).replace(json.dumps(final)[1:-1], json.dumps(to)[1:-1])))
            write_json(os.path.join(new, f'client-{os.getpid()}.json'), me())
            try: os.rename(new, to); break
            except OSError:
                if not os.path.exists(to): time.sleep(0.2); continue   # a virus scanner holds a file for a moment
                jid += 1
    except BaseException: shutil.rmtree(new, ignore_errors=True); raise
    n = sum(len(s.get('classes', [1])) for s in suites)
    print(f'Job {jid} in the queue: {title}' + (f', {n} classes' if a.cmd == 'test' else '') + (f', {a.priority} priority' if a.priority != 'normal' else ''), flush=True)
    return str(jid)


def status(qdir):
    s = read_json(os.path.join(qdir, 'state.json')) or {}
    if not alive(s.get('who')):
        open_jobs = [n for n in os.listdir(os.path.join(qdir, 'jobs')) if n.isdigit() and not os.path.exists(os.path.join(qdir, 'jobs', n, 'done.json'))]
        waiting = [n for n in open_jobs if waiting_clients(os.path.join(qdir, 'jobs', n))]
        return ['Test queue: empty.' if not waiting else f'Test queue: the scheduler stopped; the session waiting for job {", ".join(waiting)} starts it again within seconds.']
    busy = [w for w in s['workers'] if w['unit']]
    out = [f'Test queue: {len(s["jobs"])} job(s), {len(busy)} worker(s) busy' + (f' (at most {s["limit"]}, set by command)' if s['limit'] is not None else '') +
           f'. {s["free"][0]:.1f} GB memory free, processor {s["cpu"]:.0f}%' + (', Minecraft is open' if s['game'] else '') + '.']
    if time.time() - s['at'] > 20: out.append(f'  No sign of life from the scheduler for {span(time.time() - s["at"])}; waiting sessions restart it after 90 s.')
    if s['why']: out.append(f'  Why not more: {s["why"]}')
    for j in sorted(s['jobs'], key=lambda j: int(j['id'])):
        out.append(f'Job {j["id"]}  {j["worktree"]}  {j["title"]}' + (f'  [{j["priority"]}]' if j['priority'] != 'normal' else '') + (f'  [at most {j["max"]} workers]' if j['max'] is not None else '') +
                   ('  (its session is gone)' if j['clientGone'] else ''))
        share = min(0.99, max(0, j['share'])); bar = ('\u2588' * int(share * 30)).ljust(30, '\u2591')
        out.append(f'  {bar} {int(share * 100):3}%  {j["done"]}/{j["classes"]} classes, ' + (f'{j["failed"]} FAILED, ' if j['failed'] else '0 failed, ') + (f'about {span(max(60, j["left"]))} left, {j["workers"]} worker(s)' if j['workers'] else 'waiting for a worker') +
                   f', {span(time.time() - j["since"])} so far')
        if not j['workers']: out.append('  why it waits: ' + ('its session is gone, it is cancelled within a minute' if j['clientGone'] else j.get('held') or s['why'] or 'a worker starts in a moment'))
        if j['now']: out.append('  now: ' + ', '.join(f'{n} ({t} s)' for n, t in j['now']))
    return out


def command(qdir, **c):
    s = read_json(os.path.join(qdir, 'state.json')) or {}
    if not alive(s.get('who')): print('testq: the queue is empty, nothing to change.'); return 1
    if c.get('job') is not None and str(c['job']) not in [j['id'] for j in s['jobs']]: print(f'testq: there is no job {c["job"]} in the queue.'); return 1
    write_json(os.path.join(qdir, 'commands', f'{time.time():.3f}-{os.getpid()}.json'), {**c, 'at': time.time()})
    end = time.time() + 5
    while time.time() < end and any(f.endswith(f'-{os.getpid()}.json') for f in os.listdir(os.path.join(qdir, 'commands'))): time.sleep(0.2)
    time.sleep(1.2); print(*status(qdir), sep='\n'); return 0


def count_or_auto(s):
    if s == 'auto': return None
    n = int(s)
    if n < 1: raise argparse.ArgumentTypeError('at least 1 (use pause to stop everything)')
    return n


def main():
    if sys.argv[1:2] == ['--launch']:   # starts the scheduler and leaves, so it has no parent that a session could take down with it
        for flags in (DETACHED | BREAKAWAY, DETACHED):
            try: subprocess.Popen([sys.executable, os.path.abspath(__file__), '--scheduler', sys.argv[2]], creationflags=flags, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, cwd=sys.argv[2]); return 0
            except OSError: continue
        return 1
    if sys.argv[1:2] == ['--scheduler']: return scheduler(sys.argv[2])
    for o in (sys.stdout, sys.stderr): o.reconfigure(encoding='utf-8', errors='replace')
    p = argparse.ArgumentParser(prog='testq.py', description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter); sub = p.add_subparsers(dest='cmd', required=True)
    t = sub.add_parser('test'); t.add_argument('tasks', nargs='+'); t.add_argument('--tests', action='append', default=[]); t.add_argument('--slow', action='store_true')
    t.add_argument('--here', action='store_true', help='never on GitHub, also when it has to wait')
    o = sub.add_parser('tool'); o.add_argument('task'); o.add_argument('--args')
    r = sub.add_parser('run'); r.add_argument('command', nargs=argparse.REMAINDER)
    for x in (t, o, r): x.add_argument('--priority', choices=list(LEVEL)); x.add_argument('--workers', type=count_or_auto)
    for x in (o, r): x.add_argument('--title', help='what the list shows, a few plain words')
    for x in (o, r): x.add_argument('--mem', type=float, help='GB it may need'); x.add_argument('--log'); x.add_argument('--tail', action='store_true', help='print the last lines also when it worked')
    x = sub.add_parser('github'); x.add_argument('task', nargs='?', default='testAll', choices=['testAll', 'test']); x.add_argument('--machines', choices=['1', '2', '3', '4', '5', '6', '8', '10'])
    x.add_argument('--again', action='store_true', help='a new run although this commit already has one')
    sub.add_parser('status'); sub.add_parser('resume')
    x = sub.add_parser('priority'); x.add_argument('job'); x.add_argument('level', choices=list(LEVEL))
    x = sub.add_parser('workers'); x.add_argument('n', type=count_or_auto); x.add_argument('--job')
    x = sub.add_parser('pause'); x.add_argument('minutes', type=float, nargs='?', default=60)
    for n in ('cancel', 'wait'): sub.add_parser(n).add_argument('job')
    a = p.parse_args()
    if a.cmd == 'github':
        sys.path.insert(0, os.path.join(HERE, 'testq')); import github
        return github.github(os.path.abspath(git('rev-parse', '--show-toplevel')), a.task, a.machines, a.again)
    q = queue_dir()
    if a.cmd in ('test', 'tool', 'run'):
        away = away_for(a, os.path.abspath(git('rev-parse', '--show-toplevel')))   # before compiling: the files as they are now
        return wait_for(q, submit(a, q), away)
    if a.cmd == 'wait': return wait_for(q, a.job)
    if a.cmd == 'status': print(*status(q), sep='\n'); return 0
    return command(q, **{k: v for k, v in vars(a).items()})


if __name__ == '__main__':
    try: sys.exit(main())
    except SystemExit as e:
        if isinstance(e.code, str): print(e.code); sys.exit(2)   # not started, and why
        raise
