package ge.tsu.minic.codegen;

import ge.tsu.minic.CompileError;
import ge.tsu.minic.ast.Expr;
import ge.tsu.minic.ast.Program;
import ge.tsu.minic.ast.Stmt;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Step 3 of compiling: walks the program's tree and writes MIPS assembly for it.
 *
 * <ul>
 *   <li>Every variable is one 32-bit word in the {@code .data} section, named {@code v_<name>}.</li>
 *   <li>A calculation is worked out in the registers {@code $t0..$t7}: the value at nesting depth
 *       {@code d} lives in {@code $t<d>}, so {@code a + b} loads a into $t0, b into $t1, and adds
 *       them into $t0.</li>
 *   <li>A condition is a number: 0 is false, anything else is true. {@code if} and {@code while}
 *       become a {@code beqz} ("branch if zero") over the code, and {@code j} back or forward.</li>
 *   <li>Input and output use MARS {@code syscall}s: 1 print number, 4 print text, 5 read number,
 *       11 print character, 10 exit.</li>
 * </ul>
 */
public final class MipsGenerator {

    /** $t0..$t7: a calculation nested deeper than this would need more registers. */
    private static final int MAX_DEPTH = 8;

    /** Our operator → the MIPS instruction that computes it ("rd, rs, rt"). */
    private static final Map<String, String> INSTRUCTIONS = Map.ofEntries(
            Map.entry("+", "add"), Map.entry("-", "sub"), Map.entry("*", "mul"),
            Map.entry("/", "div"), Map.entry("%", "rem"),
            Map.entry("==", "seq"), Map.entry("!=", "sne"), Map.entry("<", "slt"),
            Map.entry("<=", "sle"), Map.entry(">", "sgt"), Map.entry(">=", "sge"));

    private final String[] sourceLines;
    private final StringBuilder code = new StringBuilder();
    private final Set<String> variables = new LinkedHashSet<>();
    private final Set<String> assigned = new HashSet<>();
    private final List<String> strings = new ArrayList<>();
    private int labelCount;

    private MipsGenerator(String source) {
        this.sourceLines = source.split("\r?\n", -1);
    }

    /** @return the complete assembly file, ready for MARS */
    public static String generate(Program program, String source) {
        return new MipsGenerator(source).run(program);
    }

    private String run(Program program) {
        statements(program.statements());
        StringBuilder out = new StringBuilder();
        out.append("# Compiled by minic. Open it in MARS and press Run, or: minic run-asm <file>\n\n");
        out.append("        .data\n");
        for (String name : variables) {
            out.append(String.format("%-15s .word 0%n", "v_" + name + ":"));
        }
        for (int i = 0; i < strings.size(); i++) {
            out.append(String.format("%-15s .asciiz \"%s\"%n", "str_" + i + ":", escape(strings.get(i))));
        }
        out.append("\n        .text\n        .globl main\nmain:\n");
        out.append(code);
        out.append("\n        # end of the program\n");
        out.append(instruction("li", "$v0, 10", "syscall 10 = exit"));
        out.append(instruction("syscall", "", null));
        return out.toString().replace("\n", System.lineSeparator());
    }

    // ---- statements ----

    private void statements(List<Stmt> list) {
        for (Stmt s : list) {
            statement(s);
        }
    }

    private void statement(Stmt s) {
        if (s instanceof Stmt.Assign a) {
            sourceComment(a.line());
            expression(a.value(), 0);
            variables.add(a.name());
            assigned.add(a.name());
            emit("sw", "$t0, v_" + a.name(), a.name() + " = result");
        } else if (s instanceof Stmt.Print p) {
            print(p);
        } else if (s instanceof Stmt.Read r) {
            sourceComment(r.line());
            emit("li", "$v0, 5", "syscall 5 = read number into $v0");
            emit("syscall", "", null);
            variables.add(r.name());
            assigned.add(r.name());
            emit("sw", "$v0, v_" + r.name(), r.name() + " = number typed");
        } else if (s instanceof Stmt.If i) {
            ifStatement(i);
        } else if (s instanceof Stmt.While w) {
            whileStatement(w);
        }
    }

    private void print(Stmt.Print p) {
        sourceComment(p.line());
        for (int i = 0; i < p.items().size(); i++) {
            if (i > 0) {
                printChar(' ', "space between items");
            }
            Stmt.PrintItem item = p.items().get(i);
            if (item.text() != null) {
                strings.add(item.text());
                emit("la", "$a0, str_" + (strings.size() - 1), "address of the text");
                emit("li", "$v0, 4", "syscall 4 = print text");
                emit("syscall", "", null);
            } else {
                expression(item.value(), 0);
                emit("move", "$a0, $t0", null);
                emit("li", "$v0, 1", "syscall 1 = print number");
                emit("syscall", "", null);
            }
        }
        printChar('\n', "new line");
    }

