# CLAUDE.md

Handoff for AI coding sessions in this repository. Read this first, then `README.md`.

## The project

**minic**: a compiler from a tiny language called **Mini** (invented for this project) to **MIPS
assembly** that runs in the MARS simulator, plus a built-in MIPS runner and a browser playground.

It is the user's project for the TSU course **"სისტემური პროგრამული უზრუნველყოფა" (System
Software)**, where the lecturer teaches MIPS assembly. The user (George) is a Spring Boot backend
developer, but **new to this subject**: explain things simply, in beginner terms, with small examples.
He wanted something simple but different from classmates (who will likely make a MIPS
translator/simulator), hence "own language → MIPS compiler".

Status (2026-11-09): working and tested (92 tests green). Still open:
- The user must confirm with the lecturer that this topic is accepted.
- The generated `.asm` has **not yet been tried in real MARS** (only in the built-in runner). If MARS
  reports an error, fix the generator so the output is MARS-compatible.
- Not a git repository yet (user uses GitHub Desktop).
- Possible next steps the user may ask for: presentation notes/slides, explaining the code part by
  part, renaming the language, more language features (keep it simple).

## Layout

```
src/main/java/ge/tsu/minic/
  Main.java              CLI: web | build | show | run | run-asm
  Compiler.java          Lexer → Parser → MipsGenerator
  CompileError.java      error with line/column; format() draws the ^ pointer
  lexer/                 Token, TokenType, Lexer
  ast/                   Program, Stmt (Assign, Print, Read, If, While), Expr (Num, Var, Unary, Binary)
  parser/Parser.java     recursive descent; grammar in its Javadoc
  codegen/MipsGenerator  tree → MIPS text
  runner/MipsRunner      MIPS processor in software (registers, little-endian memory, syscalls 1/4/5/10/11/17)
  web/WebServer, Json    playground server (JDK com.sun.net.httpserver, localhost only)
src/main/resources/web/index.html   the playground page (single file, no external libraries)
src/test/java/ge/tsu/minic/          JUnit 5 tests
examples/*.mini                      example programs (also packed into the jar for the playground)
minic, minic.cmd                     launchers: java -jar target/minic.jar ...
```

## Mini language (summary)

Whole-number variables, `+ - * / %`, `== != < <= > >=` (1/0), `and or not`, `print "text", expr`,
`read x`, `if … then … elif … then … else … end`, `while … do … end`, `#` comments. A variable must
be assigned (textually) before use. No functions, arrays or string variables, on purpose.

## How code is generated (keep consistent)

- Variable `x` → `v_x: .word 0` in `.data`; strings → `str_N: .asciiz`.
- Expression at nesting depth d is computed in `$t<d>` (max 8 levels → CompileError).
  `x + const` / `x - const` with a 16-bit constant uses `addi`.
- Each statement starts with a comment `# line N: <source>`; the runner and the playground use these
  comments to map MIPS back to Mini lines. Don't change that format without updating both.
- `if`/`while` → `beqz $t0, label` + `j`; labels `ifN_elseK`, `ifN_end`, `whileN`, `whileN_end`.
- Uses MARS pseudo-instructions (li, la, lw/sw with label, seq/sne/sle/sgt/sge, rem, 3-operand div,
  beqz, move). Program ends with `li $v0, 10; syscall`.

## Build, test, run

Java 17, Maven wrapper, **offline** (local repository `C:/M` via `~/.m2/settings.xml`):

```bash
./mvnw -o package              # compile + all tests + target/minic.jar
./minic web                    # playground at http://localhost:8090 (opens the browser)
./minic run examples/sum.mini [--trace]
./minic show examples/sum.mini
./minic build examples/sum.mini   # writes examples/sum.asm for MARS
```

- Java 17: **no pattern matching in `switch`** (that is Java 21); use `instanceof` chains.
- No Spring, no Lombok, no runtime dependencies: only JUnit (test scope). Keep it that way.
- The playground page is served from inside the jar: rebuild after editing `index.html`, and stop
  a running `minic web` before rebuilding (the jar is open).
- For visual checks without opening the user's browser: `java -Dminic.browser=false -jar target/minic.jar web <port>`.

## Rules for working with this user

- **Ask before committing or pushing.** Never add a `Co-Authored-By: Claude` (or any Claude
  attribution) line to commits or PRs; the user explicitly does not want it.
- **The PC stutters.** Keep runs short, and stop every process you start (servers, watchers)
  when done.
- **Never kill processes you didn't start**, and never stop things "by port". Before starting a
  server, check the port is free; use your own port (e.g. 8097) for checks, not 8090 which the user
  uses. Stop only your own background tasks.
- The user works in **bash** (Git Bash) inside IntelliJ's terminal: give bash commands
  (`./minic`, forward slashes), not PowerShell.
- Answer in simple English; the user sometimes writes Georgian words.
- His other project, **RedLink** (`../RedLink`, Spring Boot REST, Mars rover), is separate; don't
  mix the two.
