package ge.tsu.minic;

/**
 * A mistake in the program being compiled, with the place it was found. {@link #format} turns it
 * into a friendly message that shows the line and points at the problem.
 */
public class CompileError extends RuntimeException {

    private final int line;
    private final int column;

    public CompileError(String message, int line, int column) {
        super(message);
        this.line = line;
        this.column = column;
    }

    public int line() {
        return line;
    }

    public int column() {
        return column;
    }

    /**
     * <pre>
     * error on line 3: variable 'z' is used before it gets a value
     *   y = z + 1
     *       ^
     * </pre>
     */
    public String format(String source) {
        String[] lines = source.split("\r?\n", -1);
        String text = line >= 1 && line <= lines.length ? lines[line - 1] : "";
        StringBuilder pointer = new StringBuilder();
        for (int i = 0; i < column - 1 && i < text.length(); i++) {
            pointer.append(text.charAt(i) == '\t' ? '\t' : ' '); // keeps the ^ under the right character
        }
        return "error on line " + line + ": " + getMessage() + System.lineSeparator()
                + "  " + text + System.lineSeparator()
                + "  " + pointer + "^";
    }
}
