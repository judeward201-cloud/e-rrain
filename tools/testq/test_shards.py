"""Checks sharing out, merging, comparing and the GitHub client, without GitHub or Gradle: python tools/testq/test_shards.py"""
import contextlib, io, json, os, re, shutil, subprocess, sys, tempfile, unittest
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); sys.dont_write_bytecode = True
import github as gh, shards as s

A, SHA = 'org.junit.jupiter.api', 'a' * 40
RULES = 'vault/Reference/Biomes/biome-rules.json'
STUBS = {'Test': 'METHOD', 'Nested': 'TYPE', 'Tag': 'TYPE, java.lang.annotation.ElementType.METHOD'}
CODE = {'Plain': 'class Plain { long big = 5000000000L; double d = 1.5; @Deprecated int f; @Test void a() {} }',
        'SlowAll': '@Tag("slow") class SlowAll { @Test void a() {} }',
        'SlowMethod': 'class SlowMethod { @Tag("slow") @Test void a() {} }',
        'Mixed': 'class Mixed { @Tag("slow") @Test void a() {} @Test void b() {} }',
        'Child': 'class Child extends SlowAll { }',
        'Base': 'abstract class Base { @Test void a() {} }',
        'FromBase': 'class FromBase extends Base { }',
        'Gone': 'class Gone extends Plain { void a() {} }',
        'Outer': 'class Outer { @Nested class In { @Test void a() {} } }',
        'Helper': 'class Helper { static class Inner { @Test void a() {} } /* @Test */ void a() {} }'}


def xml(folder, name, cases, sec=1.0):
    os.makedirs(folder, exist_ok=True)
    body = ''.join(f'<testcase name="{n}" classname="{name}" time="0.1">' + {'passed': '', 'skipped': '<skipped/>', 'failed': '<failure message="expected 1&#10;second line">stack</failure>'}[how] + '</testcase>' for n, how in cases)
    with open(os.path.join(folder, f'TEST-{name}.xml'), 'w', encoding='utf-8') as f: f.write(f'<testsuite name="{name}" time="{sec}">{body}</testsuite>')


class Temp(unittest.TestCase):
    def setUp(self): t = tempfile.TemporaryDirectory(); self.addCleanup(t.cleanup); self.t = t.name


class Find(Temp):
    @unittest.skipUnless(shutil.which('javac'), 'no javac')
    def test_compiled_and_source_classes(self):
        src, out = os.path.join(self.t, 'src'), os.path.join(self.t, 'out')
        for n, target in STUBS.items():
            d = os.path.join(self.t, 'stub', *A.split('.')); os.makedirs(d, exist_ok=True)
            inherited = '@java.lang.annotation.Inherited ' if n == 'Tag' else ''
            with open(os.path.join(d, n + '.java'), 'w') as f:
                f.write(f'package {A}; {inherited}@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface {n} {{ {"String value();" if n == "Tag" else ""} }}')
        os.makedirs(os.path.join(src, 'p'))
        for n, c in CODE.items():
            with open(os.path.join(src, 'p', n + '.java'), 'w') as f: f.write(f'package p;\nimport {A}.*;\n' + c.replace('{ ', '{\n').replace('@Test', '\n@Test'))
        subprocess.run(['javac', '-d', out, '-sourcepath', os.pathsep.join([src, os.path.join(self.t, 'stub')]), *(os.path.join(src, 'p', n + '.java') for n in CODE)], check=True)
        self.assertEqual(s.test_classes(out), ['p.' + n for n in ('Child', 'FromBase', 'Mixed', 'Outer', 'Plain', 'SlowAll', 'SlowMethod')])
        self.assertEqual(s.test_classes(out, {'slow'}), ['p.' + n for n in ('FromBase', 'Mixed', 'Outer', 'Plain')])
        self.assertTrue({'p.Plain', 'p.SlowAll', 'p.Mixed'} <= set(s.source_classes(src))); self.assertNotIn('p.Base', s.source_classes(src))
        quick = s.source_classes(src, {'slow'}); self.assertIn('p.Plain', quick); self.assertNotIn('p.SlowAll', quick)   # `test` leaves these out: not missing


