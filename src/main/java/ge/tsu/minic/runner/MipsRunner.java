package ge.tsu.minic.runner;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A small MIPS processor in software: loads an assembly file and executes it like MARS does,
 * instruction by instruction, with 32 registers and byte-addressed memory.
 *
 * <p>It understands the instructions the compiler writes plus the usual basics (arithmetic,
 * comparisons, loads and stores, branches, jumps, {@code jal}/{@code jr}, syscalls 1, 4, 5, 10,
 * 11 and 17). With a trace stream it prints every executed instruction and what it changed.
 */
public final class MipsRunner {

    /** Where MARS puts the .data section. */
    public static final int DATA_BASE = 0x10010000;
    private static final int STACK_TOP = 0x7fffeffc;
    private static final int GLOBAL_POINTER = 0x10008000;

    private static final String[] REGISTER_NAMES = {
            "zero", "at", "v0", "v1", "a0", "a1", "a2", "a3",
            "t0", "t1", "t2", "t3", "t4", "t5", "t6", "t7",
            "s0", "s1", "s2", "s3", "s4", "s5", "s6", "s7",
            "t8", "t9", "k0", "k1", "gp", "sp", "fp", "ra"};
    private static final Map<String, Integer> REGISTERS = new HashMap<>();

    static {
        for (int i = 0; i < REGISTER_NAMES.length; i++) {
            REGISTERS.put("$" + REGISTER_NAMES[i], i);
            REGISTERS.put("$" + i, i);
        }
    }

    private static final Pattern LABEL = Pattern.compile("^([A-Za-z_.][\\w.]*)\\s*:(.*)$");
    private static final Pattern SOURCE_LINE = Pattern.compile("line (\\d+):");
    private static final Pattern BASE_OFFSET = Pattern.compile("^(-?\\w*)\\s*\\((\\$\\w+)\\)$");

    /** One line of code. {@code sourceLine} is the line of the original program it came from (0 if unknown). */
    record Instruction(String op, List<String> args, String text, int asmLine, int sourceLine) {
    }

    private final List<Instruction> code = new ArrayList<>();
    private final Map<String, Integer> codeLabels = new HashMap<>();
    private final Map<String, Integer> dataLabels = new HashMap<>();
    private final Map<Integer, String> wordNames = new HashMap<>();
    private final Map<Integer, Byte> memory = new HashMap<>();
    private final int[] registers = new int[32];
    private int hi;
    private int lo;

    private final BufferedReader input;
    private final PrintStream output;
    private TraceListener trace;
    /** False when the trace shows the output itself (console trace), so the two don't get mixed up. */
    private boolean echoOutput = true;
    private long maxSteps = 5_000_000;
    private long steps;
    private Integer lastWrite;
    private String lastPrinted;

    public MipsRunner(String assembly, BufferedReader input, PrintStream output) {
        this.input = input;
        this.output = output;
        load(assembly);
    }

    /** Gets every executed instruction and what it changed. */
    @FunctionalInterface
    public interface TraceListener {
        /**
         * @param sourceLine  the Mini line the instruction belongs to, 0 if none
         * @param instruction the instruction as written
         * @param effect      e.g. {@code $t0 = 12, prints "12"}
         */
        void step(int sourceLine, String instruction, String effect);
    }

    /**
     * Prints every executed instruction and its effect to {@code trace}, one line each. The
     * program's own output then appears only in those lines ({@code prints "..."}).
     */
    public MipsRunner tracingTo(PrintStream trace) {
        this.echoOutput = false;
        this.trace = (line, instruction, effect) -> trace.printf("  %-10s %-28s %s%n",
                line > 0 ? "[line " + line + "]" : "", instruction, effect);
        return this;
    }

    /** Reports every executed instruction to {@code listener}; the output is still printed as usual. */
    public MipsRunner tracingTo(TraceListener listener) {
        this.trace = listener;
        return this;
    }

    /** Stop with an error after this many instructions (catches endless loops). */
    public MipsRunner withMaxSteps(long maxSteps) {
        this.maxSteps = maxSteps;
        return this;
    }

