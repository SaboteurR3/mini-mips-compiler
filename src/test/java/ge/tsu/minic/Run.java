package ge.tsu.minic;

import ge.tsu.minic.runner.MipsRunner;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;

/** Test helper: compile a program, run it, and return what it printed. */
final class Run {

    private Run() {
    }

    static String program(String source) {
        return program(source, "");
    }

    static String program(String source, String input) {
        return assembly(Compiler.compile(source), input);
    }

    static String assembly(String asm, String input) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8);
        new MipsRunner(asm, new BufferedReader(new StringReader(input)), out).run();
        return bytes.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