class Split(unittest.TestCase):
    def test_every_class_once_and_even(self):
        times = {f'C{i}': float(i % 40) for i in range(160)}; classes = list(times) + ['New1', 'New2']
        for n in (1, 2, 5, 10):
            x = s.split(classes, times, n)
            self.assertEqual(sorted(c for y in x for c in y), sorted(classes)); self.assertEqual(x, s.split(classes[::-1], times, n))
            load = [sum(times.get(c, s.UNKNOWN_SEC) for c in y) for y in x]; self.assertLess(max(load) - min(load), 41)

    def test_unknown_class_counts(self): self.assertEqual(s.split(['Long', 'New', 'Short'], {'Long': 31, 'Short': 2}, 2), [['Long'], ['New', 'Short']])
    def test_more_machines_than_classes(self): self.assertEqual(s.split(['A'], {}, 3), [['A'], [], []])
    def test_forks(self): self.assertEqual([s.forks(2, 7.8), s.forks(4, 15.6), s.forks(4, 7.8), s.forks(1, 3)], [2, 3, 2, 1])


class Merge(Temp):
    def shard(self, i, plan, n=2, classes=('A', 'B', 'C'), exit=0, results=None, **more):
        d = os.path.join(self.t, f'shard-{i}'); os.makedirs(d)
        with open(os.path.join(d, 'shard.json'), 'w') as f: json.dump({'task': 'testAll', 'shard': i, 'of': n, 'classes': list(classes), 'plan': plan, 'exit': exit, 'errors': [], 'stage': 'test', **more}, f)
        for c, cases in (results if results is not None else {c: [('a()', 'passed')] for c in plan}).items(): xml(os.path.join(d, 'xml'), c, cases)

    def result(self, n=2, sources=('A', 'B')): return s.merge(self.t, 'testAll', n, sources)
    def is_wrong(self, *texts):
        r = self.result(); self.assertFalse(r['ok'])
        for t in texts: self.assertTrue(any(t in w for w in r['wrong']), (t, r['wrong']))
        return r

    def test_good(self):
        self.shard(1, ['A']); self.shard(2, ['B', 'C']); r = self.result()
        self.assertTrue(r['ok'], r); self.assertEqual((r['tests'], r['done'], r['classes']), (3, 3, 3)); self.assertIn('passed', s.summary(r))

    def test_failure_is_shown(self):
        self.shard(1, ['A'], exit=1, results={'A': [('a()', 'failed'), ('b()', 'skipped')]}); self.shard(2, ['B', 'C']); r = self.result()
        self.assertEqual((r['ok'], r['wrong'], r['failed'], r['skipped']), (False, [], 1, 1)); self.assertEqual(s.lines(r), ['  FAIL A.a(): expected 1'])

    def test_missing_class(self): self.shard(1, ['A']); self.shard(2, ['B', 'C'], results={'B': [('a()', 'passed')]}); self.is_wrong('C has no result')
    def test_two_results(self): self.shard(1, ['A', 'B']); self.shard(2, ['B', 'C']); self.is_wrong('B has 2 results', 'B was given to 2 machines')
    def test_missing_machine(self): self.shard(1, ['A']); self.is_wrong('machine 2 of 2 left no result', 'B has no result')
    def test_nothing_at_all(self): self.assertFalse(self.result()['ok'])
    def test_not_on_the_list(self): self.shard(1, ['A'], results={'A': [('a()', 'passed')], 'X': [('a()', 'passed')]}); self.shard(2, ['B', 'C']); self.is_wrong('X has a result but is not on the list')
    def test_only_in_the_sources(self): self.shard(1, ['A']); self.shard(2, ['B', 'C']); self.assertIn('Z has tests in the sources but is not on the list', self.result(sources=['Z'])['wrong'])
    def test_gradle_failed_without_a_failure(self): self.shard(1, ['A'], exit=1); self.shard(2, ['B', 'C']); self.is_wrong('Gradle failed on machine 1')
    def test_stopped_halfway(self): self.shard(1, ['A'], exit=None); self.shard(2, ['B', 'C']); self.is_wrong('machine 1 stopped')
    def test_different_lists(self): self.shard(1, ['A']); self.shard(2, ['B', 'C'], classes=('A', 'B', 'C', 'D')); self.is_wrong('different test classes', 'D has no result')
    def test_empty_result(self): self.shard(1, ['A'], results={'A': []}); self.shard(2, ['B', 'C']); self.is_wrong('A has a result without tests')
    def test_compile_error(self):
        for i in (1, 2): self.shard(i, [], classes=(), exit=1, stage='compile', errors=['X.java:3: error: no'])
        r = self.is_wrong('X.java:3'); self.assertFalse(r['started']); self.assertEqual(len(r['wrong']), 1)
    def test_nested_result_belongs_to_its_class(self):
        self.shard(1, ['A'], results={'A$In': [('a()', 'passed')]}); self.shard(2, ['B', 'C']); self.assertTrue(self.result()['ok'])