    public long steps() {
        return steps;
    }

    public int register(String name) {
        return registers[registerNumber(name, null)];
    }

    /** The word stored under a .data label, e.g. {@code v_x}. */
    public int word(String label) {
        Integer address = dataLabels.get(label);
        if (address == null) {
            throw new IllegalArgumentException("no data label " + label);
        }
        return loadWord(address, null);
    }

    // ---- loading ----

    private void load(String assembly) {
        String[] lines = assembly.split("\r?\n", -1);
        boolean inData = false;
        int dataPointer = DATA_BASE;
        int sourceLine = 0;
        List<String> pendingLabels = new ArrayList<>();

        for (int i = 0; i < lines.length; i++) {
            int asmLine = i + 1;
            String[] parts = splitComment(lines[i]);
            Matcher source = SOURCE_LINE.matcher(parts[1]);
            if (parts[0].isBlank() && !parts[1].isBlank()) {
                // A comment on its own line: "# line 5: ..." starts the code of source line 5;
                // any other (e.g. "# end of the program") ends it.
                sourceLine = source.find() ? Integer.parseInt(source.group(1)) : 0;
            }
            String text = parts[0].trim();
            Matcher label = LABEL.matcher(text);
            while (label.matches()) {
                pendingLabels.add(label.group(1));
                text = label.group(2).trim();
                label = LABEL.matcher(text);
            }
            if (text.isEmpty()) {
                continue;
            }
            if (text.startsWith(".")) {
                String directive = text.split("\\s+", 2)[0];
                String rest = text.substring(directive.length()).trim();
                switch (directive) {
                    case ".data" -> inData = true;
                    case ".text" -> inData = false;
                    case ".globl", ".global", ".align" -> {
                        // nothing to do
                    }
                    case ".word" -> {
                        dataPointer = align(dataPointer);
                        for (String label2 : pendingLabels) {
                            dataLabels.put(label2, dataPointer);
                            wordNames.put(dataPointer, label2);
                        }
                        pendingLabels.clear();
                        for (String value : rest.split(",")) {
                            storeWord(dataPointer, (int) parseNumber(value.trim(), asmLine));
                            dataPointer += 4;
                        }
                    }
                    case ".asciiz", ".ascii" -> {
                        assignData(pendingLabels, dataPointer);
                        byte[] bytes = parseString(rest, asmLine).getBytes(StandardCharsets.UTF_8);
                        for (byte b : bytes) {
                            memory.put(dataPointer++, b);
                        }
                        if (directive.equals(".asciiz")) {
                            memory.put(dataPointer++, (byte) 0);
                        }
                    }
                    case ".space" -> {
                        assignData(pendingLabels, dataPointer);
                        dataPointer += (int) parseNumber(rest, asmLine);
                    }
                    default -> throw new MipsError("unsupported directive " + directive, asmLine, 0);
                }
                continue;
            }
            if (inData) {
                throw new MipsError("an instruction in the .data section: " + text, asmLine, 0);
            }
            for (String name : pendingLabels) {
                codeLabels.put(name, code.size());
            }
            pendingLabels.clear();
            String[] opAndArgs = text.split("\\s+", 2);
            List<String> args = new ArrayList<>();
            if (opAndArgs.length > 1) {
                for (String arg : opAndArgs[1].split(",")) {
                    args.add(arg.trim());
                }
            }
            code.add(new Instruction(opAndArgs[0].toLowerCase(), args, text, asmLine, sourceLine));
        }
        for (String name : pendingLabels) {
            codeLabels.put(name, code.size()); // a label after the last instruction
        }
    }

    private void assignData(List<String> labels, int address) {
        for (String name : labels) {
            dataLabels.put(name, address);
        }
        labels.clear();
    }

