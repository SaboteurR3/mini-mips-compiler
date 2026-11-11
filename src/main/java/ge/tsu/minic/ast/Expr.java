package ge.tsu.minic.ast;

/**
 * A calculation that produces a number. Built by the parser as a tree, e.g. {@code a + b * 2} is
 * {@code Binary(+, Var a, Binary(*, Var b, Num 2))}.
 */
public sealed interface Expr {

    int line();

    int column();

    record Num(int value, int line, int column) implements Expr {
    }

    record Var(String name, int line, int column) implements Expr {
    }

    /** @param op {@code -} or {@code not} */
    record Unary(String op, Expr operand, int line, int column) implements Expr {
    }

    /** @param op one of {@code + - * / % == != < <= > >= and or} */
    record Binary(String op, Expr left, Expr right, int line, int column) implements Expr {
    }
}
