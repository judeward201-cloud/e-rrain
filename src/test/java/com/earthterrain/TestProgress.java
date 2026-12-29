package com.earthterrain;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;

/**
 * Writes how far a test run is, for {@code tools/progress.ps1}. It only watches: it never changes which tests run, and
 * a file that can't be written is ignored. Each test process has its own file, {@code <task>-<pid>.txt}, in the folder
 * named by the system property {@code earth_terrain.testProgress} (build/test-progress); without it nothing is written.
 *
 * <p>Lines are tab separated: {@code task}, {@code pid}, {@code started}, {@code tests}, {@code failed}, {@code end},
 * then one per test class: {@code todo name}, {@code run name startMs} or {@code done name tookMs}.
 */
public final class TestProgress implements TestExecutionListener {
    private static final class Entry {
        final String name;
        long start, took = -1;

        Entry(String name) {
            this.name = name;
        }
    }

    private final Path file;
    private final String task;
    private final long started = System.currentTimeMillis();
    private final Map<String, Entry> classes = new LinkedHashMap<>();
    private int tests, failed;

    /** Used by JUnit (META-INF/services). */
    public TestProgress() {
        this(System.getProperty("earth_terrain.testProgress"), System.getProperty("earth_terrain.testTask", "test"));
    }

    TestProgress(String folder, String task) {
        this.task = task;
        file = folder == null ? null : Path.of(folder, task + "-" + ProcessHandle.current().pid() + ".txt");
    }

    @Override
    public synchronized void testPlanExecutionStarted(TestPlan plan) {
        if (file == null) return;
        for (TestIdentifier engine : plan.getRoots())
            for (TestIdentifier c : plan.getChildren(engine)) planned(c.getUniqueId(), c.getLegacyReportingName());
        write(false);
    }

    @Override
    public synchronized void executionStarted(TestIdentifier id) {
        started(id.getUniqueId(), System.currentTimeMillis());
    }

    @Override
    public synchronized void executionSkipped(TestIdentifier id, String reason) {
        finished(id.getUniqueId(), System.currentTimeMillis());
    }

    @Override
    public synchronized void executionFinished(TestIdentifier id, TestExecutionResult result) {
        if (id.isTest()) tests++;
        if (result.getStatus() == TestExecutionResult.Status.FAILED) failed++;
        finished(id.getUniqueId(), System.currentTimeMillis());
    }

    @Override
    public synchronized void testPlanExecutionFinished(TestPlan plan) {
        write(true);
    }

    void planned(String id, String name) {
        classes.putIfAbsent(id, new Entry(name));
    }

    void started(String id, long now) {
        Entry e = classes.get(id);
        if (e == null) return;
        e.start = now;
        write(false);
    }

    void finished(String id, long now) {
        Entry e = classes.get(id);
        if (e == null) return;
        e.took = e.start == 0 ? 0 : now - e.start;
        write(false);
    }

    List<String> lines(boolean end) {
        List<String> out = new ArrayList<>(List.of("task\t" + task, "pid\t" + ProcessHandle.current().pid(),
                "started\t" + started, "tests\t" + tests, "failed\t" + failed));
        if (end) out.add("end\t" + System.currentTimeMillis());
        for (Entry e : classes.values())
            out.add(e.took >= 0 ? "done\t" + e.name + "\t" + e.took : e.start > 0 ? "run\t" + e.name + "\t" + e.start : "todo\t" + e.name);
        return out;
    }

    /** Written beside the file and moved over it, so a reader never sees half of it. */
    private void write(boolean end) {
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(tmp, lines(end));
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            // Only a progress bar: the tests go on without it.
        }
    }
}