    /** Splits "code # comment", ignoring a # inside a "string". */
    private static String[] splitComment(String line) {
        boolean inString = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\\' && inString) {
                i++;
            } else if (c == '"') {
                inString = !inString;
            } else if (c == '#' && !inString) {
                return new String[]{line.substring(0, i), line.substring(i + 1)};
            }
        }
        return new String[]{line, ""};
    }

    private static String parseString(String literal, int asmLine) {
        if (literal.length() < 2 || !literal.startsWith("\"") || !literal.endsWith("\"")) {
            throw new MipsError("expected text in quotes", asmLine, 0);
        }
        StringBuilder out = new StringBuilder();
        for (int i = 1; i < literal.length() - 1; i++) {
            char c = literal.charAt(i);
            if (c == '\\' && i + 1 < literal.length() - 1) {
                char e = literal.charAt(++i);
                out.append(switch (e) {
                    case 'n' -> '\n';
                    case 't' -> '\t';
                    case '0' -> '\0';
                    default -> e;
                });
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    // ---- running ----

    /**
     * Runs from {@code main} (or the first instruction) until exit or the end of the code.
     *
     * @return the exit code (0 unless syscall 17 said otherwise)
     */
    public int run() {
        registers[29] = STACK_TOP;
        registers[28] = GLOBAL_POINTER;
        int pc = codeLabels.getOrDefault("main", 0);
        while (pc >= 0 && pc < code.size()) {
            Instruction ins = code.get(pc);
            if (++steps > maxSteps) {
                throw new MipsError("stopped after " + maxSteps + " instructions: probably an endless loop",
                        ins.asmLine(), ins.sourceLine());
            }
            int[] before = trace != null ? registers.clone() : null;
            lastWrite = null;
            lastPrinted = null;
            Integer jump;
            try {
                jump = execute(ins, pc);
            } catch (ExitException exit) {
                traceStep(ins, before, "exit");
                return exit.code;
            }
            registers[0] = 0;
            traceStep(ins, before, null);
            pc = jump != null ? jump : pc + 1;
        }
        return 0;
    }

    /** @return the index to jump to, or null to continue with the next instruction */
    private Integer execute(Instruction ins, int pc) {
        List<String> a = ins.args();
        switch (ins.op()) {
            case "nop" -> {
            }
            case "li" -> set(ins, 0, (int) parseNumber(arg(ins, 1, 2), ins.asmLine()));
            case "la" -> set(ins, 0, address(ins, 1, 2));
            case "move" -> set(ins, 0, value(ins, 1, 2));
            case "lw" -> set(ins, 0, loadWord(address(ins, 1, 2), ins));
            case "sw" -> storeWord(address(ins, 1, 2), value(ins, 0, 2), ins);
            case "lb" -> set(ins, 0, loadByte(address(ins, 1, 2)));
            case "lbu" -> set(ins, 0, loadByte(address(ins, 1, 2)) & 0xff);
            case "sb" -> memory.put(address(ins, 1, 2), (byte) value(ins, 0, 2));
            case "add", "addi" -> set(ins, 0, checked(ins, (long) value(ins, 1, 3) + value(ins, 2, 3)));
            case "addu", "addiu" -> set(ins, 0, value(ins, 1, 3) + value(ins, 2, 3));
            case "sub" -> set(ins, 0, checked(ins, (long) value(ins, 1, 3) - value(ins, 2, 3)));
            case "subu" -> set(ins, 0, value(ins, 1, 3) - value(ins, 2, 3));
            case "mul" -> set(ins, 0, value(ins, 1, 3) * value(ins, 2, 3));
            case "div" -> {
                if (a.size() == 2) { // real MIPS: quotient in LO, remainder in HI
                    int divisor = nonZero(ins, value(ins, 1, 2));
                    lo = value(ins, 0, 2) / divisor;
                    hi = value(ins, 0, 2) % divisor;
                } else {
                    set(ins, 0, value(ins, 1, 3) / nonZero(ins, value(ins, 2, 3)));
                }
            }
            case "rem" -> set(ins, 0, value(ins, 1, 3) % nonZero(ins, value(ins, 2, 3)));
            case "mflo" -> set(ins, 0, lo);
            case "mfhi" -> set(ins, 0, hi);
            case "and", "andi" -> set(ins, 0, value(ins, 1, 3) & value(ins, 2, 3));
            case "or", "ori" -> set(ins, 0, value(ins, 1, 3) | value(ins, 2, 3));
            case "xor", "xori" -> set(ins, 0, value(ins, 1, 3) ^ value(ins, 2, 3));
            case "nor" -> set(ins, 0, ~(value(ins, 1, 3) | value(ins, 2, 3)));
            case "sll" -> set(ins, 0, value(ins, 1, 3) << value(ins, 2, 3));
            case "srl" -> set(ins, 0, value(ins, 1, 3) >>> value(ins, 2, 3));
            case "sra" -> set(ins, 0, value(ins, 1, 3) >> value(ins, 2, 3));
            case "neg" -> set(ins, 0, -value(ins, 1, 2));
            case "slt", "slti" -> set(ins, 0, value(ins, 1, 3) < value(ins, 2, 3) ? 1 : 0);
            case "seq" -> set(ins, 0, value(ins, 1, 3) == value(ins, 2, 3) ? 1 : 0);
            case "sne" -> set(ins, 0, value(ins, 1, 3) != value(ins, 2, 3) ? 1 : 0);
            case "sle" -> set(ins, 0, value(ins, 1, 3) <= value(ins, 2, 3) ? 1 : 0);
            case "sgt" -> set(ins, 0, value(ins, 1, 3) > value(ins, 2, 3) ? 1 : 0);
            case "sge" -> set(ins, 0, value(ins, 1, 3) >= value(ins, 2, 3) ? 1 : 0);
            case "beq" -> {
                return value(ins, 0, 3) == value(ins, 1, 3) ? target(ins, 2) : null;
            }
            case "bne" -> {
                return value(ins, 0, 3) != value(ins, 1, 3) ? target(ins, 2) : null;
            }
            case "blt" -> {
                return value(ins, 0, 3) < value(ins, 1, 3) ? target(ins, 2) : null;
            }
            case "ble" -> {
                return value(ins, 0, 3) <= value(ins, 1, 3) ? target(ins, 2) : null;
            }
            case "bgt" -> {
                return value(ins, 0, 3) > value(ins, 1, 3) ? target(ins, 2) : null;
            }
            case "bge" -> {
                return value(ins, 0, 3) >= value(ins, 1, 3) ? target(ins, 2) : null;
            }
            case "beqz" -> {
                return value(ins, 0, 2) == 0 ? target(ins, 1) : null;
            }
            case "bnez" -> {
                return value(ins, 0, 2) != 0 ? target(ins, 1) : null;
            }
            case "j", "b" -> {
                return target(ins, 0);
            }
            case "jal" -> {
                registers[31] = pc + 1; // return address (an instruction index here)
                return target(ins, 0);
            }
            case "jr" -> {
                return value(ins, 0, 1);
            }
            case "syscall" -> syscall(ins);
            default -> throw new MipsError("unknown instruction '" + ins.op() + "'", ins.asmLine(), ins.sourceLine());
        }
        return null;
    }

    private void syscall(Instruction ins) {
        int service = registers[2];
        switch (service) {
            case 1 -> print(String.valueOf(registers[4]));
            case 4 -> print(readString(registers[4]));
            case 11 -> print(String.valueOf((char) registers[4]));
            case 5 -> registers[2] = readNumber(ins);
            case 10 -> throw new ExitException(0);
            case 17 -> throw new ExitException(registers[4]);
            default -> throw new MipsError("unsupported syscall " + service, ins.asmLine(), ins.sourceLine());
        }
        output.flush();
    }

    private void print(String text) {
        lastPrinted = text;
        if (echoOutput) {
            output.print(text);
        }
    }

    private int readNumber(Instruction ins) {
        String line;
        try {
            line = input.readLine();
        } catch (IOException e) {
            throw new MipsError("could not read input: " + e.getMessage(), ins.asmLine(), ins.sourceLine());
        }
        if (line == null) {
            throw new MipsError("the program wants to read a number, but there is no more input",
                    ins.asmLine(), ins.sourceLine());
        }
        line = line.replace("﻿", ""); // PowerShell puts an invisible byte-order mark in front of piped input
        try {
            return Integer.parseInt(line.trim());
        } catch (NumberFormatException e) {
            throw new MipsError("'" + line.trim() + "' is not a whole number", ins.asmLine(), ins.sourceLine());
        }
    }

    // ---- operands ----

    private String arg(Instruction ins, int index, int expected) {
        if (ins.args().size() != expected) {
            throw new MipsError("'" + ins.op() + "' needs " + expected + " operands: " + ins.text(),
                    ins.asmLine(), ins.sourceLine());
        }
        return ins.args().get(index);
    }

    /** A register's value, or a number written directly in the instruction. */
    private int value(Instruction ins, int index, int expected) {
        String arg = arg(ins, index, expected);
        if (arg.startsWith("$")) {
            return registers[registerNumber(arg, ins)];
        }
        return (int) parseNumber(arg, ins.asmLine());
    }

    private void set(Instruction ins, int index, int value) {
        String arg = ins.args().isEmpty() ? "" : ins.args().get(index);
        if (!arg.startsWith("$")) {
            throw new MipsError("expected a register but found '" + arg + "'", ins.asmLine(), ins.sourceLine());
        }
        registers[registerNumber(arg, ins)] = value;
    }

    private static int registerNumber(String name, Instruction ins) {
        Integer number = REGISTERS.get(name);
        if (number == null) {
            throw ins == null ? new IllegalArgumentException("no register " + name)
                    : new MipsError("unknown register " + name, ins.asmLine(), ins.sourceLine());
        }
        return number;
    }

    /** {@code label}, {@code 8($sp)} or {@code ($t0)}. */
    private int address(Instruction ins, int index, int expected) {
        String arg = arg(ins, index, expected);
        Integer label = dataLabels.get(arg);
        if (label != null) {
            return label;
        }
        Matcher m = BASE_OFFSET.matcher(arg);
        if (m.matches()) {
            int offset = m.group(1).isEmpty() ? 0 : (int) parseNumber(m.group(1), ins.asmLine());
            return registers[registerNumber(m.group(2), ins)] + offset;
        }
        throw new MipsError("unknown address or label '" + arg + "'", ins.asmLine(), ins.sourceLine());
    }

    private int target(Instruction ins, int index) {
        String name = ins.args().size() > index ? ins.args().get(index) : "";
        Integer target = codeLabels.get(name);
        if (target == null) {
            throw new MipsError("unknown label '" + name + "'", ins.asmLine(), ins.sourceLine());
        }
        return target;
    }

    private static long parseNumber(String text, int asmLine) {
        try {
            if (text.length() == 3 && text.startsWith("'") && text.endsWith("'")) {
                return text.charAt(1);
            }
            return Long.decode(text);
        } catch (NumberFormatException e) {
            throw new MipsError("expected a number but found '" + text + "'", asmLine, 0);
        }
    }

    /** add/sub/addi stop the program on overflow, like a real MIPS processor. */
    private static int checked(Instruction ins, long result) {
        if (result > Integer.MAX_VALUE || result < Integer.MIN_VALUE) {
            throw new MipsError("arithmetic overflow: the result " + result + " does not fit in 32 bits",
                    ins.asmLine(), ins.sourceLine());
        }
        return (int) result;
    }

    private static int nonZero(Instruction ins, int divisor) {
        if (divisor == 0) {
            throw new MipsError("division by zero", ins.asmLine(), ins.sourceLine());
        }
        return divisor;
    }

    // ---- memory (little-endian, like MARS) ----

    private int loadWord(int address, Instruction ins) {
        requireAligned(address, ins);
        int value = 0;
        for (int i = 3; i >= 0; i--) {
            value = (value << 8) | (memory.getOrDefault(address + i, (byte) 0) & 0xff);
        }
        return value;
    }

    private void storeWord(int address, int value) {
        for (int i = 0; i < 4; i++) {
            memory.put(address + i, (byte) (value >>> (8 * i)));
        }
    }

    private void storeWord(int address, int value, Instruction ins) {
        requireAligned(address, ins);
        storeWord(address, value);
        lastWrite = address;
    }

    private int loadByte(int address) {
        return memory.getOrDefault(address, (byte) 0);
    }

    private static void requireAligned(int address, Instruction ins) {
        if (address % 4 != 0 && ins != null) {
            throw new MipsError(String.format("address 0x%08x is not a multiple of 4 (words must be aligned)", address),
                    ins.asmLine(), ins.sourceLine());
        }
    }

    private String readString(int address) {
        StringBuilder out = new StringBuilder();
        List<Byte> bytes = new ArrayList<>();
        for (int a = address; memory.getOrDefault(a, (byte) 0) != 0; a++) {
            bytes.add(memory.get(a));
        }
        byte[] raw = new byte[bytes.size()];
        for (int i = 0; i < raw.length; i++) {
            raw[i] = bytes.get(i);
        }
        out.append(new String(raw, StandardCharsets.UTF_8));
        return out.toString();
    }

    private static int align(int address) {
        return (address + 3) & ~3;
    }

    // ---- trace ----

    private void traceStep(Instruction ins, int[] before, String note) {
        if (trace == null) {
            return;
        }
        List<String> effects = new ArrayList<>();
        for (int r = 1; r < 32; r++) {
            if (registers[r] != before[r]) {
                effects.add("$" + REGISTER_NAMES[r] + " = " + show(registers[r]));
            }
        }
        if (lastWrite != null) {
            String name = wordNames.getOrDefault(lastWrite, String.format("[0x%08x]", lastWrite));
            effects.add(name + " = " + loadWord(lastWrite, null));
        }
        if (ins.op().equals("syscall") && note == null) {
            effects.add(switch (before[2]) {
                case 1, 4, 11 -> "prints \"" + lastPrinted.replace("\n", "\\n") + "\"";
                case 5 -> "read a number";
                default -> "syscall " + before[2];
            });
        }
        if (note != null) {
            effects.add(note);
        }
        trace.step(ins.sourceLine(), ins.text(), String.join(", ", effects));
    }

    /** The program's variables (the {@code v_} words minic creates) and their values, in order. */
    public Map<String, Integer> variables() {
        Map<String, Integer> result = new java.util.LinkedHashMap<>();
        dataLabels.entrySet().stream()
                .filter(e -> e.getKey().startsWith("v_"))
                .sorted(Map.Entry.comparingByValue())
                .forEach(e -> result.put(e.getKey().substring(2), loadWord(e.getValue(), null)));
        return result;
    }

    /**
     * Registers that are not 0, by name ($t0, $v0, ...). $sp and $gp are left out while they still
     * hold the values the runner gave them at the start, because the program did not set them.
     */
    public Map<String, Integer> nonZeroRegisters() {
        Map<String, Integer> result = new java.util.LinkedHashMap<>();
        for (int r = 1; r < 32; r++) {
            boolean untouched = (r == 29 && registers[r] == STACK_TOP) || (r == 28 && registers[r] == GLOBAL_POINTER);
            if (registers[r] != 0 && !untouched) {
                result.put("$" + REGISTER_NAMES[r], registers[r]);
            }
        }
        return result;
    }

    /** Addresses read better in hex, as in MARS. */
    private static String show(int value) {
        return value >= 0x10000000 || value < -0x10000000 ? String.format("0x%08x", value) : String.valueOf(value);
    }

    /** Thrown by syscall 10/17 to stop the program. */
    private static final class ExitException extends RuntimeException {
        private final int code;

        ExitException(int code) {
            super(null, null, false, false);
            this.code = code;
        }
    }

    @Override
    public String toString() {
        return "MipsRunner" + Arrays.toString(registers);
    }
}
