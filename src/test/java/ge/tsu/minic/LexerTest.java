package ge.tsu.minic;

import ge.tsu.minic.lexer.Lexer;
import ge.tsu.minic.lexer.Token;
import ge.tsu.minic.lexer.TokenType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static ge.tsu.minic.lexer.TokenType.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LexerTest {

    private static List<TokenType> types(String source) {
        return Lexer.tokenize(source).stream().map(Token::type).toList();
    }

    @Test
    void cutsALineIntoTokens() {
        assertEquals(List.of(IDENT, ASSIGN, IDENT, PLUS, NUMBER, STAR, LPAREN, NUMBER, RPAREN, NEWLINE, EOF),
                types("x = y + 2 * (3)\n"));
    }

    @Test
    void recognisesKeywordsAndTwoCharacterSymbols() {
        assertEquals(List.of(WHILE, IDENT, LE, NUMBER, AND, NOT, IDENT, NE, NUMBER, DO, EOF),
                types("while i <= 10 and not x != 0 do"));
    }

    @Test
    void dropsCommentsAndRemembersPositions() {
        List<Token> tokens = Lexer.tokenize("# a comment\n  print x # another");
        Token print = tokens.get(1);
        assertEquals(PRINT, print.type());
        assertEquals(2, print.line());
        assertEquals(3, print.column());
    }

    @Test
    void decodesEscapesInText() {
        Token text = Lexer.tokenize("print \"a\\tb\\n\\\"q\\\"\"").get(1);
        assertEquals("a\tb\n\"q\"", text.text());
    }

    @Test
    void reportsTextWithoutClosingQuote() {
        CompileError e = assertThrows(CompileError.class, () -> Lexer.tokenize("print \"oops\nx = 1"));
        assertEquals(1, e.line());
        assertEquals(7, e.column());
    }

    @Test
    void reportsNumbersTooBigFor32Bits() {
        CompileError e = assertThrows(CompileError.class, () -> Lexer.tokenize("x = 2147483648"));
        assertEquals("the number 2147483648 is too big (the largest is 2147483647)", e.getMessage());
    }

    @Test
    void explainsALonelyExclamationMark() {
        CompileError e = assertThrows(CompileError.class, () -> Lexer.tokenize("if !x then"));
        assertEquals(4, e.column());
    }
}
