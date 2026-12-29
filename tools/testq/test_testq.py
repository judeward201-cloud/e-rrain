"""Checks the scheduler's rules without starting anything: python tools/testq/test_testq.py"""
import contextlib, io, json, os, sys, tempfile, time, unittest
from collections import Counter
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__)))); sys.dont_write_bytecode = True
import testq as q


def job(root, n, secs, prio='normal', wt='A'):
    d = os.path.join(root, str(n)); os.makedirs(d)
    q.write_json(os.path.join(d, 'job.json'), {'title': 't', 'worktree': wt, 'submitted': n, 'priority': prio, 'suites': [{'kind': 'test', 'task': 'test', 'times': 'all', 'mem': 2.25, 'classes': [f'C{i}' for i in range(len(secs))]}]})
    return q.Job(d, {f'all C{i}': s for i, s in enumerate(secs)})


class Going(unittest.TestCase):
    """When does a job leave for GitHub?"""
    def test_only_when_nothing_has_begun(self):
        def s(**k): return {'jobs': [{'id': '7', 'workers': 0, 'done': 0, 'now': [], **k}]}
        idle = q.Away.idle
        self.assertTrue(idle(s(), '7')); self.assertFalse(idle(s(workers=1), '7')); self.assertFalse(idle(s(done=3), '7')); self.assertFalse(idle(s(), '8')); self.assertFalse(idle({}, '7'))


