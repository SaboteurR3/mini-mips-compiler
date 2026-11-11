package ge.tsu.minic.lexer;

/**
 * One "word" of the program and where it is.
 *
 * @param text the characters as written; for a STRING the text between the quotes, escapes decoded
 */
public record Token(TokenType type, String text, int line, int column) {

    /** How the token is named in error messages. */
    public String describe() {
        return switch (type) {
            case NEWLINE -> "the end of the line";
            case EOF -> "the end of the file";
            case STRING -> "the text \"" + text + "\"";
            default -> "'" + text + "'";
        };
    }
}
