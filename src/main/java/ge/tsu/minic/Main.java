package ge.tsu.minic;

import ge.tsu.minic.runner.MipsError;
import ge.tsu.minic.runner.MipsRunner;
import ge.tsu.minic.web.WebServer;

import java.awt.Desktop;
import java.net.URI;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The command line:
 * <pre>
 * minic build   program.mini [-o out.asm]   compile to MIPS assembly (for MARS)
 * minic show    program.mini                print the assembly instead of saving it
 * minic run     program.mini [--trace]      compile and run it right away
 * minic run-asm program.asm  [--trace]      run any MIPS assembly file
 * </pre>
 */
public final class Main {

    private static final String USAGE = """
            minic: compiles a tiny language to MIPS assembly

            usage:
              minic web     [port]                          the playground in your browser (default 8090)
              minic build   <program.mini> [-o <out.asm>]   compile; open the .asm in MARS
              minic show    <program.mini>                  print the generated assembly
              minic run     <program.mini> [--trace]        compile and run it here
              minic run-asm <program.asm>  [--trace]        run a MIPS assembly file

            --trace prints every executed instruction and what it changed.
            """;

    private static final int DEFAULT_PORT = 8090;

    private Main() {
    }

    public static void main(String[] args) {
        System.exit(run(args, System.in, System.out, System.err));
    }

    /** @return the exit code: 0 ok, 1 an error in the program, 2 wrong usage */
    static int run(String[] args, InputStream in, PrintStream out, PrintStream err) {
        if (args.length >= 1 && args[0].equals("web")) {
            return web(args, out, err);
        }
        if (args.length < 2) {
            err.print(USAGE);
            return 2;
        }
        String command = args[0];
        Path file = Path.of(args[1]);
        List<String> options = new ArrayList<>(List.of(args).subList(2, args.length));
        boolean trace = options.remove("--trace");

        String source;
        try {
            source = Files.readString(file, StandardCharsets.UTF_8);
        } catch (NoSuchFileException e) {
            err.println("minic: file not found: " + file);
            return 2;
        } catch (IOException e) {
            err.println("minic: cannot read " + file + ": " + e.getMessage());
            return 2;
        }
        BufferedReader input = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));

        try {
            switch (command) {
                case "build" -> {
                    Path target = outputPath(file, options);
                    if (target == null) {
                        err.print(USAGE);
                        return 2;
                    }
                    Files.writeString(target, Compiler.compile(source), StandardCharsets.UTF_8);
                    out.println("Compiled " + file + " -> " + target);
                }
                case "show" -> out.print(Compiler.compile(source));
                case "run" -> {
                    return execute(Compiler.compile(source), input, out, err, trace, file.toString());
                }
                case "run-asm" -> {
                    return execute(source, input, out, err, trace, null);
                }
                default -> {
                    err.print(USAGE);
                    return 2;
                }
            }
        } catch (CompileError e) {
            err.println(file + ": " + e.format(source));
            return 1;
        } catch (MipsError e) {
            err.println(file + ": error at assembly line " + e.asmLine() + ": " + e.getMessage());
            return 1;
        } catch (IOException e) {
            err.println("minic: cannot write the output: " + e.getMessage());
            return 2;
        }
        return 0;
    }

    private static int execute(String assembly, BufferedReader input, PrintStream out, PrintStream err,
                               boolean trace, String programName) {
        MipsRunner runner = new MipsRunner(assembly, input, out);
        if (trace) {
            runner.tracingTo(out);
        }
        try {
            int code = runner.run();
            if (trace) {
                out.println("  -- finished after " + runner.steps() + " instructions");
            }
            return code;
        } catch (MipsError e) {
            out.flush();
            String where = programName != null && e.sourceLine() > 0
                    ? "line " + e.sourceLine() + " of " + programName
                    : "assembly line " + e.asmLine();
            err.println("runtime error at " + where + ": " + e.getMessage());
            return 1;
        }
    }

    /** Starts the playground and keeps running until Ctrl+C. */
    private static int web(String[] args, PrintStream out, PrintStream err) {
        int port = DEFAULT_PORT;
        if (args.length > 1) {
            try {
                port = Integer.parseInt(args[1]);
            } catch (NumberFormatException e) {
                err.print(USAGE);
                return 2;
            }
        }
        WebServer server;
        try {
            server = new WebServer(port);
        } catch (IOException e) {
            err.println("minic: cannot listen on port " + port + " (" + e.getMessage()
                    + "); try another one: minic web 8091");
            return 2;
        }
        server.start();
        String url = "http://localhost:" + server.port() + "/";
        out.println("minic playground running at " + url + "  (Ctrl+C to stop)");
        try {
            boolean openBrowser = !"false".equals(System.getProperty("minic.browser"));
            if (openBrowser && Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
            }
        } catch (IOException | UnsupportedOperationException e) {
            out.println("Open " + url + " in your browser.");
        }
        try {
            Thread.currentThread().join(); // the server runs on its own threads until Ctrl+C
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return 0;
    }

    private static Path outputPath(Path file, List<String> options) {
        if (options.isEmpty()) {
            String name = file.getFileName().toString();
            String base = name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : name;
            return file.resolveSibling(base + ".asm");
        }
        if (options.size() == 2 && options.get(0).equals("-o")) {
            return Path.of(options.get(1));
        }
        return null;
    }
}
