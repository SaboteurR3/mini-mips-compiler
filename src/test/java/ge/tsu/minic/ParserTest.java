package ge.tsu.minic;

import ge.tsu.minic.ast.Expr;
import ge.tsu.minic.ast.Program;
import ge.tsu.minic.ast.Stmt;
import ge.tsu.minic.parser.Parser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParserTest {

    /** Writes the tree back with brackets, so the grouping is visible. */
    private static String shape(Expr e) {
        if (e instanceof Expr.Num n) {
            return String.valueOf(n.value());
        }
        if (e instanceof Expr.Var v) {
            return v.name();
        }
        if (e instanceof Expr.Unary u) {
            return "(" + u.op() + " " + shape(u.operand()) + ")";
        }
        Expr.Binary b = (Expr.Binary) e;
        return "(" + shape(b.left()) + " " + b.op() + " " + shape(b.right()) + ")";
    }

    private static String parseExpression(String expression) {
        Program p = Parser.parse("x = " + expression);
        return shape(((Stmt.Assign) p.statements().get(0)).value());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "1 + 2 * 3          | (1 + (2 * 3))",
            "(1 + 2) * 3        | ((1 + 2) * 3)",
            "10 - 4 - 3         | ((10 - 4) - 3)",
            "a < b + 1          | (a < (b + 1))",
            "a or b and c       | (a or (b and c))",
            "not a == b         | (not (a == b))",
            "-5                 | -5",
            "-a * 2             | ((- a) * 2)",
            "8 / 2 % 3          | ((8 / 2) % 3)",
    })
    void respectsPriorityAndGrouping(String expression, String expected) {
        assertEquals(expected, parseExpression(expression));
    }

    @Test
    void buildsIfWithElifAndElse() {
        Program p = Parser.parse("""
                if a then
                  print 1
                elif b then
                  print 2
                else
                  print 3
                end
                """);
        Stmt.If s = assertInstanceOf(Stmt.If.class, p.statements().get(0));
        assertEquals(2, s.branches().size());
        assertEquals(1, s.otherwise().size());
    }

    @Test
    void allowsOneLineBlocks() {
        Program p = Parser.parse("while i < 3 do i = i + 1 end");
        Stmt.While w = assertInstanceOf(Stmt.While.class, p.statements().get(0));
        assertEquals(1, w.body().size());
    }

    @Test
    void namesTheOpeningLineWhenEndIsMissing() {
        CompileError e = assertThrows(CompileError.class, () -> Parser.parse("x = 1\nwhile x < 3 do\n  x = x + 1\n"));
        assertTrue(e.getMessage().startsWith("expected 'end' to close the 'while' from line 2"), e.getMessage());
    }

    @Test
    void asksForThen() {
        CompileError e = assertThrows(CompileError.class, () -> Parser.parse("if x > 1\n print x\nend"));
        assertTrue(e.getMessage().startsWith("expected 'then' after the condition of 'if'"), e.getMessage());
        assertEquals(1, e.line());
    }

    @Test
    void refusesChainedComparisons() {
        CompileError e = assertThrows(CompileError.class, () -> Parser.parse("x = 1 < 2 < 3"));
        assertTrue(e.getMessage().contains("use 'and'"), e.getMessage());
    }

    @Test
    void refusesTextInCalculations() {
        CompileError e = assertThrows(CompileError.class, () -> Parser.parse("x = \"5\" + 1"));
        assertEquals(5, e.column());
    }

    @Test
    void refusesAnEndWithoutBlock() {
        CompileError e = assertThrows(CompileError.class, () -> Parser.parse("x = 1\nend"));
        assertEquals(2, e.line());
    }

    @Test
    void formatsErrorsWithAPointer() {
        String source = "x = 1\ny = x +\n";
        CompileError e = assertThrows(CompileError.class, () -> Parser.parse(source));
        String expected = String.join(System.lineSeparator(),
                "error on line 2: expected a number, a variable or '(' but found the end of the line",
                "  y = x +",
                "         ^");
        assertEquals(expected, e.format(source));
    }
}