class Compare(Temp):
    def test_differences(self):
        a, b = os.path.join(self.t, 'a'), os.path.join(self.t, 'b')
        xml(a, 'A', [('same()', 'passed'), ('gone()', 'passed'), ('other()', 'passed'), ('twice()', 'passed'), ('twice()', 'passed')]); xml(b, 'A', [('same()', 'passed'), ('new()', 'passed'), ('other()', 'failed'), ('twice()', 'passed')])
        self.assertEqual(s.compare(a, b)[:3], (['A.gone()'], ['A.new()'], [('A.other()', 'passed', 'failed'), ('A.twice()', 'passed passed', 'passed')]))
        with contextlib.redirect_stdout(io.StringIO()): self.assertEqual([s.main(['compare', a, b]), s.main(['compare', a, a]), s.main(['compare', a, self.t])], [1, 0, 2])


class Fake:
    def __init__(self, runs=(), dirty='', ends='success'): self.list, self.dirty, self.ends, self.did = list(runs), dirty, ends, []
    def git(self, *a): return {'status': self.dirty}[a[0]]
    def tree(self, commit=None): return 't'
    def commit(self, tree): return SHA
    def runs(self, sha): return list(self.list)
    def api(self, path): self.did.append('look'); return {**self.list[-1], 'status': 'completed', 'conclusion': self.ends}
    def start(self, sha, task, machines, classes=()): self.did.append('start'); self.list.append(run(9, status='queued', conclusion=None))
    def forget(self, sha): self.did.append('forget')


def run(i, title='testAll on 5', sha=SHA, status='completed', conclusion='success'): return {'id': i, 'head_sha': sha, 'event': 'workflow_dispatch', 'display_title': title, 'status': status, 'conclusion': conclusion, 'html_url': f'u{i}'}


class Client(Temp):
    def go(self, fake, **k):
        old, used = gh.report, []; gh.report = lambda g, root, task, r: used.append(r['id']) or 0
        try:
            with contextlib.redirect_stdout(io.StringIO()): gh.github(self.t, 'testAll', '5', client=fake, sleep=lambda x: None, **k)
        finally: gh.report = old
        return used, fake.did

    def test_new_run(self): self.assertEqual(self.go(Fake()), ([9], ['start', 'look', 'forget']))
    def test_finished_run_is_used(self): self.assertEqual(self.go(Fake([run(3)])), ([3], ['forget']))
    def test_running_one_is_used(self): self.assertEqual(self.go(Fake([run(3, status='in_progress', conclusion=None)])), ([3], ['look', 'forget']))
    def test_others_do_not_count(self): self.assertEqual(self.go(Fake([run(1, 'test on 5'), run(2, sha='b' * 40), run(3, conclusion='cancelled')]))[0], [9])
    def test_again(self): self.assertEqual(self.go(Fake([run(3)]), again=True)[0], [9])
    def test_uncommitted(self):
        with self.assertRaises(SystemExit) as e: self.go(Fake(dirty=' M x'))
        self.assertIn('NOT STARTED', e.exception.code)


