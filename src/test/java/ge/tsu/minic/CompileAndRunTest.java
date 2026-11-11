package ge.tsu.minic;

import ge.tsu.minic.runner.MipsError;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The compiler's output, executed: the program must print what it means. */
class CompileAndRunTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "1 + 2 * 3         | 7",
            "(1 + 2) * 3       | 9",
            "10 - 4 - 3        | 3",
            "7 / 2             | 3",
            "-7 / 2            | -3",
            "7 % 3             | 1",
            "-7 % 3            | -1",
            "-(2 + 3)          | -5",
            "100000 + 70000    | 170000",
            "5 - 40000         | -39995",
            "3 < 5             | 1",
            "5 <= 5            | 1",
            "5 > 5             | 0",
            "5 >= 6            | 0",
            "4 == 4            | 1",
            "4 != 4            | 0",
            "2 and 3           | 1",
            "2 and 0           | 0",
            "0 or 7            | 1",
            "0 or 0            | 0",
            "not 0             | 1",
            "not 9             | 0",
            "1 + (2 * (3 + (4 * (5 + 6)))) | 95",
    })
    void calculatesLikeMips(String expression, String expected) {
        assertEquals(expected + "\n", Run.program("print " + expression));
    }

    @Test
    void printsSeveralItemsWithSpaces() {
        assertEquals("x is 5 and twice that is 10\n",
                Run.program("x = 5\nprint \"x is\", x, \"and twice that is\", x * 2"));
    }

    @Test
    void printsEscapedText() {
        assertEquals("a\tb \"quoted\"\nnext\n", Run.program("print \"a\\tb \\\"quoted\\\"\\nnext\""));
    }

    @Test
    void picksTheRightBranch() {
        String program = """
                read n
                if n < 0 then
                  print "negative"
                elif n == 0 then
                  print "zero"
                elif n < 10 then
                  print "small"
                else
                  print "big"
                end
                """;
        assertEquals("negative\n", Run.program(program, "-3"));
        assertEquals("zero\n", Run.program(program, "0"));
        assertEquals("small\n", Run.program(program, "7"));
        assertEquals("big\n", Run.program(program, "42"));
    }

    @Test
    void runsNestedLoops() {
        String program = """
                i = 1
                while i <= 3 do
                  j = 1
                  while j <= i do
                    print i, j
                    j = j + 1
                  end
                  i = i + 1
                end
                """;
        assertEquals("1 1\n2 1\n2 2\n3 1\n3 2\n3 3\n", Run.program(program));
    }

    @Test
    void skipsALoopWhoseConditionIsFalseAtOnce() {
        assertEquals("done\n", Run.program("i = 5\nwhile i < 3 do\n print i\n i = i + 1\nend\nprint \"done\""));
    }

    @Test
    void readsInput() {
        assertEquals("sum 30\n", Run.program("read a\nread b\nprint \"sum\", a + b", "10\n20\n"));
    }

    @Test
    void refusesVariablesWithoutAValue() {
        CompileError e = assertThrows(CompileError.class, () -> Compiler.compile("x = 1\ny = z + x"));
        assertEquals("variable 'z' is used before it gets a value", e.getMessage());
        assertEquals(2, e.line());
        assertEquals(5, e.column());
    }

    @Test
    void refusesALoopVariableThatNeverStarted() {
        CompileError e = assertThrows(CompileError.class, () -> Compiler.compile("while i < 3 do\n i = i + 1\nend"));
        assertEquals(1, e.line());
    }

    @Test
    void refusesCalculationsNeedingMoreThanEightRegisters() {
        String deep = "1 + (1 + (1 + (1 + (1 + (1 + (1 + (1 + (1 + 1))))))))";
        CompileError e = assertThrows(CompileError.class, () -> Compiler.compile("x = " + deep));
        assertTrue(e.getMessage().contains("nested too deeply"), e.getMessage());
    }

    @Test
    void reportsDivisionByZeroWithTheSourceLine() {
        MipsError e = assertThrows(MipsError.class, () -> Run.program("x = 0\ny = 5\nprint y / x"));
        assertEquals("division by zero", e.getMessage());
        assertEquals(3, e.sourceLine());
    }

    @Test
    void stopsOnOverflowLikeTheProcessor() {
        MipsError e = assertThrows(MipsError.class, () -> Run.program("x = 2147483647\nx = x + 1"));
        assertTrue(e.getMessage().startsWith("arithmetic overflow"), e.getMessage());
    }

    @Test
    void writesMarsCompatibleAssembly() {
        String asm = Compiler.compile("x = 2\nwhile x > 0 do\n x = x - 1\nend");
        assertTrue(asm.contains(".data"));
        assertTrue(asm.contains("v_x:"));
        assertTrue(asm.contains("main:"));
        assertTrue(asm.contains("# line 3: x = x - 1"));
        assertTrue(asm.contains("addi    $t0, $t0, -1"));
        assertTrue(asm.contains("beqz    $t0, while1_end"));
        assertTrue(asm.strip().endsWith("syscall"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "hello.mini     |          | Hello, MIPS!\\n6 * 7 = 42\\n",
            "sum.mini       |          | 1 + 2 + ... + 10 = 55\\n",
            "factorial.mini | 5        | Enter a number (0 to 12):\\nFactorial of 5 is 120\\n",
            "gcd.mini       | 48;18    | First number:\\nSecond number:\\nGCD = 6\\n",
            "fizzbuzz.mini  |          | 1\\n2\\nFizz\\n4\\nBuzz\\nFizz\\n7\\n8\\nFizz\\nBuzz\\n11\\nFizz\\n13\\n14\\nFizzBuzz\\n",
            "primes.mini    |          | 2\\n3\\n5\\n7\\n11\\n13\\n17\\n19\\n23\\n29\\n31\\n37\\n41\\n43\\n47\\n",
    })
    void examplesPrintTheRightResult(String file, String input, String expected) throws IOException {
        String source = Files.readString(Path.of("examples", file));
        String stdin = input == null ? "" : input.replace(';', '\n');
        assertEquals(expected.replace("\\n", "\n"), Run.program(source, stdin));
    }
}
