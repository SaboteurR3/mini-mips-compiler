package ge.tsu.minic;

import ge.tsu.minic.runner.MipsError;
import ge.tsu.minic.runner.MipsRunner;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The runner on hand-written MIPS, as students write it for MARS. */
class MipsRunnerTest {

    private static MipsRunner runner(String asm) {
        return new MipsRunner(asm, new BufferedReader(new StringReader("")),
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
    }

    @Test
    void callsAFunctionWithJalAndJrUsingTheStack() {
        String asm = """
                        .text
                main:   li   $a0, 5
                        jal  square
                        move $s0, $v0
                        li   $v0, 10
                        syscall

                square: addi $sp, $sp, -4      # push $ra
                        sw   $ra, 0($sp)
                        mul  $v0, $a0, $a0
                        lw   $ra, 0($sp)       # pop $ra
                        addi $sp, $sp, 4
                        jr   $ra
                """;
        MipsRunner r = runner(asm);
        r.run();
        assertEquals(25, r.register("$s0"));
        assertEquals(0x7fffeffc, r.register("$sp"));
    }

    @Test
    void walksAnArrayInMemory() {
        String asm = """
                        .data
                arr:    .word 3, 9, 4, 1
                len:    .word 4
                        .text
                main:   la   $t0, arr
                        lw   $t1, len
                        li   $t2, 0          # sum
                loop:   beqz $t1, done
                        lw   $t3, 0($t0)
                        add  $t2, $t2, $t3
                        addi $t0, $t0, 4
                        addi $t1, $t1, -1
                        j    loop
                done:   sw   $t2, len
                """;
        MipsRunner r = runner(asm);
        r.run();
        assertEquals(17, r.word("len"));
    }

    @Test
    void storesWordsLittleEndianLikeMars() {
        String asm = """
                        .data
                w:      .word 0x11223344
                        .text
                main:   la   $t0, w
                        lb   $t1, 0($t0)
                        lb   $t2, 3($t0)
                """;
        MipsRunner r = runner(asm);
        r.run();
        assertEquals(0x44, r.register("$t1"));
        assertEquals(0x11, r.register("$t2"));
    }

    @Test
    void usesHiAndLoForTwoOperandDivision() {
        MipsRunner r = runner("main: li $t0, 17\nli $t1, 5\ndiv $t0, $t1\nmflo $s0\nmfhi $s1");
        r.run();
        assertEquals(3, r.register("$s0"));
        assertEquals(2, r.register("$s1"));
    }

    @Test
    void zeroRegisterStaysZero() {
        MipsRunner r = runner("main: li $zero, 5\naddi $t0, $zero, 1");
        r.run();
        assertEquals(0, r.register("$zero"));
        assertEquals(1, r.register("$t0"));
    }

    @Test
    void stopsEndlessLoops() {
        MipsError e = assertThrows(MipsError.class, () -> runner("main: j main").withMaxSteps(1000).run());
        assertTrue(e.getMessage().contains("endless loop"), e.getMessage());
    }

    @Test
    void refusesUnalignedWords() {
        MipsError e = assertThrows(MipsError.class, () -> runner("main: li $t0, 3\nlw $t1, 0($t0)").run());
        assertTrue(e.getMessage().contains("multiple of 4"), e.getMessage());
    }

    @Test
    void namesUnknownInstructionsAndLabels() {
        assertThrows(MipsError.class, () -> runner("main: frobnicate $t0").run());
        MipsError e = assertThrows(MipsError.class, () -> runner("main: j nowhere").run());
        assertEquals("unknown label 'nowhere'", e.getMessage());
    }

    @Test
    void returnsTheExitCodeOfSyscall17() {
        assertEquals(3, runner("main: li $a0, 3\nli $v0, 17\nsyscall").run());
    }

    @Test
    void ignoresTheByteOrderMarkPowerShellAddsToPipedInput() {
        MipsRunner r = new MipsRunner("main: li $v0, 5\nsyscall\nmove $s0, $v0",
                new BufferedReader(new StringReader("﻿42\n")),
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        r.run();
        assertEquals(42, r.register("$s0"));
    }

    @Test
    void complainsWhenInputRunsOut() {
        MipsError e = assertThrows(MipsError.class, () -> runner("main: li $v0, 5\nsyscall").run());
        assertTrue(e.getMessage().contains("no more input"), e.getMessage());
    }
}
