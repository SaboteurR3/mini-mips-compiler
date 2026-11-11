package ge.tsu.minic.runner;

/**
 * Something went wrong while loading or running the assembly: division by zero, an endless
 * loop, an unknown instruction...
 *
 * @see #sourceLine() the line of the original program, when the assembly came from minic
 */
public class MipsError extends RuntimeException {

    private final int asmLine;
    private final int sourceLine;

    public MipsError(String message, int asmLine, int sourceLine) {
        super(message);
        this.asmLine = asmLine;
        this.sourceLine = sourceLine;
    }

    public int asmLine() {
        return asmLine;
    }

    /** 0 when unknown. */
    public int sourceLine() {
        return sourceLine;
    }
}
