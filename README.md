# minic — a tiny language compiled to MIPS

**minic** is a small compiler written in Java. It takes a program in a simple, readable language
(called *Mini*) and translates it into **MIPS assembly**, the same assembly we write in the System
Software course. The result runs in **MARS**, or directly in minic's own built-in MIPS runner.

```
 sum.mini  ──►  minic  ──►  sum.asm  ──►  MARS (or minic run)  ──►  1 + 2 + ... + 10 = 55
```

It shows what a real compiler (like the C compiler) does: how variables, calculations, `if` and
`while` turn into registers, memory, branches and jumps.

## What is in it

| Part | What it does |
|---|---|
| **Compiler** | Mini → MIPS assembly, commented line by line with the source line each part came from |
| **MIPS runner** (extra) | A small MIPS processor in Java: registers, memory, syscalls. Runs the result without MARS |
| **Trace mode** (extra) | Shows every instruction as it runs and what it changed: registers, memory, output |
| **Friendly errors** (extra) | Says what is wrong, on which line, and points at it |
| **Playground** (extra) | A page in your browser, like an online compiler: write Mini, watch the MIPS update as you type, run it, step through the trace |

## The playground (easiest way)

```sh
./mvnw package          # once: build it (Windows cmd/PowerShell: mvnw.cmd package)
./minic web             # opens http://localhost:8090 in your browser; Ctrl+C to stop
```

- **Left:** write your Mini program (or pick one from **Examples**). The **MIPS** on the right updates as you type.
- Put the cursor on a line: the MIPS it became **lights up**. Click a MIPS line to jump back to its source line.
- **Input:** the numbers for `read`, one per line. **▶ Run** (or Ctrl+Enter) shows the **Output**.
- **Trace:** every executed instruction and what it changed. **Variables / Registers:** the values at the end.
- **Download .asm:** save the MIPS and open it in MARS.
- Mistakes are shown under the editor with the line marked red.

Port 8090 busy? `./minic web 8091`.

## Command line

You need **Java 17+**. Maven comes with the wrapper.

```sh
mvnw package                              # build and run the tests (Windows: mvnw.cmd package)
minic run   examples\sum.mini             # compile and run
minic run   examples\hello.mini --trace   # watch every instruction
minic show  examples\sum.mini             # print the generated MIPS
minic build examples\sum.mini             # write examples\sum.asm → open it in MARS and press Run
minic run-asm my-program.asm              # run any MIPS file
```

(`minic` is `minic.cmd` on Windows and `./minic` on Linux/macOS; both just run
`java -jar target/minic.jar`.)

## The Mini language

```
# comments start with #
x = 5                         # variables hold whole numbers (32-bit)
y = (x + 3) * 2 - x % 4
print "x is", x, "and y is", y
read n                        # a number typed by the user

if n < 0 then
    print "negative"
elif n == 0 then
    print "zero"
else
    print "positive"
end

i = 1
while i <= 10 and not done do
    i = i + 1
end
```

| Feature | Syntax |
|---|---|
| Assignment | `name = expression` |
| Output | `print item, item, ...`: an item is `"text"` or a calculation; separated by spaces, newline at the end |
| Input | `read name` |
| Decisions | `if ... then ... elif ... then ... else ... end` |
| Loops | `while ... do ... end` |
| Arithmetic | `+  -  *  /  %` (division rounds toward zero, like MIPS) |
| Comparisons | `==  !=  <  <=  >  >=` give 1 (true) or 0 (false) |
| Logic | `and  or  not`: 0 is false, anything else is true |
| Text escapes | `\n  \t  \"  \\` |

A variable must get a value before it is used. Numbers range from −2147483648 to 2147483647; going
past that stops the program with an overflow, like the real processor.

## How it works (for the presentation)

```
 source text ──► Lexer ──► tokens ──► Parser ──► tree ──► MipsGenerator ──► assembly
                                                                               │
                                                        MipsRunner (or MARS) ◄─┘
```