class Rules(unittest.TestCase):
    def setUp(self): self.t = tempfile.TemporaryDirectory(); self.r = self.t.name
    def tearDown(self): self.t.cleanup()

    def first(self, jobs, count): return q.choose(jobs, Counter(count), set())[0]

    def test_job_without_worker_first_then_most_work(self):
        big, small = job(self.r, 1, [100, 50, 200]), job(self.r, 2, [5, 5])
        self.assertIs(self.first([big, small], {'1': 3})[0], small)
        self.assertIs(self.first([big, small], {'1': 3, '2': 1})[0], big)
        self.assertEqual(self.first([big, small], {'1': 3, '2': 1})[1].name, 'C2')   # longest class first

    def test_workers_follow_the_work_left(self):
        a, b, n = job(self.r, 1, [30] * 30), job(self.r, 2, [30] * 10), Counter()
        for _ in range(8): n[self.first([a, b], n)[0].id] += 1
        self.assertEqual((n['1'], n['2']), (6, 2))

    def test_priority_and_job_limit(self):
        a, b = job(self.r, 1, [30] * 10), job(self.r, 2, [30] * 5, 'high')
        self.assertIs(self.first([a, b], {})[0], b); self.assertIs(self.first([a, b], {'1': 1, '2': 1})[0], b)
        b.max = 1; self.assertIs(self.first([a, b], {'1': 1, '2': 1})[0], a)

    def test_large_job_keeps_two_thirds_from_many_small_ones(self):
        """Batch 46 on 2026-12-22: a testAll had 1 worker of 4 while eight one-class jobs had the rest."""
        a, rest, n = job(self.r, 1, [30] * 150), [job(self.r, i, [60]) for i in range(2, 10)], Counter()
        def start(): j, u = q.choose([a, *rest], n, set())[0]; n[j.id] += 1; u.state = 'run'
        for _ in range(4): start()
        self.assertEqual((n['1'], sum(n.values())), (3, 4))
        for _ in range(2): start()
        self.assertEqual((n['1'], sum(n.values())), (4, 6))
        a.prio = 'high'; self.assertEqual([j.id for j, _ in q.choose([a, *rest], n, set())][0], '1')

    def test_high_gets_every_worker(self):
        a, rest, n = job(self.r, 1, [30] * 150, 'high'), [job(self.r, i, [60]) for i in range(2, 10)], Counter()
        for _ in range(8): n[self.first([a, *rest], n)[0].id] += 1
        self.assertEqual(n, {'1': 8})
        low = job(self.r, 20, [900] * 9, 'low'); self.assertIs(q.choose([low, *rest], Counter(), set())[-1][0], low)

    def test_one_worker_takes_turns(self):
        a, b = job(self.r, 1, [30] * 150), job(self.r, 2, [30]); a.served, b.served = 9, 5
        self.assertIs(self.first([a, b], {})[0], b); b.served = 10; self.assertIs(self.first([a, b], {})[0], a)

    def queue(self, free, *jobs):
        """A scheduler that would start fake workers."""
        s = q.Scheduler(self.r); s.free, s.last_add, s.cpu, s.game, s.log = free, 0, 0, None, lambda *a: None
        for j in jobs: j.alone = False; s.jobs[j.id] = j
        old = q.Worker; self.addCleanup(setattr, q, 'Worker', old); q.Worker = lambda j, suite, events: self.worker(j)
        return s

    def worker(self, j, unit=None, ready=False):
        w = q.argparse.Namespace(id=1, job=j, unit=unit, kind='test', suite=0, ready=ready, end=None, born=0, ws=1, private=1, est=2.25, busy=1, grow=lambda: 0, spare=lambda: 0)
        w.retire = lambda why: setattr(w, 'end', why); w.give = lambda u: (setattr(w, 'unit', u), setattr(u, 'state', 'run')); return w

    def test_worker_of_a_lower_priority_makes_room(self):
        a, b = job(self.r, 1, [30] * 5, 'high'), job(self.r, 2, [30] * 5, wt='B'); s = self.queue((9, 20), a, b); w = self.worker(b, ready=True); w.born = time.time()
        s.workers = [w]; s.assign(); self.assertIn('higher priority', w.end); self.assertIs(s.workers[-1].job, a)

    def test_lower_priority_gets_one_worker_when_the_higher_does_not_fit(self):
        a, b, c = job(self.r, 1, [30] * 5, 'high'), job(self.r, 2, [30], 'low', 'B'), job(self.r, 3, [30], 'low', 'C')
        a.spec['suites'][0]['mem'] = 12; s = self.queue((9, 20), a, b, c)
        for _ in range(3): s.last_add = 0; s.assign()
        self.assertEqual(len(s.workers), 1); self.assertIsNot(s.workers[0].job, a)
        a.spec['suites'][0]['mem'] = 2; s.last_add = 0; s.assign(); self.assertIs(s.workers[-1].job, a)

    def test_waiting_big_job_never_holds_back_a_higher_priority(self):
        for prio, goes in (('high', True), ('normal', False)):
            r = os.path.join(self.r, prio); a, b = job(r, 1, [30] * 5, prio), job(r, 2, [30], wt='B')
            b.spec['suites'][0]['mem'] = 12; b.blocked = 1; s = self.queue((9, 20), a, b); s.could_fit = lambda j: True; s.room_soon = lambda: True
            w = self.worker(a, ready=True); s.workers = [w]; s.assign()
            self.assertEqual((w.end is None, len(s.workers)), (goes, 2 if goes else 1))

    def test_nearly_finished_job_keeps_its_worker(self):
        """Job 245 on 2026-12-22 waited over an hour for its last class: larger jobs, then one that waited for memory, took its worker."""
        for done, waits, prio, stay in ((3, 0, 'normal', True), (1, 0, 'normal', False), (3, 1, 'normal', True), (1, 1, 'normal', False), (3, 0, 'high', False)):
            r = os.path.join(self.r, f'{done}{waits}{prio}'); a, b = job(r, 1, [5] * 4), job(r, 2, [30] * 50, prio, 'B')
            for u in a.units[:done]: u.state, u.result = 'done', {}
            s = self.queue((9, 20), a, b); w = self.worker(a, ready=True); s.workers = [w, self.worker(a), self.worker(b)]
            for x in s.workers[1:]: x.unit = q.Unit(0, 'X', 1, True)
            if waits: b.spec['suites'][0]['mem'] = 12; b.blocked = 1; s.workers.pop(); s.could_fit = lambda j: True; s.room_soon = lambda: True
            s.assign(); self.assertEqual(w.end is None, stay, (done, waits, prio, w.end))

    def test_job_that_lost_its_worker_keeps_its_place(self):
        a, b = job(self.r, 1, [30] * 5), job(self.r, 2, [30] * 5); a.served = 99; self.assertIs(self.first([a, b], {})[0], a)

    def test_busy_processor_does_not_keep_a_higher_priority_waiting(self):
        """Job 283 on 2026-12-22 took 12 cores by itself, and nothing else could start."""
        for prio, n in (('high', 2), ('normal', 1)):
            r = os.path.join(self.r, prio); a, b = job(r, 1, [30] * 5, prio), job(r, 2, [30] * 5, wt='B'); s = self.queue((20, 40), a, b); s.cpu = 100; s.workers = [self.worker(b, q.Unit(0, 'X', 1, True))]
            for _ in range(3): s.last_add = 0; s.assign()
            self.assertEqual(len(s.workers), n)

    def test_says_what_a_command_is(self):
        t = lambda *c: q.clear_title(list(c), 'run x')
        self.assertEqual(t('C:\\Git\\bash.EXE', 'C:/s/scan.sh', 'C:/s/n3', 'amount', '3', '42'), 'scan.sh amount 3 42')
        self.assertEqual(t('C:\\j\\java.exe', '-Xmx1700m', '-cp', 'C:\\a;C:\\b', 'com.earthterrain.gen.core.CellStages', '777', '4720,50096'), 'CellStages 777 4720,50096')
        self.assertEqual(t('java.exe', '@build/args', 'a.SegPeek', '8675309', 'build/left/regions'), 'SegPeek 8675309 regions'); self.assertEqual(t('python.exe', 'tools\\riverscan.py'), 'riverscan.py')
        self.assertEqual(t('bash', '-c', 'sleep 5 && ls'), 'sleep 5 && ls'); self.assertEqual(t('bash'), 'run x'); self.assertEqual(len(t('bash', 'x' * 99)), 60)
        d = os.path.join(self.r, '7'); os.makedirs(d); s = {'title': 'run bash', 'worktree': 'A', 'submitted': 1, 'suites': [{'kind': 'tool', 'task': 'bash', 'cmd': ['bash', 'a/scan.sh', '42'], 'mem': 1}]}
        q.write_json(d + '/job.json', s); self.assertEqual(q.Job(d, {}).spec['title'], 'scan.sh 42'); q.write_json(d + '/job.json', {**s, 'title': 'My scan'}); self.assertEqual(q.Job(d, {}).spec['title'], 'My scan')

    def test_nothing_left_to_hand_out_is_no_error(self):
        a = job(self.r, 1, [9]); a.units[0].state = 'run'; self.assertEqual(q.held(a, 1, set()), '')
        a.units[0].state = 'todo'; s = self.queue((9, 20), a); s.workers = [self.worker(a, ready=True)]; s.assign()   # hands out the last class; crashed here
        self.assertEqual(s.workers[0].unit, a.units[0])

    def test_long_job_can_still_be_read_after_many_later_ones(self):
        """Job 135 on 2026-12-22 ended after 30 jobs with higher numbers: its results were removed at once and its commands waited forever."""
        s = q.Scheduler(self.r); os.makedirs(s.p('jobs'))
        for n in range(1, 41):
            d = s.p('jobs', str(n)); os.makedirs(d); q.write_json(d + '/job.json', {'suites': [], 'worktree': 'A'}); q.write_json(d + '/done.json', {'code': 3, 'error': 'x'}); os.utime(d + '/done.json', (1000 + n,) * 2)
        os.utime(s.p('jobs', '1', 'done.json')); q.write_json(s.p('jobs', '2', 'client-1.json'), q.me())   # 1 ended last; somebody still waits for 2
        s.clean(); self.assertEqual({int(n) for n in os.listdir(s.p('jobs'))}, {1, 2} | set(range(12, 41)))
        old, q.bring_copy = q.bring_copy, lambda d: None; self.addCleanup(setattr, q, 'bring_copy', old)
        with contextlib.redirect_stdout(io.StringIO()) as o: self.assertEqual(q.wait_for(self.r, '1'), 3)
        os.remove(s.p('jobs', '1', 'done.json')); os.remove(s.p('jobs', '1', 'job.json'))
        with contextlib.redirect_stdout(io.StringIO()) as o: self.assertEqual(q.wait_for(self.r, '1'), 4)   # gone: says so instead of waiting
        self.assertIn('UNKNOWN', o.getvalue())

    def test_known_classes_count_for_their_usual_peak(self):
        a = job(self.r, 1, [30] * 12); a.spec['suites'][0]['mem'] = 2.4
        for u in a.units[:9]: u.ram = 1.0
        self.assertAlmostEqual(q.need(a, a.units[0]), 1.2); self.assertAlmostEqual(q.need(a, a.units[9]), 2.4)
        def w(u, ws, ran=1):
            x = q.argparse.Namespace(kind='test', job=a, unit=u, ws=ws, est=2.4, ran=ran, born=time.time()); x.grow = lambda: q.Worker.grow(x); x.spare = lambda: q.Worker.spare(x); return x
        self.assertAlmostEqual(q.growth([w(u, 1.0) for u in a.units[:8]]), 8 * 0.2 + 2 * 1.2)   # was 8 * 1.4
        self.assertAlmostEqual(q.growth([w(a.units[9], 1.0)]), 1.4); self.assertAlmostEqual(q.growth([w(None, 1.0)]), 0)
        a.units[0].lost.append('!memory was low (1.0 GB free)'); self.assertAlmostEqual(q.need(a, a.units[0]), 2.4)

    def test_every_job_of_a_batch_goes_first(self):
        """The user, 2026-12-23: batches always take priority, no matter what."""
        wt = os.path.join(self.r, 'wt'); os.makedirs(wt + '/g'); open(wt + '/.git', 'w').write('gitdir: ' + wt + '/g\n'); open(wt + '/g/HEAD', 'w').write('ref: refs/heads/feat/terrain-batch-47\n')
        b = job(self.r, 1, [1], 'low', wt); self.assertEqual(b.prio, 'batch'); self.assertEqual(job(self.r, 2, [1], 'low').prio, 'low')
        a, c = job(self.r, 3, [30] * 150, 'high'), job(self.r, 4, [30] * 9, wt='C')
        self.assertIs(self.first([a, c, b], {})[0], b)
        b = job(self.r, 5, [30] * 9, wt=wt); s = self.queue((9, 20), a, b); s.cpu = 100; s.workers = [self.worker(a, q.Unit(0, 'X', 1, True))]   # a busy processor doesn't matter while others work
        for _ in range(2): s.last_add = 0; s.assign()
        self.assertEqual([w.job.id for w in s.workers], ['3', '5', '5'])
        b.spec['suites'][0]['mem'] = 8; s.workers = []; s.last_add = 0; s.free = (9, 20); s.could_fit = lambda j: True; w = self.worker(a, ready=True); s.workers = [w]   # not enough memory yet: nobody else takes it
        s.free = (6, 20); s.assign(); self.assertTrue(w.end); s.workers = [self.worker(a, q.Unit(0, 'X', 1, True))]; s.last_add = 0; s.assign(); self.assertEqual(len(s.workers), 1)

    def test_worker_only_leaves_its_job_for_a_reason(self):
        a, b, c = job(self.r, 1, [30] * 5), job(self.r, 2, [30] * 6), job(self.r, 3, [30] * 20)
        self.assertTrue(q.stays(a, b, Counter({'1': 1, '2': 1}))); self.assertFalse(q.stays(a, c, Counter({'1': 1, '3': 1}))); self.assertFalse(q.stays(a, b, Counter({'1': 1})))

    def test_same_class_of_a_worktree_never_twice(self):
        a, b = job(self.r, 1, [9]), job(self.r, 2, [9], wt='B')
        self.assertEqual([j for j, _ in q.choose([a, b], Counter(), {('A', 'C0')})], [b])

    def test_says_what_holds_a_job_back(self):
        a = job(self.r, 1, [9]); self.assertEqual(q.held(a, 0, set()), ''); self.assertIn('same worktree', q.held(a, 0, {('A', 'C0')}))
        a.max = 1; self.assertIn('at most 1', q.held(a, 1, set()))

    def test_job_that_waited_long_but_may_not_start_does_not_break_the_queue(self):
        s = q.Scheduler(self.r); a, b = job(self.r, 1, [9]), job(self.r, 2, [9])
        for j in (a, b): j.alone = False; s.jobs[j.id] = j
        a.blocked, a.max, s.free, s.last_add = 1, 0, (4, 9), 0
        s.could_fit = s.room_soon = lambda *j: True   # as when running workers hold the memory
        s.assign(); self.assertIn('memory free', s.why)
        s.jobs.pop('2'); s.assign(); self.assertIn('at most 0', s.why)

    def test_holds_back_only_behind_work_that_ends_soon(self):
        s = q.Scheduler(self.r); w = lambda sec, busy: q.argparse.Namespace(unit=q.Unit(0, 'C', sec, True), busy=busy)
        for sec, busy, soon in ((60, 10, True), (450, 100, False), (450, 400, True), (450, 520, False)):   # the last: later than usual, nobody knows
            s.workers = [w(sec, busy)]; self.assertEqual(s.room_soon(), soon)

    def test_a_tool_counts_for_what_it_uses(self):
        w = lambda **k: q.argparse.Namespace(**{'kind': 'tool', 'est': 3, 'most': 6, 'ws': 0.8, 'peak_ws': 1.0, 'born': 0, **k}); g = q.Worker.grow
        self.assertAlmostEqual(g(w()), 0.75); self.assertAlmostEqual(g(w(born=time.time())), 2.2); self.assertAlmostEqual(g(w(peak_ws=5.9, ws=5.9)), 0.1)

    def test_low_memory_stops_a_test_class_before_a_tool(self):
        s = q.Scheduler(self.r); hit = []; s.stop = lambda w, why, bad: hit.append(w); s.free = (1, 9); w = lambda kind, busy: q.argparse.Namespace(kind=kind, busy=busy, unit=1, end=None)
        s.workers = [w('tool', 5), w('test', 300), w('test', 200)]; s.memory(3); self.assertIs(hit[0], s.workers[2])

    def test_stopped_for_memory_gets_what_was_asked(self):
        j = job(self.r, 1, [9]); j.spec['suites'][0].update(mem=1, asked=6); u = j.units[0]
        self.assertEqual(q.need(j, u), 1); u.lost.append('!memory was low (1.0 GB free)'); self.assertEqual(q.need(j, u), 6)

    def test_unmeasured_tool_starts_with_little(self):
        """On 2026-12-28 scans that asked for 5 to 7 GB and used 2 waited while 13 GB were free."""
        def tool(n, learned, **k):
            d = os.path.join(self.r, str(n)); os.makedirs(d); q.write_json(d + '/job.json', {'title': 'x', 'worktree': 'A', 'submitted': 1, 'suites': [{'kind': 'tool', 'task': 'bash', 'cmd': ['bash'], 'key': 'k', **k}]})
            return q.Job(d, learned)
        j = tool(1, {}, mem=7, asked=7); u = j.units[0]; self.assertEqual(q.need(j, u), q.FIRST)
        u.lost.append('!memory was low (1.0 GB free)'); self.assertEqual(q.need(j, u), 7)
        j = tool(2, {}, mem=1, asked=1); self.assertEqual(q.need(j, j.units[0]), 1)
        j = tool(3, {'cmd k': 5}, mem=6.55, asked=7); self.assertEqual(q.need(j, j.units[0]), 6.55)   # measured before: what it really takes

    def test_class_of_two_tasks_runs_once(self):
        def run(*tasks):
            d = [{'java': 'j', 'workingDir': 'w', 'classpath': ['c'], 'jvmArgs': [f'-Dearth_terrain.testTask={i}', '-Xmx2g'], 'includeTags': [], 'excludeTags': t.get('no', []), 'include': t.get('only', []), 'exclude': []} for i, t in enumerate(tasks)]
            if any('heap' in t for t in tasks): d[0]['jvmArgs'][1] = '-Xmx1g'
            with contextlib.redirect_stdout(io.StringIO()): return [s['classes'] for s in q.drop_twice([{'classes': t['has'].split()} for t in tasks], d)]
        self.assertEqual(run({'has': 'A B', 'only': ['x.chunk.*']}, {'has': 'A B C'}), [['A', 'B'], ['C']])           # testChunk test --slow: the first keeps them
        self.assertEqual(run({'has': 'A B C', 'no': ['slow']}, {'has': 'B D', 'only': ['x.weather.*']}), [['A', 'C'], ['B', 'D']])   # test testWeather: the one with the slow tests
        self.assertEqual(run({'has': 'A'}, {'has': 'A'}), [['A'], []])
        self.assertEqual(run({'has': 'A', 'heap': 1}, {'has': 'A'}), [['A'], ['A']])   # not run the same way: both

    def test_same_command_in_any_worktree(self):
        self.assertEqual(q.command_key(['bash', 'C:\\a\\x/run.sh'], 'C:\\a\\x'), q.command_key(['bash', 'c:/b/run.sh'], 'C:\\b')); self.assertNotEqual(q.command_key(['a', '1'], 'r'), q.command_key(['a', '2'], 'r'))

    def test_memory(self):
        self.assertTrue(q.fits((9, 17), 1, 3, 2.25)); self.assertFalse(q.fits((9, 17), 4, 3, 2.25)); self.assertFalse(q.fits((9, 4), 1, 3, 2.25))

    def test_journal_brings_everything_back(self):
        a = job(self.r, 1, [9, 8, 7, 6])
        a.finish(a.units[0], {'tests': 2, 'failed': 1, 'skipped': 0, 'sec': 1}); a.note(t='start', s=0, c='C1', at=1); a.lose(a.units[2], 'x', True); a.note(t='set', prio='high', max=2)
        with open(a.path('journal.jsonl'), 'a') as f: f.write('{"t": "done", "s": 0, "c": "C')   # cut off by a crash
        b = q.Job(a.dir, {})
        self.assertEqual([(u.state, u.bad) for u in b.units], [('done', 0), ('todo', 0), ('todo', 1), ('todo', 0)]); self.assertEqual((b.prio, b.max), ('high', 2))
        b.finish(b.units[3], {'tests': 1, 'failed': 0, 'skipped': 0, 'sec': 1}); self.assertEqual(q.Job(a.dir, {}).units[3].state, 'done')
        with self.assertRaises(RuntimeError): b.finish(b.units[3], {})

    def test_times_without_slow_tests_are_kept_apart(self):
        d = job(self.r, 1, [9]).dir
        self.assertFalse(q.Job(d, {'fast C0': 3}).units[0].known); self.assertEqual(q.Job(d, {'fast C0': 3, 'all C0': 50}).units[0].sec, 50)

    def test_a_pid_is_not_enough(self):
        self.assertTrue(q.alive(q.me())); self.assertFalse(q.alive({'pid': os.getpid(), 'born': 1})); self.assertFalse(q.alive(None))


if __name__ == '__main__': unittest.main()
