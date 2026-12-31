/*
 * MIT License
 *
 * Copyright (c) 2026 Demeng Chen
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package dev.demeng.pluginbase.sql;

import be.bendem.sqlstreams.util.SqlConsumer;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import org.intellij.lang.annotations.Language;

/** A reusable sequence of parameter bindings for a single SQL statement. */
public final class BatchBuilder {

  private final SqlExecutor owner;
  @Getter private final String statement;

  @Getter(AccessLevel.PACKAGE)
  private final List<SqlConsumer<PreparedStatement>> handlers = new ArrayList<>();

  BatchBuilder(final SqlExecutor owner, @Language("SQL") final String statement) {
    this.owner = owner;
    this.statement = statement;
  }

  /** Adds one execution of a statement without parameters. */
  public BatchBuilder batch() {
    return batch(stmt -> {});
  }

  /** Adds an entry. Bind all parameters for each entry. */
  public BatchBuilder batch(final SqlConsumer<PreparedStatement> handler) {
    handlers.add(handler);
    return this;
  }

  /** Runs the batch on its creating pool or session and returns the driver's update counts. */
  public int[] execute() throws SQLException {
    return owner.executeBatch(this);
  }

  /** Clears the entries for reuse. */
  public BatchBuilder reset() {
    handlers.clear();
    return this;
  }

  BatchBuilder snapshot() {
    final BatchBuilder copy = new BatchBuilder(owner, statement);
    copy.handlers.addAll(handlers);
    return copy;
  }
}
