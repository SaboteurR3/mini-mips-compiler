package ge.tsu.minic.lexer;

import ge.tsu.minic.CompileError;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static ge.tsu.minic.lexer.TokenType.*;

/**
 * Step 1 of compiling: cuts the source text into tokens ("words"): numbers, names, keywords,
 * symbols and line ends. Spaces and {@code # comments} are dropped here.
 */
public final class Lexer {

    private static final Map<String, TokenType> KEYWORDS = Map.ofEntries(
            Map.entry("print", PRINT), Map.entry("read", READ),
            Map.entry("if", IF), Map.entry("then", THEN), Map.entry("elif", ELIF), Map.entry("else", ELSE),
            Map.entry("end", END), Map.entry("while", WHILE), Map.entry("do", DO),
            Map.entry("and", AND), Map.entry("or", OR), Map.entry("not", NOT));

    private final String src;
    private final List<Token> tokens = new ArrayList<>();
    private int pos;
    private int line = 1;
    private int column = 1;

    private Lexer(String src) {
        this.src = src;
    }

    public static List<Token> tokenize(String source) {
        return new Lexer(source).run();
    }

    private List<Token> run() {
        while (pos < src.length()) {
            char c = src.charAt(pos);
            if (c == ' ' || c == '\t' || c == '\r') {
                advance();
            } else if (c == '\n') {
                tokens.add(new Token(NEWLINE, "\\n", line, column));
                advance();
            } else if (c == '#') {
                while (pos < src.length() && src.charAt(pos) != '\n') {
                    advance();
                }
            } else if (isDigit(c)) {
                number();
            } else if (Character.isLetter(c) || c == '_') {
                word();
            } else if (c == '"') {
                string();
            } else {
                symbol();
            }
        }
        tokens.add(new Token(EOF, "", line, column));
        return tokens;
    }

    private void number() {
        int startColumn = column;
        StringBuilder digits = new StringBuilder();
        while (pos < src.length() && isDigit(src.charAt(pos))) {
            digits.append(advance());
        }
        if (pos < src.length() && (Character.isLetter(src.charAt(pos)) || src.charAt(pos) == '_')) {
            throw new CompileError("a name cannot start with a digit", line, startColumn);
        }
        // A 32-bit MIPS register holds at most 2147483647.
        if (digits.length() > 10 || Long.parseLong(digits.toString()) > Integer.MAX_VALUE) {
            throw new CompileError("the number " + digits + " is too big (the largest is " + Integer.MAX_VALUE + ")",
                    line, startColumn);
        }
        tokens.add(new Token(NUMBER, digits.toString(), line, startColumn));
    }

    private void word() {
        int startColumn = column;
        StringBuilder text = new StringBuilder();
        while (pos < src.length() && (Character.isLetterOrDigit(src.charAt(pos)) || src.charAt(pos) == '_')) {
            text.append(advance());
        }
        String word = text.toString();
        tokens.add(new Token(KEYWORDS.getOrDefault(word, IDENT), word, line, startColumn));
    }

    private void string() {
        int startLine = line;
        int startColumn = column;
        advance(); // opening quote
        StringBuilder value = new StringBuilder();
        while (true) {
            if (pos >= src.length() || src.charAt(pos) == '\n') {
                throw new CompileError("this text is missing its closing quote \"", startLine, startColumn);
            }
            char c = advance();
            if (c == '"') {
                break;
            }
            if (c == '\\') {
                if (pos >= src.length()) {
                    throw new CompileError("this text is missing its closing quote \"", startLine, startColumn);
                }
                char escaped = advance();
                switch (escaped) {
                    case 'n' -> value.append('\n');
                    case 't' -> value.append('\t');
                    case '"' -> value.append('"');
                    case '\\' -> value.append('\\');
                    default -> throw new CompileError("unknown escape \\" + escaped + " (use \\n, \\t, \\\" or \\\\)",
                            line, column - 2);
                }
            } else {
                value.append(c);
            }
        }
        tokens.add(new Token(STRING, value.toString(), startLine, startColumn));
    }

    private void symbol() {
        int startColumn = column;
        char c = advance();
        char next = pos < src.length() ? src.charAt(pos) : '\0';
        TokenType two = switch (c) {
            case '=' -> next == '=' ? EQ : null;
            case '!' -> next == '=' ? NE : null;
            case '<' -> next == '=' ? LE : null;
            case '>' -> next == '=' ? GE : null;
            default -> null;
        };
        if (two != null) {
            advance();
            tokens.add(new Token(two, "" + c + next, line, startColumn));
            return;
        }
        TokenType one = switch (c) {
            case '=' -> ASSIGN;
            case '+' -> PLUS;
            case '-' -> MINUS;
            case '*' -> STAR;
            case '/' -> SLASH;
            case '%' -> PERCENT;
            case '<' -> LT;
            case '>' -> GT;
            case '(' -> LPAREN;
            case ')' -> RPAREN;
            case ',' -> COMMA;
            case '!' -> throw new CompileError("unexpected '!': for \"not equal\" write '!=', otherwise use 'not'",
                    line, startColumn);
            default -> throw new CompileError("unexpected character '" + c + "'", line, startColumn);
        };
        tokens.add(new Token(one, String.valueOf(c), line, startColumn));
    }

    private char advance() {
        char c = src.charAt(pos++);
        if (c == '\n') {
            line++;
            column = 1;
        } else {
            column++;
        }
        return c;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }
}
