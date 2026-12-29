import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamWriter;
import org.junit.platform.engine.DiscoverySelector;
import org.junit.platform.engine.FilterResult;
import org.junit.platform.engine.TestDescriptor;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.Launcher;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.PostDiscoveryFilter;
import org.junit.platform.launcher.TagFilter;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

/**
 * The worker process of tools/testq.py. Compiled per job against the job's own test classpath.
 *
 * <p>{@code discover <config>} prints {@code @@class <name> <tests>} for every class the task would run.
 * {@code serve <config> <xmlFolder>} reads class names from stdin, runs each and answers
 * {@code @@done <name> <tests> <failed> <skipped> <ms> <outOfMemory>}; it ends when stdin closes.
 * The config has one {@code key<TAB>value} per line: dir, includeTag, excludeTag, include, exclude, only.
 */
public final class TestWorker {
    private static final int MAX_OUTPUT = 4 << 20;
    private static final PrintStream OUT = new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);
    private static final Map<String, List<String>> CONFIG = new TreeMap<>();

    public static void main(String[] a) throws Exception {
        for (String l : Files.readAllLines(Path.of(a[1]))) {
            String[] p = l.split("\t", 2);
            if (p.length == 2) CONFIG.computeIfAbsent(p[0], k -> new ArrayList<>()).add(p[1]);
        }
        Launcher launcher = LauncherFactory.create(); // finds the project's own listeners, as Gradle does
        try {
            if (a[0].equals("discover")) discover(launcher);
            else serve(launcher, Path.of(a[2]));
        } catch (Throwable t) {
            t.printStackTrace(System.err);
            System.err.flush();
            Runtime.getRuntime().halt(70);
        }
        System.exit(0);
    }

    private static List<String> config(String key) {
        return CONFIG.getOrDefault(key, List.of());
    }

    private static void discover(Launcher launcher) throws IOException {
        List<DiscoverySelector> all = new ArrayList<>();
        for (String d : config("dir")) {
            Path root = Path.of(d);
            if (!Files.isDirectory(root)) continue;
            List<Path> files;
            try (Stream<Path> s = Files.walk(root)) {
                files = s.filter(p -> p.toString().endsWith(".class")).sorted().toList();
            }
            for (Path f : files) {
                String name = root.relativize(f).toString().replace('\\', '.').replace('/', '.');
                name = name.substring(0, name.length() - 6);
                if (name.endsWith("module-info") || name.endsWith("package-info")) continue;
                try {
                    Class<?> c = Class.forName(name, false, TestWorker.class.getClassLoader());
                    c.getDeclaredMethods(); // JUnit needs them; a missing class shows here
                    all.add(DiscoverySelectors.selectClass(c));
                } catch (Throwable t) {
                    OUT.println("@@broken\t" + name + "\t" + t);
                }
            }
        }
        Map<String, Integer> found = new TreeMap<>();
        TestPlan plan = launcher.discover(request(all));
        for (TestIdentifier engine : plan.getRoots())
            for (TestIdentifier c : plan.getChildren(engine)) {
                int n = (int) plan.getDescendants(c).stream().filter(t -> t.isTest() || t.getSource().orElse(null) instanceof MethodSource).count();
                if (c.getSource().orElse(null) instanceof ClassSource s) found.merge(s.getClassName(), n, Integer::sum);
                else OUT.println("@@broken\t" + c.getUniqueId() + "\tnot a test class");
            }
        found.forEach((c, n) -> OUT.println("@@class\t" + c + "\t" + n));
        OUT.println("@@end\t" + found.size());
    }

    private static LauncherDiscoveryRequest request(List<? extends DiscoverySelector> what) {
        LauncherDiscoveryRequestBuilder b = LauncherDiscoveryRequestBuilder.request().selectors(what);
        if (!config("includeTag").isEmpty()) b.filters(TagFilter.includeTags(config("includeTag")));
        if (!config("excludeTag").isEmpty()) b.filters(TagFilter.excludeTags(config("excludeTag")));
        List<Pattern[]> include = patterns("include"), exclude = patterns("exclude"), only = patterns("only");
        if (!include.isEmpty() || !exclude.isEmpty() || !only.isEmpty())
            b.filters((PostDiscoveryFilter) d -> FilterResult.includedIf(
                    (include.isEmpty() || matches(include, d)) && (only.isEmpty() || matches(only, d)) && (exclude.isEmpty() || !matches(exclude, d))));
        return b.build();
    }

    /** Gradle's rule: a pattern that starts with a capital is about the simple class name, any other about the full one. */
    private static List<Pattern[]> patterns(String key) {
        List<Pattern[]> out = new ArrayList<>();
        for (String p : config(key)) {
            StringBuilder r = new StringBuilder();
            for (String part : p.split("\\*", -1)) r.append(r.length() == 0 && part.isEmpty() && !p.startsWith("*") ? "" : Pattern.quote(part)).append(".*");
            r.setLength(r.length() - 2);
            Pattern x = Pattern.compile(r.toString());
            out.add(!p.isEmpty() && Character.isUpperCase(p.charAt(0)) ? new Pattern[] {x, null} : new Pattern[] {null, x});
        }
        return out;
    }

    private static boolean matches(List<Pattern[]> patterns, TestDescriptor d) {
        if (!(d.getSource().orElse(null) instanceof MethodSource m)) return true; // JUnit asks for the tests in it
        // A test in a @Nested class also belongs to the classes around it.
        for (String full = m.getClassName(); ; full = full.substring(0, full.lastIndexOf('$'))) {
            String simple = full.substring(full.lastIndexOf('.') + 1);
            for (Pattern[] p : patterns) {
                Pattern x = p[0] != null ? p[0] : p[1];
                String c = p[0] != null ? simple : full;
                if (x.matcher(c).matches() || x.matcher(c + "." + m.getMethodName()).matches()) return true;
            }
            if (full.lastIndexOf('$') < 0) return false;
        }
    }

    private static void serve(Launcher launcher, Path xml) throws Exception {
        Files.createDirectories(xml);
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        Capture out = new Capture(), err = new Capture();
        PrintStream realOut = System.out, realErr = System.err;
        OUT.println("@@ready");
        for (String name; (name = in.readLine()) != null; ) {
            if (name.isBlank()) continue;
            out.reset();
            err.reset();
            System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
            System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8));
            Results r = new Results(name);
            long t = System.nanoTime();
            Instant at = Instant.now();
            try {
                Class<?> c = Class.forName(name, false, TestWorker.class.getClassLoader());
                launcher.execute(request(List.of(DiscoverySelectors.selectClass(c))), r);
            } catch (Throwable e) {
                r.fail("could not run", e, 0);
            } finally {
                System.setOut(realOut);
                System.setErr(realErr);
            }
            long ms = (System.nanoTime() - t) / 1_000_000;
            if (r.cases.isEmpty()) r.fail("no tests", new IllegalStateException("The class was on the list, but ran no test"), 0);
            write(xml, r, at, ms, out.text(), err.text());
            System.gc(); // gives memory back, so the next class counts for its own use only
            OUT.println("@@done\t" + name + "\t" + r.cases.size() + "\t" + r.failed + "\t" + r.skipped + "\t" + ms + "\t" + r.outOfMemory);
        }
    }

    private record Case(String name, long ms, Throwable failure, String skipped) {}

    private static final class Results implements TestExecutionListener {
        final String name;
        final List<Case> cases = new ArrayList<>();
        final Map<String, Long> started = new LinkedHashMap<>();
        TestPlan plan;
        int failed, skipped;
        boolean outOfMemory;

        Results(String name) {
            this.name = name;
        }

        @Override
        public void testPlanExecutionStarted(TestPlan p) {
            plan = p;
        }

        @Override
        public synchronized void executionStarted(TestIdentifier id) {
            started.put(id.getUniqueId(), System.nanoTime());
        }

        @Override
        public synchronized void executionSkipped(TestIdentifier id, String reason) {
            if (id.isTest()) skip(id, reason);
            else for (TestIdentifier d : plan.getDescendants(id)) if (d.isTest()) skip(d, reason);
        }

        private void skip(TestIdentifier id, String reason) {
            skipped++;
            cases.add(new Case(nameOf(id), 0, null, reason == null ? "" : reason));
        }

        @Override
        public synchronized void executionFinished(TestIdentifier id, TestExecutionResult result) {
            long ms = (System.nanoTime() - started.getOrDefault(id.getUniqueId(), System.nanoTime())) / 1_000_000;
            Throwable t = result.getThrowable().orElse(null);
            switch (result.getStatus()) {
                case SUCCESSFUL -> {
                    if (id.isTest()) cases.add(new Case(nameOf(id), ms, null, null));
                }
                case ABORTED -> skip(id, t == null ? "aborted" : String.valueOf(t.getMessage()));
                case FAILED -> fail(id.isTest() ? nameOf(id) : "initializationError", t == null ? new AssertionError("failed") : t, ms);
            }
        }

        /** The name Gradle writes: a repeated or generated test by what it shows, any other by its method. */
        private static String nameOf(TestIdentifier id) {
            String type = id.getUniqueIdObject().getLastSegment().getType();
            return type.equals("test-template-invocation") || type.equals("dynamic-test") ? id.getDisplayName() : id.getLegacyReportingName();
        }

        synchronized void fail(String test, Throwable t, long ms) {
            failed++;
            for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) outOfMemory |= c instanceof OutOfMemoryError;
            cases.add(new Case(test, ms, t, null));
        }
    }

    /** Same file name and shape as Gradle's, so check.ps1 and progress.ps1 -SaveTimes read both. */
    private static void write(Path folder, Results r, Instant at, long ms, String out, String err) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        XMLStreamWriter w = XMLOutputFactory.newInstance().createXMLStreamWriter(b, "UTF-8");
        w.writeStartDocument("UTF-8", "1.0");
        w.writeCharacters("\n");
        w.writeStartElement("testsuite");
        String[] suite = {"name", r.name, "tests", "" + r.cases.size(), "skipped", "" + r.skipped, "failures", "" + r.failed, "errors", "0",
                "timestamp", at.toString(), "hostname", "testq", "time", "" + ms / 1000.0};
        for (int i = 0; i < suite.length; i += 2) w.writeAttribute(suite[i], suite[i + 1]);
        for (Case c : r.cases) {
            w.writeCharacters("\n  ");
            w.writeStartElement("testcase");
            w.writeAttribute("name", clean(c.name));
            w.writeAttribute("classname", r.name);
            w.writeAttribute("time", "" + c.ms / 1000.0);
            if (c.skipped != null) w.writeEmptyElement("skipped");
            if (c.failure != null) {
                StringWriter s = new StringWriter();
                c.failure.printStackTrace(new PrintWriter(s, true));
                w.writeStartElement("failure");
                w.writeAttribute("message", clean(c.failure.toString()));
                w.writeAttribute("type", c.failure.getClass().getName());
                w.writeCharacters(clean(s.toString()));
                w.writeEndElement();
            }
            w.writeEndElement();
        }
        for (String[] s : new String[][] {{"system-out", out}, {"system-err", err}}) {
            w.writeCharacters("\n  ");
            w.writeStartElement(s[0]);
            w.writeCharacters(clean(s[1]));
            w.writeEndElement();
        }
        w.writeCharacters("\n");
        w.writeEndElement();
        w.writeEndDocument();
        w.close();
        Path f = folder.resolve("TEST-" + r.name + ".xml"), tmp = folder.resolve(r.name + ".tmp");
        Files.write(tmp, b.toByteArray());
        Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Without the characters XML does not allow. */
    private static String clean(String s) {
        StringBuilder b = null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 32 && c < 0xD800 || c == '\n' || c == '\t' || c == '\r' || c >= 0xE000 && c < 0xFFFE) {
                if (b != null) b.append(c);
            } else {
                if (b == null) b = new StringBuilder(s.length()).append(s, 0, i);
                b.append('?');
            }
        }
        return b == null ? s : b.toString();
    }

    /** What a class printed, cut off when it is very long. */
    private static final class Capture extends OutputStream {
        private final ByteArrayOutputStream kept = new ByteArrayOutputStream();

        @Override
        public synchronized void write(int c) {
            if (kept.size() < MAX_OUTPUT) kept.write(c);
        }

        @Override
        public synchronized void write(byte[] b, int off, int len) {
            if (kept.size() < MAX_OUTPUT) kept.write(b, off, len);
        }

        synchronized void reset() {
            kept.reset();
        }

        synchronized String text() {
            return kept.toString(StandardCharsets.UTF_8);
        }
    }
}