class Public(Temp):
    """What is sent can be read by anybody."""
    def kinds(self, text, name='src/A.java', words=('jane', 'C:\\Users\\jane')): return [k for _, k in gh.personal(name, text if isinstance(text, bytes) else text.encode(), words)]

    def test_finds_personal_things(self):
        self.assertEqual(self.kinds('// by Jane, 2026'), ['a private word']); self.assertEqual(self.kinds('x', name='src/jane.txt'), ['a private word'])
        self.assertEqual(self.kinds(b'\x89PNG\0\0 Author Jane \0'), ['a private word'])
        self.assertEqual(self.kinds('mail some.one' + '@' + 'web.org'), ['an email address']); self.assertEqual(self.kinds('t = "gh' + 'p_' + 'a1' * 15 + '"'), ['a key'])

    def test_lets_the_rest_through(self): self.assertEqual(self.kinds('janet and noreply@anthropic.com, 1+me@users.noreply.github.com, @Override, a@b'), [])

    def test_the_word_itself_is_not_shown(self): self.assertNotIn('jane', str(gh.personal('src/A.java', b'jane', ('jane',))).lower())

    def repo(self):
        def g(*a): return subprocess.run(['git', '-c', 'user.name=x', '-c', 'user.email=x@example.com', *a], cwd=self.t, capture_output=True, text=True, check=True).stdout.strip()
        g('init', '-q', '-b', 'main')
        for f, t in (('src/A.java', 'a'), ('TASKS.md', 'plans'), ('vault/N.md', 'notes'), ('vault/Reference/Biomes/biome-rules.json', '{}'), ('gradlew', 'x'), ('.gitignore', 'build/\n')):
            os.makedirs(os.path.dirname(os.path.join(self.t, f)) or self.t, exist_ok=True)
            with open(os.path.join(self.t, f), 'w') as o: o.write(t)
        g('add', '-A'); g('commit', '-qm', 'one'); return g

    def test_only_what_tests_need(self):
        g = self.repo(); c = gh.Client(self.t)
        for f in ('src/New.java', 'private-notes.txt', 'build/x'):
            os.makedirs(os.path.dirname(os.path.join(self.t, f)) or self.t, exist_ok=True)
            with open(os.path.join(self.t, f), 'w') as o: o.write('n')
        self.assertEqual(g('ls-tree', '-r', '--name-only', c.tree()).split(), ['.gitignore', 'gradlew', 'src/A.java', 'src/New.java', RULES])
        self.assertEqual(g('ls-tree', '-r', '--name-only', c.tree('HEAD')).split(), ['.gitignore', 'gradlew', 'src/A.java', RULES])
        self.assertEqual(g('status', '--porcelain').splitlines(), ['?? private-notes.txt', '?? src/New.java'])   # nothing staged

    def test_nothing_without_the_list_or_with_a_private_word(self):
        g = self.repo(); c = gh.Client(self.t); base = g('commit-tree', c.tree('HEAD'), '-m', 'x')
        with open(os.path.join(self.t, 'src', 'B.java'), 'w') as o: o.write('// zebrafish')
        with self.assertRaisesRegex(RuntimeError, 'testq-private'): c.check(base, c.tree())
        with open(os.path.join(self.t, '.git', 'testq-private.txt'), 'w') as o: o.write('Zebrafish\n')
        with self.assertRaisesRegex(RuntimeError, 'a private word in src/B.java'): c.check(base, c.tree())
        os.remove(os.path.join(self.t, 'src', 'B.java')); c.check(base, c.tree())


class Times(Temp):
    def test_a_small_run_does_not_shrink_the_next(self):
        """Three measured classes made the next testAll run on one machine (2026-12-29)."""
        os.makedirs(os.path.join(self.t, 'tools'))
        for f, rows in (('test-times.tsv', {f'C{i}': 100 for i in range(40)}), ('test-times-github.tsv', {'C1': 300, 'New': 5})):
            with open(os.path.join(self.t, 'tools', f), 'w') as o: o.writelines(f'{c}\t{n}\n' for c, n in rows.items())
        t = s.all_times(self.t); self.assertEqual((len(t), t['C1'], t['C2'], t['New']), (41, 300, 100, 5)); self.assertEqual(gh.machines_for(self.t, 'testAll'), '10')
        self.assertEqual(gh.machines_for(self.t, 'testAll', ['C2', 'New']), '1')


class Chosen(unittest.TestCase):
    def test_all_or_the_named(self):
        self.assertEqual(s.chosen(['a.A', 'a.B'], ''), ['a.A', 'a.B']); self.assertEqual(s.chosen(['a.A', 'a.B'], 'a.B a.B'), ['a.B'])
        for bad in ('a.C', '--tests', 'a;b'):
            with self.assertRaises(SystemExit): s.chosen(['a.A'], bad)


class Workflows(unittest.TestCase):
    def test_safety_rules(self):
        d = os.path.join(s.ROOT, '.github', 'workflows')
        for f in os.listdir(d):
            with open(os.path.join(d, f), encoding='utf-8') as x: t = x.read()
            with self.subTest(f):
                for u in re.findall(r'uses:\s*(\S+)', t): self.assertRegex(u, r'^[\w./-]+@[0-9a-f]{40}$')
                self.assertIn('permissions:\n  contents: read\n', t); self.assertNotRegex(t, r'pull_request|secrets\.|self-hosted|: write')
                self.assertEqual(len(re.findall(r'runs-on:', t)), len(re.findall(r'^    timeout-minutes:', t, re.M))); self.assertIn('concurrency:', t)
                for l in re.findall(r'run: .*', t): self.assertNotIn('${{', l)
                self.assertEqual(t.count('gradle/actions/setup-gradle@'), t.count("cache-read-only: ${{ github.ref != 'refs/heads/main' }}"))

    def test_machine_lists(self):
        with open(os.path.join(s.ROOT, '.github', 'workflows', 'tests.yml'), encoding='utf-8') as x: t = x.read()
        lists = json.loads(re.search(r"fromJSON\('(.*?)'\)", t)[1]); self.assertEqual(lists, {k: list(range(1, int(k) + 1)) for k in lists})
        self.assertEqual(re.findall(r"'(\d+)'", re.search(r"options: \[('1'.*)\]", t)[1]), list(lists))


if __name__ == '__main__': unittest.main()
