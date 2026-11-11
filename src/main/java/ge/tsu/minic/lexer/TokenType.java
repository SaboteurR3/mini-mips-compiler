package ge.tsu.minic.lexer;

/** Every kind of "word" the language has. */
public enum TokenType {
    NUMBER, STRING, IDENT,

    // keywords
    PRINT, READ, IF, THEN, ELIF, ELSE, END, WHILE, DO, AND, OR, NOT,

    // symbols
    ASSIGN, PLUS, MINUS, STAR, SLASH, PERCENT,
    EQ, NE, LT, LE, GT, GE,
    LPAREN, RPAREN, COMMA,

    NEWLINE, EOF
}
