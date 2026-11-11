package ge.tsu.minic.ast;

import java.util.List;

/** The whole program: its statements in order. */
public record Program(List<Stmt> statements) {
}
