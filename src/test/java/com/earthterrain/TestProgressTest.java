package com.earthterrain;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TestProgressTest {
    @TempDir
    Path dir;

    @Test
    void classesGoFromTodoToRunToDone() throws Exception {
        TestProgress p = new TestProgress(dir.toString(), "demo");
        p.planned("a", "A");
        p.planned("b", "B");
        p.started("a", 1000);
        assertTrue(p.lines(false).containsAll(List.of("run\tA\t1000", "todo\tB")));
        p.finished("a", 3500);
        p.started("not a class", 1);
        List<String> written = Files.readAllLines(dir.resolve("demo-" + ProcessHandle.current().pid() + ".txt"));
        assertTrue(written.containsAll(List.of("task\tdemo", "done\tA\t2500", "todo\tB")), written.toString());
    }

    @Test
    void aFolderThatCannotBeWrittenIsIgnored() throws Exception {
        Path notAFolder = Files.writeString(dir.resolve("file"), "x");
        TestProgress p = new TestProgress(notAFolder.toString(), "demo");
        p.planned("a", "A");
        assertDoesNotThrow(() -> p.started("a", 1000));
        assertDoesNotThrow(() -> new TestProgress(null, "demo").started("a", 1));
    }
}
