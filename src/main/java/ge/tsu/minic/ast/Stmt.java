package ge.tsu.minic.ast;

import java.util.List;

/** One instruction of the program: one line, or a whole {@code if} / {@code while} block. */
public sealed interface Stmt {

    int line();

    /** {@code x = expression} */
    record Assign(String name, Expr value, int line, int column) implements Stmt {
    }

    /** {@code print "text", x + 1} */
    record Print(List<PrintItem> items, int line) implements Stmt {
    }

    /** One thing to print: text in quotes, or a calculation. Exactly one of the two is set. */
    record PrintItem(String text, Expr value) {
    }

    /** {@code read x}: a whole number typed by the user. */
    record Read(String name, int line, int column) implements Stmt {
    }

    /** {@code if ... then ... elif ... then ... else ... end} */
    record If(List<Branch> branches, List<Stmt> otherwise, int line) implements Stmt {
    }

    /** One {@code if} or {@code elif}: run the body when the condition is not 0. */
    record Branch(Expr condition, List<Stmt> body) {
    }

    /** {@code while ... do ... end} */
    record While(Expr condition, List<Stmt> body, int line) implements Stmt {
    }
}