1. **Lexer** (`lexer/Lexer.java`) cuts the text into tokens: `x`, `=`, `5`, `while`, ...
2. **Parser** (`parser/Parser.java`) checks the grammar and builds a tree. Operator priority comes
   from the grammar: `1 + 2 * 3` becomes `1 + (2 * 3)`.
3. **Generator** (`codegen/MipsGenerator.java`) walks the tree and writes MIPS:

| Mini | MIPS |
|---|---|
| a variable `x` | a word in memory: `v_x: .word 0` in `.data` |
| `x = 5` | `li $t0, 5` → `sw $t0, v_x` |
| `a + b` | `lw $t0, v_a` → `lw $t1, v_b` → `add $t0, $t0, $t1` |
| `x + 1` | `addi $t0, $t0, 1` (a small constant fits inside the instruction) |
| `a < b` | `slt $t0, $t0, $t1` (1 or 0) |
| `if c then ... end` | condition into `$t0` → `beqz $t0, if1_end` → body → `if1_end:` |
| `while c do ... end` | `while1:` condition → `beqz $t0, while1_end` → body → `j while1` → `while1_end:` |
| `print x` | `move $a0, $t0` → `li $v0, 1` → `syscall` |
| `print "hi"` | `la $a0, str_0` → `li $v0, 4` → `syscall` |
| `read x` | `li $v0, 5` → `syscall` → `sw $v0, v_x` |
| end of program | `li $v0, 10` → `syscall` |

Registers for calculations: a value nested *d* levels deep goes into `$t<d>`, so `a + b * c` uses
`$t0`, `$t1`, `$t2`. That gives 8 levels (`$t0`–`$t7`); deeper calculations are refused with a
message to split them up.

4. **MipsRunner** (`runner/MipsRunner.java`) is a MIPS processor in software: 32 registers,
   byte-addressed little-endian memory with `.data` at `0x10010000` like MARS, the program counter,
   and a fetch → execute loop. It supports the common instructions (`add`, `addi`, `sub`, `mul`,
   `div`, `rem`, `and`, `or`, `slt`, `seq` ..., `lw`, `sw`, `lb`, `sb`, `beq`, `bne`, `beqz`, `j`,
   `jal`, `jr`, `mflo`, `mfhi`) and syscalls 1, 4, 5, 10, 11, 17. It stops on division by zero,
   overflow, unaligned addresses and endless loops, and names the Mini line where it happened.

## Example

`examples/sum.mini`:

```
sum = 0
i = 1
while i <= 10 do
    sum = sum + i
    i = i + 1
end
print "1 + 2 + ... + 10 =", sum
```

The loop part of `minic show examples/sum.mini`:

```
        # line 4: while i <= 10 do
while1:
        lw      $t0, v_i                 # load i
        li      $t1, 10
        sle     $t0, $t0, $t1
        beqz    $t0, while1_end          # condition false (0): leave the loop

        # line 5: sum = sum + i
        lw      $t0, v_sum               # load sum
        lw      $t1, v_i                 # load i
        add     $t0, $t0, $t1
        sw      $t0, v_sum               # sum = result
        ...
        j       while1                   # back to the condition
while1_end:
```

More in `examples/`: `hello`, `sum`, `factorial` (input), `gcd` (input), `fizzbuzz` (elif),
`primes` (nested loops), and `errors` (a mistake on purpose, to show the error message).

## Errors

```
> minic run examples\errors.mini
examples\errors.mini: error on line 3: variable 'z' is used before it gets a value
  y = z + 1
      ^
```

```
> minic run divide.mini
runtime error at line 2 of divide.mini: division by zero
```

## Project structure

```
src/main/java/ge/tsu/minic/
  Main.java              command line
  Compiler.java          lexer → parser → generator in one call
  CompileError.java      an error with its line and column
  lexer/                 Token, TokenType, Lexer
  ast/                   the tree: Program, Stmt, Expr
  parser/Parser.java     grammar → tree
  codegen/MipsGenerator  tree → MIPS assembly
  runner/MipsRunner      the MIPS processor in software
  web/WebServer          the playground server (the page is in src/main/resources/web/index.html)
src/test/java/           92 tests: lexer, parser, compiled programs, runner, command line, playground
examples/                Mini programs
```