    /**
     * <pre>
     *         (condition 1 → $t0)
     *         beqz $t0, if1_else1     # false: try the next part
     *         (body 1)
     *         j    if1_end
     * if1_else1:
     *         (condition 2 → $t0) ...
     * if1_end:
     * </pre>
     */
    private void ifStatement(Stmt.If s) {
        int n = ++labelCount;
        String end = "if" + n + "_end";
        List<Stmt.Branch> branches = s.branches();
        for (int i = 0; i < branches.size(); i++) {
            Stmt.Branch branch = branches.get(i);
            sourceComment(branch.condition().line());
            expression(branch.condition(), 0);
            boolean lastPart = i == branches.size() - 1 && s.otherwise().isEmpty();
            String skip = lastPart ? end : "if" + n + "_else" + (i + 1);
            emit("beqz", "$t0, " + skip, "condition false (0): skip this part");
            statements(branch.body());
            if (!lastPart) {
                emit("j", end, "done: jump past the other parts");
                label(skip);
            }
        }
        statements(s.otherwise());
        label(end);
    }

    /**
     * <pre>
     * while1:
     *         (condition → $t0)
     *         beqz $t0, while1_end    # false: leave the loop
     *         (body)
     *         j    while1             # back to the condition
     * while1_end:
     * </pre>
     */
    private void whileStatement(Stmt.While s) {
        int n = ++labelCount;
        String top = "while" + n;
        String end = top + "_end";
        sourceComment(s.line());
        label(top);
        expression(s.condition(), 0);
        emit("beqz", "$t0, " + end, "condition false (0): leave the loop");
        statements(s.body());
        emit("j", top, "back to the condition");
        label(end);
    }

    // ---- expressions ----

    /** Writes code that leaves the value of {@code e} in register {@code $t<depth>}. */
    private void expression(Expr e, int depth) {
        if (depth >= MAX_DEPTH) {
            throw new CompileError("this calculation is nested too deeply (more than " + MAX_DEPTH
                    + " levels); split it into steps with extra variables", e.line(), e.column());
        }
        String r = "$t" + depth;
        if (e instanceof Expr.Num n) {
            emit("li", r + ", " + n.value(), null);
        } else if (e instanceof Expr.Var v) {
            if (!assigned.contains(v.name())) {
                throw new CompileError("variable '" + v.name() + "' is used before it gets a value", v.line(), v.column());
            }
            emit("lw", r + ", v_" + v.name(), "load " + v.name());
        } else if (e instanceof Expr.Unary u) {
            expression(u.operand(), depth);
            if (u.op().equals("-")) {
                emit("sub", r + ", $zero, " + r, "negate: 0 - value");
            } else {
                emit("seq", r + ", " + r + ", $zero", "not: 1 if it was 0, else 0");
            }
        } else if (e instanceof Expr.Binary b) {
            binary(b, depth, r);
        }
    }

    private void binary(Expr.Binary b, int depth, String r) {
        expression(b.left(), depth);
        // Adding or subtracting a small constant fits in one instruction: addi.
        if ((b.op().equals("+") || b.op().equals("-")) && b.right() instanceof Expr.Num n) {
            long value = b.op().equals("+") ? n.value() : -(long) n.value();
            if (value >= Short.MIN_VALUE && value <= Short.MAX_VALUE) {
                emit("addi", r + ", " + r + ", " + value, null);
                return;
            }
        }
        String r2 = "$t" + (depth + 1);
        expression(b.right(), depth + 1);
        switch (b.op()) {
            case "and" -> {
                emit("sne", r + ", " + r + ", $zero", "left true? (1 or 0)");
                emit("sne", r2 + ", " + r2 + ", $zero", "right true? (1 or 0)");
                emit("and", r + ", " + r + ", " + r2, "both true");
            }
            case "or" -> {
                emit("or", r + ", " + r + ", " + r2, null);
                emit("sne", r + ", " + r + ", $zero", "either true (1 or 0)");
            }
            default -> emit(INSTRUCTIONS.get(b.op()), r + ", " + r + ", " + r2, null);
        }
    }

    // ---- output helpers ----

    private void printChar(char c, String note) {
        emit("li", "$a0, " + (int) c, note);
        emit("li", "$v0, 11", "syscall 11 = print character");
        emit("syscall", "", null);
    }

    private void sourceComment(int line) {
        String text = line >= 1 && line <= sourceLines.length ? sourceLines[line - 1].strip() : "";
        code.append("\n        # line ").append(line).append(": ").append(text).append('\n');
    }

    private void label(String name) {
        code.append(name).append(":\n");
    }

    private void emit(String op, String operands, String note) {
        code.append(instruction(op, operands, note));
    }

    private static String instruction(String op, String operands, String note) {
        String text = String.format("        %-7s %s", op, operands);
        if (note != null) {
            text = String.format("%-40s # %s", text, note);
        }
        return text.stripTrailing() + "\n";
    }

    /** Back to the escapes MARS understands inside .asciiz "...". */
    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\t", "\\t");
    }
}
