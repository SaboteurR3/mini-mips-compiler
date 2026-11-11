package ge.tsu.minic.parser;

import ge.tsu.minic.CompileError;
import ge.tsu.minic.ast.Expr;
import ge.tsu.minic.ast.Program;
import ge.tsu.minic.ast.Stmt;
import ge.tsu.minic.lexer.Lexer;
import ge.tsu.minic.lexer.Token;
import ge.tsu.minic.lexer.TokenType;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static ge.tsu.minic.lexer.TokenType.*;

/**
 * Step 2 of compiling: checks the grammar and builds the program's tree (a "recursive descent"
 * parser: one method per grammar rule).
 *
 * <pre>
 * program    := statement*
 * statement  := NAME '=' expr
 *             | 'print' item (',' item)*        item := STRING | expr
 *             | 'read' NAME
 *             | 'if' expr 'then' block ('elif' expr 'then' block)* ('else' block)? 'end'
 *             | 'while' expr 'do' block 'end'
 * expr       := and ('or' and)*
 * and        := not ('and' not)*
 * not        := 'not' not | comparison
 * comparison := sum (('==' | '!=' | '<' | '<=' | '>' | '>=') sum)?
 * sum        := product (('+' | '-') product)*
 * product    := unary (('*' | '/' | '%') unary)*
 * unary      := '-' unary | primary
 * primary    := NUMBER | NAME | '(' expr ')'
 * </pre>
 *
 * The order of the rules gives the priority: {@code *} binds tighter than {@code +}, which binds
 * tighter than {@code <}, then {@code not}, {@code and}, {@code or}.
 */
public final class Parser {

    private static final Set<TokenType> COMPARISONS = Set.of(EQ, NE, LT, LE, GT, GE);
    private static final Set<TokenType> BLOCK_ENDS = Set.of(END, ELSE, ELIF, EOF);

    private final List<Token> tokens;
    private int pos;

    private Parser(List<Token> tokens) {
        this.tokens = tokens;
    }

    public static Program parse(String source) {
        return new Parser(Lexer.tokenize(source)).program();
    }

    private Program program() {
        List<Stmt> statements = new ArrayList<>();
        skipNewlines();
        while (!check(EOF)) {
            if (BLOCK_ENDS.contains(peek().type())) {
                throw error(peek(), "'" + peek().text() + "' without a matching 'if' or 'while'");
            }
            statements.add(statement());
            skipNewlines();
        }
        return new Program(statements);
    }

    // ---- statements ----

    private Stmt statement() {
        Token t = peek();
        return switch (t.type()) {
            case IDENT -> assignment();
            case PRINT -> print();
            case READ -> read();
            case IF -> ifStatement();
            case WHILE -> whileStatement();
            case THEN, DO -> throw error(t, "'" + t.text() + "' must come right after the condition, on the same line");
            default -> throw error(t, "expected a statement (x = ..., print, read, if or while) but found " + t.describe());
        };
    }

    private Stmt assignment() {
        Token name = advance();
        if (!check(ASSIGN)) {
            throw error(peek(), "expected '=' after '" + name.text() + "' (to give it a value: "
                    + name.text() + " = ...)");
        }
        advance();
        Expr value = expression();
        endOfStatement();
        return new Stmt.Assign(name.text(), value, name.line(), name.column());
    }

    private Stmt print() {
        Token keyword = advance();
        if (atStatementEnd()) {
            throw error(peek(), "'print' needs something to print, e.g.  print x  or  print \"hello\"");
        }
        List<Stmt.PrintItem> items = new ArrayList<>();
        do {
            if (check(STRING)) {
                items.add(new Stmt.PrintItem(advance().text(), null));
            } else {
                items.add(new Stmt.PrintItem(null, expression()));
            }
        } while (match(COMMA));
        endOfStatement();
        return new Stmt.Print(items, keyword.line());
    }

    private Stmt read() {
        Token keyword = advance();
        Token name = expect(IDENT, "expected a variable name after 'read', e.g.  read x");
        endOfStatement();
        return new Stmt.Read(name.text(), keyword.line(), name.column());
    }

    private Stmt ifStatement() {
        Token keyword = advance();
        List<Stmt.Branch> branches = new ArrayList<>();
        Expr condition = expression();
        expect(THEN, "expected 'then' after the condition of 'if'");
        branches.add(new Stmt.Branch(condition, block()));
        while (match(ELIF)) {
            Expr next = expression();
            expect(THEN, "expected 'then' after the condition of 'elif'");
            branches.add(new Stmt.Branch(next, block()));
        }
        List<Stmt> otherwise = match(ELSE) ? block() : List.of();
        expect(END, "expected 'end' to close the 'if' from line " + keyword.line());
        endOfStatement();
        return new Stmt.If(branches, otherwise, keyword.line());
    }

