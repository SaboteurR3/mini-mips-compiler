package ge.tsu.minic;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MainTest {

    @TempDir
    Path dir;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    private int main(String input, String... args) {
        return Main.run(args, new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)),
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    private Path program(String source) throws IOException {
        Path file = dir.resolve("p.mini");
        Files.writeString(file, source);
        return file;
    }

    @Test
    void buildWritesTheAssemblyNextToTheProgram() throws IOException {
        Path file = program("print 1");
        assertEquals(0, main("", "build", file.toString()));
        assertTrue(Files.readString(dir.resolve("p.asm")).contains("main:"));
    }

    @Test
    void buildCanWriteElsewhere() throws IOException {
        Path file = program("print 1");
        Path target = dir.resolve("other.asm");
        assertEquals(0, main("", "build", file.toString(), "-o", target.toString()));
        assertTrue(Files.exists(target));
    }

    @Test
    void runPrintsTheProgramOutput() throws IOException {
        assertEquals(0, main("4\n", "run", program("read x\nprint x * x").toString()));
        assertEquals("16", out.toString(StandardCharsets.UTF_8).strip());
    }

    @Test
    void traceShowsEachInstruction() throws IOException {
        assertEquals(0, main("", "run", program("x = 3").toString(), "--trace"));
        String trace = out.toString(StandardCharsets.UTF_8);
        assertTrue(trace.contains("[line 1]   li      $t0, 3"), trace);
        assertTrue(trace.contains("v_x = 3"), trace);
        assertTrue(trace.contains("finished after"), trace);
    }

    @Test
    void compileErrorsExitWith1AndPointAtTheMistake() throws IOException {
        assertEquals(1, main("", "run", program("print y").toString()));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("variable 'y' is used before it gets a value"));
    }

    @Test
    void runtimeErrorsNameTheProgramLine() throws IOException {
        assertEquals(1, main("", "run", program("a = 0\nprint 1 / a").toString()));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("runtime error at line 2 of"), err.toString());
    }

    @Test
    void runAsmRunsAssemblyDirectly() throws IOException {
        Path file = dir.resolve("p.asm");
        Files.writeString(file, "main: li $a0, 9\nli $v0, 1\nsyscall");
        assertEquals(0, main("", "run-asm", file.toString()));
        assertEquals("9", out.toString(StandardCharsets.UTF_8));
    }

    @Test
    void wrongUsageExitsWith2() {
        assertEquals(2, main("", "build"));
        assertEquals(2, main("", "fly", "x.mini"));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("usage"));
    }
}
