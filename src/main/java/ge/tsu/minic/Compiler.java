package ge.tsu.minic;

import ge.tsu.minic.ast.Program;
import ge.tsu.minic.codegen.MipsGenerator;
import ge.tsu.minic.parser.Parser;

/**
 * The whole compiler in one call:
 * <pre>
 * source text ──Lexer──► tokens ──Parser──► tree ──MipsGenerator──► MIPS assembly
 * </pre>
 */
public final class Compiler {

    private Compiler() {
    }

    /** @throws CompileError if the program has a mistake */
    public static String compile(String source) {
        Program program = Parser.parse(source);
        return MipsGenerator.generate(program, source);
    }
}