    private Stmt whileStatement() {
        Token keyword = advance();
        Expr condition = expression();
        expect(DO, "expected 'do' after the condition of 'while'");
        List<Stmt> body = block();
        expect(END, "expected 'end' to close the 'while' from line " + keyword.line());
        endOfStatement();
        return new Stmt.While(condition, body, keyword.line());
    }

    /** Statements until {@code end}, {@code else} or {@code elif} (not consumed). */
    private List<Stmt> block() {
        List<Stmt> body = new ArrayList<>();
        skipNewlines();
        while (!BLOCK_ENDS.contains(peek().type())) {
            body.add(statement());
            skipNewlines();
        }
        return body;
    }

    /** A statement ends at the end of its line (or right before a block keyword, for one-liners). */
    private void endOfStatement() {
        if (check(NEWLINE)) {
            advance();
        } else if (!atStatementEnd()) {
            throw error(peek(), "unexpected " + peek().describe() + ": each statement goes on its own line");
        }
    }

    private boolean atStatementEnd() {
        return check(NEWLINE) || BLOCK_ENDS.contains(peek().type());
    }

    // ---- expressions, lowest priority first ----

    private Expr expression() {
        Expr left = and();
        while (check(OR)) {
            Token op = advance();
            left = new Expr.Binary("or", left, and(), op.line(), op.column());
        }
        return left;
    }

    private Expr and() {
        Expr left = not();
        while (check(AND)) {
            Token op = advance();
            left = new Expr.Binary("and", left, not(), op.line(), op.column());
        }
        return left;
    }

    private Expr not() {
        if (check(NOT)) {
            Token op = advance();
            return new Expr.Unary("not", not(), op.line(), op.column());
        }
        return comparison();
    }

    private Expr comparison() {
        Expr left = sum();
        if (COMPARISONS.contains(peek().type())) {
            Token op = advance();
            left = new Expr.Binary(op.text(), left, sum(), op.line(), op.column());
            if (COMPARISONS.contains(peek().type())) {
                throw error(peek(), "comparisons cannot be chained; use 'and', e.g.  a < b and b < c");
            }
        }
        return left;
    }

    private Expr sum() {
        Expr left = product();
        while (check(PLUS) || check(MINUS)) {
            Token op = advance();
            left = new Expr.Binary(op.text(), left, product(), op.line(), op.column());
        }
        return left;
    }

    private Expr product() {
        Expr left = unary();
        while (check(STAR) || check(SLASH) || check(PERCENT)) {
            Token op = advance();
            left = new Expr.Binary(op.text(), left, unary(), op.line(), op.column());
        }
        return left;
    }

    private Expr unary() {
        if (check(MINUS)) {
            Token op = advance();
            Expr operand = unary();
            // "-5" is simply the number -5: no instruction needed to negate it.
            if (operand instanceof Expr.Num n) {
                return new Expr.Num(-n.value(), op.line(), op.column());
            }
            return new Expr.Unary("-", operand, op.line(), op.column());
        }
        return primary();
    }

    private Expr primary() {
        Token t = peek();
        switch (t.type()) {
            case NUMBER -> {
                advance();
                return new Expr.Num(Integer.parseInt(t.text()), t.line(), t.column());
            }
            case IDENT -> {
                advance();
                return new Expr.Var(t.text(), t.line(), t.column());
            }
            case LPAREN -> {
                advance();
                Expr inside = expression();
                expect(RPAREN, "expected ')' to close the '(' at column " + t.column());
                return inside;
            }
            case STRING -> throw error(t, "text in quotes can only be printed, not used in a calculation");
            default -> throw error(t, "expected a number, a variable or '(' but found " + t.describe());
        }
    }

    // ---- helpers ----

    private Token peek() {
        return tokens.get(pos);
    }

    private boolean check(TokenType type) {
        return peek().type() == type;
    }

    private Token advance() {
        Token t = tokens.get(pos);
        if (t.type() != EOF) {
            pos++;
        }
        return t;
    }

    private boolean match(TokenType type) {
        if (check(type)) {
            advance();
            return true;
        }
        return false;
    }

    private Token expect(TokenType type, String message) {
        if (!check(type)) {
            throw error(peek(), message + " but found " + peek().describe());
        }
        return advance();
    }

    private void skipNewlines() {
        while (check(NEWLINE)) {
            advance();
        }
    }

    private static CompileError error(Token at, String message) {
        return new CompileError(message, at.line(), at.column());
    }
}
